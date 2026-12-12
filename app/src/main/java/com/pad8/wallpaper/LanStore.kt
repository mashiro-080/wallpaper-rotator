package com.pad8.wallpaper

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.nio.file.Files
import java.util.UUID

internal const val LAN_LIMIT = 100L * 1024 * 1024
internal data class LanSnapshot(val rows: Records, val index: Versions, val photos: Map<String,String>)
internal data class LanHistory(val time: Long, val count: Int, val bytes: Long)

internal fun linkCopy(from: File, to: File) {
    if (!to.exists()) runCatching { Files.createLink(to.toPath(), from.toPath()) }.getOrElse {
        val tmp = File(to.parentFile, ".tmp-" + UUID.randomUUID())
        try {
            from.copyTo(tmp)
            check(tmp.renameTo(to))
        } finally { tmp.delete() }
    }
}

private fun historyImages(history: List<JSONObject>) = history.flatMap {
    val photos = it.getJSONObject("images")
    photos.fields().map { name -> photos.getString(name) }
}.toSet()

private fun File.backups() = JSONArray(File(this,"history").readAtomic("[]")).objects()
private fun File.cleanBlobs(history: List<JSONObject>) {
    val keep = historyImages(history)
    File(this,"blobs").listFiles()?.forEach { if (it.name !in keep) it.delete() }
}

// ready 仅在数据及附件全部落盘、双方确认后创建。中断时按同一个清单幂等完成。
internal fun recoverLan(ctx: Context) {
    val base = File(ctx.noBackupFilesDir, "lan")
    val ready = File(base,"ready")
    if (!ready.exists()) {
        val abandoned = File(base,"stage")
        if (abandoned.exists()) {
            abandoned.deleteRecursively()
            base.cleanBlobs(base.backups())
        }
        return
    }
    val plan = JSONObject(ready.readAtomic("{}"))
    val stage = File(base,"stage")
    val img = File(ctx.filesDir,"memo_images").apply { mkdirs() }
    val incoming = plan.getJSONObject("images")
    for (name in incoming.fields()) {
        require(isMemoImageName(name))
        val hash = incoming.getString(name)
        val src = File(stage,hash)
        val dest = File(img,name)
        if (!dest.exists()) {
            check(src.digest() == hash)
            linkCopy(src,dest)
        }
        check(dest.digest() == hash)
    }
    for (name in plan.getJSONArray("files").let { arr -> List(arr.length()) { arr.getString(it) } }) {
        val content = File(stage,name).readText()
        when (name) {
            "checks" -> {
                val edit = ctx.getSharedPreferences("calendar_todo_completion",Context.MODE_PRIVATE).edit().clear()
                JSONArray(content).objects().groupBy { it.getString("id").substringBefore(':') }.forEach { (day, group) ->
                    edit.putStringSet(day, group.map { it.getString("id").substringAfter(':') }.toSet())
                    group.forEach { edit.putLong(it.getString("id"), it.getLong("at")) }
                }
                check(edit.commit())
            }
            "index","history" -> writeAtomicJson(File(base,name),content)
            else -> {
                require(name in lanTables.values)
                writeAtomicJson(File(ctx.filesDir,name),content)
            }
        }
    }
    val drop = plan.getJSONArray("drop")
    for (i in 0 until drop.length()) {
        val name = drop.getString(i)
        if (isMemoImageName(name)) File(img,name).delete()
    }
    check(ready.delete())
    stage.deleteRecursively()
    base.cleanBlobs(base.backups())
}

internal class LanStore(private val ctx: Context) {
    private val db = LanData(ctx)
    private val base = db.base
    val stage = File(base,"stage")
    private val blobs = File(base,"blobs")
    private val index = File(base,"index")
    private val owner = File(base,"owner").let { f ->
        if (!f.exists()) writeAtomicJson(f,UUID.randomUUID().toString())
        f.readAtomic("").also { require(it.isNotBlank()) }
    }
    fun image(name: String): File {
        require(isMemoImageName(name))
        return File(db.images,name)
    }
    fun reset() {
        check(!File(base,"ready").exists()) { "上次写入未完成，请重启应用后再试" }
        stage.deleteRecursively()
        base.cleanBlobs(base.backups())
    }

    fun snapshot(): LanSnapshot {
        reset()
        check(stage.mkdirs())
        val old = decodeIndex(index.readAtomic("{}"))
        for ((t,name) in lanTables) {
            if (old.any { (k,v) -> k.startsWith("$t:") && v.hash.isNotEmpty() })
                check(File(ctx.filesDir,name).exists() || File(ctx.filesDir,"$name.bak").exists()) { "缺少 $name，已暂停同步以防误删" }
        }
        val rows = db.locked { db.read() }
        val stamps = scanChanges(old,rows,owner)
        if (stamps != old) writeAtomicJson(index,stamps.encodeIndex())
        val photos = rows.images().associateWith { name ->
            val f = image(name)
            check(f.isFile && f.length() > 0) { "备忘录缺少图片，请先恢复附件" }
            f.digest()
        }
        return LanSnapshot(rows,stamps,photos)
    }

    fun history(): List<LanHistory> {
        val list = base.backups()
        val bytes = File(base,"history").length() + historyImages(list).sumOf { File(blobs,it).length() }
        return list.map { LanHistory(it.getLong("time"), it.getJSONObject("old").length(), bytes) }
    }

    fun clearHistory() {
        reset()
        writeAtomicJson(File(base,"history"),"[]")
        base.cleanBlobs(emptyList())
    }

    private fun backup(before: LanSnapshot, next: Records, keys: Set<String>): List<JSONObject> {
        val old = JSONObject()
        val after = JSONObject()
        val photos = JSONObject()
        blobs.mkdirs()
        keys.forEach { k ->
            old.put(k,before.rows[k] ?: JSONObject.NULL)
            after.put(k,next[k]?.digest().orEmpty())
            if (k.startsWith("memo:")) imageNames(before.rows[k]).forEach { name ->
                val hash = before.photos.getValue(name)
                photos.put(name,hash)
                check(image(name).length() <= LAN_LIMIT) { "单份备份超出 100 MB，未写入" }
                linkCopy(image(name),File(blobs,hash))
            }
        }
        val entry = JSONObject().put("time",System.currentTimeMillis()).put("old",old)
            .put("after",after).put("images",photos)
        var list = (listOf(entry) + base.backups()).take(3)
        while (list.isNotEmpty()) {
            val bytes = JSONArray(list).toString().toByteArray().size + historyImages(list).sumOf { File(blobs,it).length() }
            if (bytes <= LAN_LIMIT) return list
            list = list.dropLast(1)
        }
        error("单次备份超过 100 MB，未写入任何同步数据")
    }

    fun undo() {
        try {
            restoreLatest()
        } finally {
            if (!File(base,"ready").exists()) reset()
        }
    }

    private fun restoreLatest() {
        val before = snapshot()
        val history = base.backups()
        val entry = history.first()
        val after = entry.getJSONObject("after")
        val old = entry.getJSONObject("old")
        val changes = old.fields().associateWith { k ->
            check(before.rows[k]?.digest().orEmpty() == after.getString(k)) { "同步后相关内容已被编辑，已停止恢复" }
            if (old.isNull(k)) null else old.getString(k)
        }
        val photos = entry.getJSONObject("images")
        for (hash in historyImages(listOf(entry))) linkCopy(File(blobs,hash),File(stage,hash))
        val rows = applyRows(before.rows,changes)
        prepare(before,rows,scanChanges(before.index,rows,owner),photos.fields().associateWith { photos.getString(it) },history.drop(1))
        commit(before,changes.keys)
    }

    fun prepare(before: LanSnapshot, next: Records, stamps: Versions, photos: Map<String,String>,
                restored: List<JSONObject>? = null) {
        val changed = (before.rows.keys + next.keys).filterTo(mutableSetOf()) { before.rows[it] != next[it] }
        validateRows(next)
        check(stamps.all { (key,v) -> next[key]?.digest().orEmpty() == v.hash } && next.keys.all { it in stamps })
        val files = db.files(next,changed).toMutableMap()
        if (changed.isNotEmpty()) files["history"] = JSONArray(restored ?: backup(before,next,changed)).toString()
        if (before.index != stamps) files["index"] = stamps.encodeIndex()
        val names = next.images()
        val incoming = JSONObject()
        for (name in names - before.photos.keys) {
            val hash = photos.getValue(name)
            check(hash.matches(Regex("[a-f0-9]{64}")))
            val f = if (image(name).exists()) image(name) else File(stage,hash)
            check(f.isFile && f.digest() == hash) { "图片缺失或同名内容不一致，已中止" }
            incoming.put(name,hash)
        }
        check(base.usableSpace > files.values.sumOf { it.toByteArray().size.toLong() } * 2 + 4_194_304) { "存储空间不足" }
        writeAtomicJson(File(stage,"local"),db.localState().toString())
        files.forEach { (k,v) -> writeAtomicJson(File(stage,k),v) }
        val manifest = JSONObject().put("images",incoming).put("files",JSONArray(files.keys.toList()))
            .put("drop",JSONArray((before.photos.keys - names).toList()))
        writeAtomicJson(File(stage,"plan"),manifest.toString())
    }

    fun verifyCurrent(before: LanSnapshot) = db.locked {
        check(db.read() == before.rows) { "同步期间本机数据有变化，请重新同步" }
    }

    fun commit(before: LanSnapshot, changed: Set<String>) = db.locked {
        check(db.read() == before.rows) { "同步期间本机数据有变化，请重新同步" }
        // 仅保存在本机的待确认凭据、分类统计可能在确认期间变化，提交前保留最新值。
        if (changed.any { it.startsWith("bill:") || it.startsWith("rule:") || it.startsWith("type:") }) {
            val local = JSONObject(File(stage,"local").readText())
            check(local.toString() == db.localState().toString()) { "本机记账信息已变化，请重新同步" }
        }
        check(File(stage,"plan").renameTo(File(base,"ready"))) { "无法提交同步" }
        recoverLan(ctx)
        if (changed.isNotEmpty()) db.refresh(changed)
    }
}
