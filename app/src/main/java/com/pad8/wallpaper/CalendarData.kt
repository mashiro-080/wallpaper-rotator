package com.pad8.wallpaper

import android.content.Context
import android.util.AtomicFile
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

internal enum class CalendarKind(val label: String) {
    EVENT("行程"), BIRTHDAY("生日"), ANNIVERSARY("纪念日")
}

internal data class CalendarItem(
    val id: String,
    val title: String,
    val kind: CalendarKind,
    val date: LocalDate,
    val lunar: Boolean,
    val annual: Boolean,
    val minute: Int?,
    val reminder: Int?
) {
    // 有具体时间的行程记录提前分钟数；全天事项记录当天的本地分钟数。
    fun reminderAt(day: LocalDate, zone: ZoneId): Long? {
        val setting = reminder ?: return null
        val time = day.atStartOfDay().plusMinutes((minute?.minus(setting) ?: setting).toLong())
        return time.atZone(zone).toInstant().toEpochMilli()
    }
}

internal data class CalendarOccurrence(val item: CalendarItem, val date: LocalDate)

internal object CalendarOccurrences {
    private fun dates(item: CalendarItem, firstYear: Int, lastYear: Int): Sequence<LocalDate> {
        if (!item.annual) return sequenceOf(item.date)
        val lunar = if (item.lunar) CalendarDates.lunar(item.date) else null
        return (maxOf(firstYear, CalendarDates.supportedYears.first)..minOf(lastYear, CalendarDates.supportedYears.last)).asSequence()
            .map { CalendarDates.anniversary(it, item.date, lunar) }
            .filter { it >= item.date && it.year in CalendarDates.supportedYears }
    }

    fun between(items: List<CalendarItem>, start: LocalDate, end: LocalDate): List<CalendarOccurrence> =
        items.flatMap { item ->
            dates(item, start.year - 1, end.year)
                .filter { it in start..end }
                .map { CalendarOccurrence(item, it) }
                .toList()
        }.sortedWith(compareBy({ it.date }, { it.item.minute ?: -1 }, { it.item.title }))

    fun next(item: CalendarItem, after: Long, zone: ZoneId): CalendarOccurrence? {
        if (item.reminder == null) return null
        val year = Instant.ofEpochMilli(after).atZone(zone).year
        return dates(item, year - 1, maxOf(year, item.date.year) + 2)
            .firstOrNull { (item.reminderAt(it, zone) ?: Long.MIN_VALUE) > after }
            ?.let { CalendarOccurrence(item, it) }
    }

    fun nextOnOrAfter(item: CalendarItem, day: LocalDate): LocalDate? =
        dates(item, day.year - 1, maxOf(day.year, item.date.year) + 2).firstOrNull { it >= day }

    fun todos(items: List<TodoItem>, zone: ZoneId): Map<LocalDate, List<TodoItem>> =
        items.asSequence().filter { !it.done && it.dueAt > 0 }
            .sortedBy { it.dueAt }
            .groupBy { Instant.ofEpochMilli(it.dueAt).atZone(zone).toLocalDate() }
}

internal class CalendarRepo private constructor(private val app: Context) {
    private val file = File(app.filesDir, "calendar_items.json")
    private val changed = MutableStateFlow(0L)
    val revision = changed.asStateFlow()
    private var cache: List<CalendarItem>? = null

    @Synchronized
    fun load(): List<CalendarItem>? {
        cache?.let { return it }
        return try {
            val items = if (!file.exists() && !File(file.path + ".bak").exists()) emptyList() else {
                val rows = JSONArray(String(AtomicFile(file).readFully(), Charsets.UTF_8))
                List(rows.length()) { i ->
                    val row = rows.getJSONObject(i)
                    CalendarItem(
                        row.getString("id"), row.getString("title"), CalendarKind.valueOf(row.getString("kind")),
                        LocalDate.ofEpochDay(row.getLong("date")), row.optBoolean("lunar"), row.optBoolean("annual"),
                        row.optInt("minute", -1).takeIf { it in 0..1439 },
                        row.optInt("reminder", -1).takeIf { it >= 0 }
                    )
                }
            }
            items.also { cache = it }
        } catch (e: Exception) {
            AppLog.d(app, "calendar", "读取日历事项失败", e)
            null
        }
    }

    @Synchronized
    fun save(item: CalendarItem): Boolean {
        val items = load() ?: return false
        val next = if (items.any { it.id == item.id }) items.map { if (it.id == item.id) item else it } else items + item
        if (!persist(next)) return false
        CalendarReminders.cancel(app, item.id)
        CalendarReminders.schedule(app, item)
        return true
    }

    @Synchronized
    fun delete(id: String): Boolean {
        val items = load() ?: return false
        if (!persist(items.filterNot { it.id == id })) return false
        CalendarReminders.cancel(app, id)
        return true
    }

    private fun persist(items: List<CalendarItem>): Boolean {
        return try {
            val rows = JSONArray()
            items.forEach { item ->
                rows.put(JSONObject().put("id", item.id).put("title", item.title).put("kind", item.kind.name)
                    .put("date", item.date.toEpochDay()).put("lunar", item.lunar).put("annual", item.annual)
                    .put("minute", item.minute ?: -1).put("reminder", item.reminder ?: -1))
            }
            writeAtomicJson(file, rows.toString())
            cache = items
            changed.value++
            CalendarWidgets.refreshSoon(app)
            true
        } catch (e: Exception) {
            AppLog.d(app, "calendar", "保存日历事项失败", e)
            false
        }
    }

    companion object {
        @Volatile private var instance: CalendarRepo? = null
        fun get(ctx: Context): CalendarRepo = instance ?: synchronized(this) {
            instance ?: CalendarRepo(ctx.applicationContext).also { instance = it }
        }
    }
}

internal class CalendarPrefs(ctx: Context) {
    private val prefs = ctx.applicationContext.getSharedPreferences("calendar_prefs", Context.MODE_PRIVATE)
    var showLunar: Boolean
        get() = prefs.getBoolean("lunar", true)
        set(value) { prefs.edit().putBoolean("lunar", value).apply() }
    var showHolidays: Boolean
        get() = prefs.getBoolean("holidays", true)
        set(value) { prefs.edit().putBoolean("holidays", value).apply() }
    var showTodos: Boolean
        get() = prefs.getBoolean("todos", true)
        set(value) { prefs.edit().putBoolean("todos", value).apply() }
}
