package com.pad8.wallpaper

import android.content.Context
import android.util.AtomicFile
import org.json.JSONArray
import org.json.JSONObject
import org.json.JSONTokener
import java.io.File
import java.time.LocalDate

internal val lanTables = linkedMapOf(
    "todo" to "todos.json", "memo" to "memos.json", "category" to "memo_categories.json",
    "event" to "calendar_items.json", "ledger" to "bill_ledgers.json", "type" to "bill_categories.json",
    "bill" to "bill_records.json", "memory" to "bill_merchant_memory.json"
)
internal fun File.readAtomic(default: String): String =
    if (exists() || File(path + ".bak").exists()) AtomicFile(this).readFully().toString(Charsets.UTF_8) else default

internal fun imageNames(value: String?): List<String> {
    val arr = value?.let { JSONObject(it).optJSONArray("images") } ?: return emptyList()
    return List(arr.length()) { arr.getString(it).also { name -> require(isMemoImageName(name)) } }
}

internal fun Records.images() = keys.filter { it.startsWith("memo:") }.flatMap { imageNames(get(it)) }.toSet()
internal fun rowKey(table: String, row: JSONObject): String {
    val id = when (table) {
        "rule" -> JSONArray().put(row.getString("ledgerId")).put(row.getString("channel")).put(row.getString("merchant")).toString().digest()
        else -> row.getString("id")
    }
    require(id.isNotBlank())
    return "$table:$id"
}

internal fun validateRows(rows: Records) {
    check(rows.keys.any { it.startsWith("ledger:") }) { "同步后至少需要保留一个账本" }
    val receipts = mutableSetOf<Pair<String,String>>()
    rows.forEach { (key, text) ->
        val table = key.substringBefore(':')
        require(table in lanTables || table == "rule" || table == "check")
        val o = JSONObject(text)
        require(rowKey(table, o) == key)
        when (table) {
            "event" -> {
                LocalDate.ofEpochDay(o.getLong("date"))
                CalendarKind.restore(o.getString("kind"), o.optBoolean("special"))
                o.getString("title")
            }
            "memo" -> imageNames(text)
            "category","ledger","type" -> o.getString("name")
            "memory" -> o.getString("value")
            "check" -> {
                LocalDate.ofEpochDay(o.getString("id").substringBefore(':').toLong())
                require(o.getString("id").substringAfter(':', "").isNotBlank())
                o.getLong("at")
            }
            "bill" -> {
                val book = o.optString("ledgerId", BillRepo.DEFAULT_LEDGER_ID)
                check("ledger:$book" in rows) { "账单所属账本已被删除，请先处理账本冲突" }
                val receipt = o.optString("receiptKey")
                if (receipt.isNotBlank()) check(receipts.add(book to receipt)) { "同一账本存在重复交易凭据，已停止同步，请核对账单" }
            }
        }
    }
}

internal class LanData(private val ctx: Context) {
    val base = File(ctx.noBackupFilesDir, "lan").apply { mkdirs() }
    val images = File(ctx.filesDir, "memo_images").apply { mkdirs() }
    private val memo = MemoRepo.get(ctx)
    private val bill = BillRepo.get(ctx)
    private val calendar = CalendarRepo.get(ctx)
    private val checks = ctx.getSharedPreferences("calendar_todo_completion", Context.MODE_PRIVATE)
    private val localDefaults = mutableMapOf<String, JSONObject>()
    private var pending = JSONArray()

    fun <T> locked(block: () -> T): T = synchronized(CalendarTodos) {
        synchronized(calendar) { synchronized(memo) { synchronized(bill) { block() } } }
    }

    fun read(): Records {
        pending = JSONArray()
        localDefaults.clear()
        memo.backupSnapshot()
        bill.checkLanReadable()
        check(calendar.load() != null) { "日历数据读取失败" }
        val rows = linkedMapOf<String,String>()
        fun add(table: String, o: JSONObject) {
            val k = rowKey(table, o)
            // 两台设备初始化时间和分类使用次数不同，保留本地统计。
            if (table == "type" || table == "ledger") {
                localDefaults[k] = JSONObject(o.toString())
                o.remove("useCount")
                if (k == "ledger:default" || k.startsWith("type:def_")) o.remove("createdAt")
            }
            check(rows.put(k, o.toString()) == null) { "本机存在重复记录编号，已停止同步" }
        }
        lanTables.forEach { (table, name) ->
            val f = File(ctx.filesDir, name)
            val root = JSONTokener(f.readAtomic(if (table == "memory") "{}" else "[]")).nextValue()
            when {
                table == "memory" -> (root as JSONObject).fields().forEach { k ->
                    add(table, JSONObject().put("id", k).put("value", root.getString(k)))
                }
                table == "bill" && root is JSONObject -> {
                    pending = root.optJSONArray("confirmedPendingIds") ?: JSONArray()
                    root.getJSONArray("records").objects().forEach { add(table, it) }
                    root.optJSONArray("autoRules")?.objects()?.forEach { add("rule", it) }
                }
                else -> (root as JSONArray).objects().forEach { add(table, it) }
            }
        }
        val all = checks.all
        all.forEach { (day, set) ->
            if (set is Set<*> && day.toLongOrNull() != null) set.forEach { id ->
                val k = "$day:$id"
                add("check", JSONObject().put("id", k).put("at", all[k] as? Long ?: 0L))
            }
        }
        return rows
    }

    fun localState() = JSONObject().put("pending", pending).put("defaults", JSONObject(localDefaults))

    fun files(rows: Records, changed: Set<String>): Map<String,String> {
        val tables = changed.map { it.substringBefore(':') }.toSet()
        val result = mutableMapOf<String,String>()
        fun entries(t: String) = rows.filterKeys { it.startsWith("$t:") }.map { (key,value) ->
            val o = JSONObject(value)
            if (t == "type") o.put("useCount", localDefaults[key]?.optInt("useCount") ?: 0)
            if (key == "ledger:default" || key.startsWith("type:def_"))
                o.put("createdAt", localDefaults[key]?.optLong("createdAt") ?: 0L)
            o
        }
        for ((table,name) in lanTables) {
            if (table !in tables && !(table == "bill" && "rule" in tables)) continue
            val list = entries(table)
            result[name] = when (table) {
                "memory" -> JSONObject().apply { list.forEach { put(it.getString("id"), it.getString("value")) } }
                "bill" -> JSONObject().put("records", JSONArray(list.sortedByDescending { it.optLong("timestamp") }))
                    .put("confirmedPendingIds", pending).put("autoRules", JSONArray(entries("rule")))
                else -> JSONArray(list)
            }.toString()
        }
        if ("check" in tables) result["checks"] = JSONArray(entries("check")).toString()
        return result
    }

    fun refresh(changed: Set<String>) {
        val tables = changed.mapTo(hashSetOf()) { it.substringBefore(':') }
        if (tables.any { it == "memo" || it == "category" || it == "todo" }) memo.invalidateLan()
        if (tables.any { it in listOf("bill", "rule", "memory", "type", "ledger") }) bill.invalidateLan()
        if ("ledger" in tables) {
            val ids = bill.loadLedgers().map { it.id }
            val prefs = BillPrefs(ctx)
            if (prefs.defaultLedgerId !in ids) prefs.defaultLedgerId = ids.first()
            if (prefs.activeLedgerId !in ids) prefs.activeLedgerId = ids.first()
            prefs.lastSelectedLedgerIds = prefs.lastSelectedLedgerIds.intersect(ids.toSet()).ifEmpty { setOf(ids.first()) }
        }
        if ("check" in tables) CalendarTodos.invalidateLan()
        if ("event" in tables) {
            calendar.invalidateLan()
            val events = calendar.load().orEmpty().associateBy { it.id }
            for (key in changed) if (key.startsWith("event:")) {
                val id = key.substringAfter(':')
                CalendarReminders.cancel(ctx, id)
                events[id]?.let { CalendarReminders.schedule(ctx, it) }
            }
        }
        if ("todo" in tables) {
            val todos = memo.loadTodos().associateBy { it.id }
            for (key in changed) if (key.startsWith("todo:")) {
                val id = key.substringAfter(':')
                val item = todos[id]
                if (item == null) TodoReminder.cancel(ctx, id) else TodoReminder.schedule(ctx, item)
            }
        }
        if ("todo" in tables || "event" in tables) CalendarWidgets.refreshSoon(ctx)
        if (tables.any { it == "todo" || it == "event" || it == "category" || it == "check" })
            TodoWidgetCore.scheduleFastRefresh(ctx)
    }
}
