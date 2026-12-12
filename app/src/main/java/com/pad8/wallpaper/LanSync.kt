package com.pad8.wallpaper

import android.content.Context
import org.json.JSONObject
import java.io.File

internal data class LanQuestion(val title: String, val message: String, val yes: String, val other: String? = null)

internal class LanSync(private val ctx: Context, private val wire: LanWire,
                      private val status: (String) -> Unit, private val ask: (LanQuestion) -> Boolean) {
    private val store = LanStore(ctx)
    private val client = wire.client

    fun run(): String {
        val pin = lanPin(ctx)
        val first = pin.readAtomic("").isEmpty()
        val handshake = wire.exchange(if (first) "V1-pair" else "V1-known")
        check(handshake in setOf("V1-pair","V1-known")) { "请将两台设备更新到相同版本" }
        if (first || handshake == "V1-pair") {
            check(ask(LanQuestion("核对两台设备的配对码",wire.code + "\n\n只有两端完全一致时才确认。配对后对方可同步记账和记事等个人数据。","一致并配对")))
            status("等待另一台设备核对配对码…")
            wire.barrier("verified")
            writeAtomicJson(pin,wire.peer)
        }
        check(pin.readAtomic("") == wire.peer)
        try {
            return transfer()
        } finally {
            runCatching { store.reset() }
        }
    }

    private fun transfer(): String {
        status("正在比对版本和图片摘要…")
        val before = store.snapshot()
        val mine = before.index
        val peer = decodeIndex(wire.exchange(mine.encodeIndex()))
        val left = if (client) mine else peer
        val right = if (client) peer else mine
        val initial = mergeIndex(left,right)
        val outgoing = JSONObject()
        for ((key,stamp) in mine) {
            if (stamp.hash.isNotEmpty() && peer[key]?.hash != stamp.hash &&
                (key in initial.conflicts || initial.index[key]?.hash == stamp.hash))
                outgoing.put(key,before.rows.getValue(key))
        }
        val received = JSONObject(wire.exchange(outgoing.toString()))
        fun remote(key: String): String? {
            val hash = peer[key]?.hash.orEmpty()
            if (hash.isEmpty()) return null
            return received.getString(key).also { check(it.digest() == hash) { "同步内容校验失败" } }
        }

        val decisions = JSONObject()
        if (client) {
            initial.conflicts.forEachIndexed { i,k ->
                val localText = before.rows[k]
                val remoteText = remote(k)
                val a = describeRow(k,localText)
                val b = describeRow(k,remoteText)
                val details = if (a == b) "\n\n本机详情\n$localText\n\n对方详情\n$remoteText" else ""
                val message = "双方独立修改，请选择要保留的版本。取消将停止本次同步。\n\n本机\n$a\n\n对方\n$b$details"
                decisions.put(k,ask(LanQuestion("版本冲突 ${i+1}/${initial.conflicts.size}",message,"保留本机","保留对方")))
            }
            wire.send(decisions.toString())
        } else {
            if (initial.conflicts.isNotEmpty()) status("请在发起端处理 ${initial.conflicts.size} 处冲突…")
        }
        val choices = if (client) decisions else JSONObject(wire.receive())
        check(choices.fields().toSet() == initial.conflicts)
        val plan = if (initial.conflicts.isEmpty()) initial else
            mergeIndex(left, right, choices.fields().associateWith { choices.getBoolean(it) })
        val changes = plan.changes(mine).associateWith { remote(it) }
        val next = if (changes.isEmpty()) before.rows else applyRows(before.rows, changes)
        if (changes.isNotEmpty()) validateRows(next)
        val photoIndex = JSONObject(wire.exchange(JSONObject(before.photos).toString()))
        val photos = photoIndex.fields().associateWith { photoIndex.getString(it) }
        val needed = next.images()
        for (name in needed) if (name in before.photos && name in photos)
            check(before.photos[name] == photos[name]) { "同名图片内容不同，请先备份并处理" }
        val send = plan.changes(peer)
        if (changes.isNotEmpty() || send.isNotEmpty()) {
            val warning = if (changes.values.count { it == null } >= 20 ||
                changes.values.count { it == null } * 5 > before.rows.size) "\n注意：本机将删除较多数据。" else ""
            val conflicts = if (initial.conflicts.isEmpty()) "" else initial.conflicts.joinToString("\n",prefix="\n冲突处理结果\n") {
                (if ((choices.getBoolean(it)) == client) "保留本机 · " else "保留对方 · ") + describeRow(it,next[it]).take(60)
            }
            check(ask(LanQuestion("确认同步","本机将接收\n${plan.counts(mine)}\n\n对方将接收\n${plan.counts(peer)}\n$warning$conflicts\n\n两端确认后写入。变更前自动备份。","确认同步")))
        }
        status("等待另一台设备确认…")
        wire.barrier("confirmed")
        status("正在校验附件并准备备份…")
        val available = before.photos.entries.associate { (name,hash) -> hash to store.image(name) }
        val request = linkedSetOf<String>()
        for (name in needed - before.photos.keys) {
            val hash = photos.getValue(name)
            require(hash.matches(Regex("[0-9a-f]{64}")))
            val existing = available[hash]
            if (existing != null) linkCopy(existing,File(store.stage,hash)) else request.add(hash)
        }
        wire.photos(request,available,store.stage)
        val needsCommit = plan.index != mine
        if (needsCommit) store.prepare(before, next, plan.index, photos)
        store.verifyCurrent(before)
        wire.barrier("prepared")
        status("正在提交，若中断请再次同步…")
        if (needsCommit) store.commit(before, changes.keys)
        wire.barrier("done")
        return if (changes.isEmpty() && send.isEmpty()) "数据已一致，无需新增备份"
        else "同步完成 · 本机更新 ${changes.size} 条，对方更新 ${send.size} 条"
    }
}

internal fun lanPin(ctx: Context) = File(ctx.noBackupFilesDir,"lan/peer")
