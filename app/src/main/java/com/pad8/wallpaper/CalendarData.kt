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
import java.util.UUID

internal enum class CalendarKind(val label: String, val priority: Int) {
    EVENT("行程", 0), SPECIAL_DATE("特殊日期", 1), SPECIAL_EVENT("特殊行程", 2);

    companion object {
        // 旧版日期即使勾选过特殊活动，仍保留每年重复和农历语义。
        fun restore(name: String, marked: Boolean): CalendarKind = when (name) {
            "BIRTHDAY", "ANNIVERSARY" -> SPECIAL_DATE
            "EVENT" -> if (marked) SPECIAL_EVENT else EVENT
            else -> valueOf(name)
        }
    }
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
    fun withKind(next: CalendarKind): CalendarItem {
        if (next == kind) return this
        if (next != CalendarKind.SPECIAL_DATE && kind != CalendarKind.SPECIAL_DATE) return copy(kind = next)
        // 行程的提前分钟数不能当作全天提醒时刻。
        return copy(kind = next, minute = null, annual = next == CalendarKind.SPECIAL_DATE,
            reminder = if (minute == null) reminder else reminder?.let { 540 })
    }

    fun priority(showEvents: Boolean, showDates: Boolean): Int = when (kind) {
        CalendarKind.SPECIAL_EVENT -> if (showEvents) kind.priority else 0
        CalendarKind.SPECIAL_DATE -> if (showDates) kind.priority else 0
        CalendarKind.EVENT -> 0
    }

    // 有具体时间的行程记录提前分钟数；全天事项记录当天的本地分钟数。
    fun reminderAt(day: LocalDate, zone: ZoneId): Long? {
        val setting = reminder ?: return null
        val time = if (minute == null) day.atStartOfDay().plusMinutes(setting.toLong()).atZone(zone)
        else day.atStartOfDay().plusMinutes(minute.toLong()).atZone(zone).minusMinutes(setting.toLong())
        return time.toInstant().toEpochMilli()
    }
}

internal fun newCalendarDraft(day: LocalDate) =
    CalendarItem(UUID.randomUUID().toString(), "", CalendarKind.EVENT, day, false, false, null, 540)

internal data class CalendarOccurrence(val item: CalendarItem, val date: LocalDate)

internal object CalendarOccurrences {
    private val order = compareBy<CalendarOccurrence> { it.date }
        .thenByDescending { it.item.kind.priority }
        .thenBy { it.item.minute ?: -1 }
        .thenBy { it.item.title }

    private fun dates(item: CalendarItem, firstYear: Int, lastYear: Int): Sequence<LocalDate> {
        if (!item.annual) return sequenceOf(item.date)
        return sequence {
            if (item.date.year in firstYear..lastYear) yield(item.date)
            val lunar = if (item.lunar) CalendarDates.lunar(item.date) else null
            val anchorYear = lunar?.year ?: item.date.year
            for (year in maxOf(firstYear, anchorYear + 1)..minOf(lastYear, CalendarDates.supportedYears.last)) {
                val date = CalendarDates.anniversary(year, item.date, lunar)
                if (date.year in CalendarDates.supportedYears) yield(date)
            }
        }
    }

    fun between(items: List<CalendarItem>, start: LocalDate, end: LocalDate): List<CalendarOccurrence> =
        items.asSequence().flatMap { item ->
            dates(item, start.year - 1, end.year)
                .filter { it in start..end }
                .map { CalendarOccurrence(item, it) }
        }.sortedWith(order).toList()

    fun specialLabels(
        occurrences: List<CalendarOccurrence>, showEvents: Boolean, showDates: Boolean
    ): Map<LocalDate, String> {
        if (!showEvents && !showDates) return emptyMap()
        return occurrences.filter { it.item.priority(showEvents, showDates) > 0 }
            .groupBy { it.date }.mapValues { (_, events) ->
                val item = events.maxBy { it.item.priority(showEvents, showDates) }.item
                val label = item.title.replace('\n', ' ').replace('\r', ' ')
                if (events.size == 1) label else "$label +${events.size - 1}"
            }
    }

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
    internal fun invalidateLan() {
        cache = null
        changed.value++
    }

    @Synchronized
    fun load(): List<CalendarItem>? {
        cache?.let { return it }
        return try {
            val items = if (!file.exists() && !File(file.path + ".bak").exists()) emptyList() else {
                val rows = JSONArray(String(AtomicFile(file).readFully(), Charsets.UTF_8))
                List(rows.length()) { i ->
                    val row = rows.getJSONObject(i)
                    CalendarItem(
                        row.getString("id"), row.getString("title"), CalendarKind.restore(row.getString("kind"), row.optBoolean("special")),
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
            TodoWidgetCore.scheduleFastRefresh(app)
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

internal enum class CalendarWidgetBackground(val label: String) {
    FROSTED("半透明磨砂"), WHITE("纯白")
}

internal enum class CalendarWidgetTapAction(val label: String) {
    OPEN("打开日历"), QUICK_ADD("桌面快速添加")
}

internal class CalendarPrefs(ctx: Context) {
    private val app = ctx.applicationContext
    private val prefs = app.getSharedPreferences("calendar_prefs", Context.MODE_PRIVATE)
    var specialEventColor: String
        get() = prefs.getString("special_color", "").orEmpty()
        set(value) = updateColor("special_color", value)
    var specialDateColor: String
        get() = prefs.getString("anniversary_color", "sakura") ?: "sakura"
        set(value) = updateColor("anniversary_color", value)
    var showSpecialDates: Boolean
        get() = prefs.getBoolean("widget_anniversaries", true)
        set(value) = updateDisplay("widget_anniversaries", value)

    private fun updateColor(key: String, value: String) {
        prefs.edit().putString(key, value).apply()
        CalendarWidgets.refreshSoon(app)
    }

    var widgetBackground: CalendarWidgetBackground
        get() {
            val saved = prefs.getString("widget_background", null)
            return CalendarWidgetBackground.entries.firstOrNull { it.name == saved } ?: CalendarWidgetBackground.WHITE
        }
        set(value) { prefs.edit().putString("widget_background", value.name).apply() }

    var widgetTapAction: CalendarWidgetTapAction
        get() {
            val saved = prefs.getString("widget_tap_action", null)
            return CalendarWidgetTapAction.entries.firstOrNull { it.name == saved } ?: CalendarWidgetTapAction.QUICK_ADD
        }
        set(value) { prefs.edit().putString("widget_tap_action", value.name).apply() }

    var showLunar: Boolean
        get() = prefs.getBoolean("lunar", true)
        set(value) = updateDisplay("lunar", value)
    var showHolidays: Boolean
        get() = prefs.getBoolean("holidays", true)
        set(value) = updateDisplay("holidays", value)
    var showTodos: Boolean
        get() = prefs.getBoolean("todos", true)
        set(value) = updateDisplay("todos", value)
    var showSpecialEvents: Boolean
        get() = prefs.getBoolean("special_activities", true)
        set(value) = updateDisplay("special_activities", value)

    private fun updateDisplay(key: String, enabled: Boolean) {
        if (prefs.getBoolean(key, true) == enabled) return
        prefs.edit().putBoolean(key, enabled).apply()
        CalendarWidgets.refreshSoon(app)
    }
}
