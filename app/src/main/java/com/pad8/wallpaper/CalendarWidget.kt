package com.pad8.wallpaper

import android.app.AlarmManager
import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.text.SpannableString
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.style.ForegroundColorSpan
import android.text.style.RelativeSizeSpan
import android.view.View
import android.widget.RemoteViews
import androidx.compose.material3.ColorScheme
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.concurrent.atomic.AtomicBoolean

internal enum class CalendarWidgetType(val provider: Class<out CalendarWidgetProvider>, val layout: Int) {
    TODAY(CalendarTodayWidget::class.java, R.layout.calendar_widget_today),
    WEEK(CalendarWeekWidget::class.java, R.layout.calendar_widget_week_strip),
    MONTH(CalendarMonthWidget::class.java, R.layout.calendar_widget_month),
    MONTH_AGENDA(CalendarMonthAgendaWidget::class.java, R.layout.calendar_widget_month),
    AGENDA(CalendarAgendaWidget::class.java, R.layout.calendar_widget_agenda),
    COUNTDOWN(CalendarCountdownProvider::class.java, R.layout.calendar_widget_countdown),
    COUNTDOWN_WIDE(CalendarWideCountdownProvider::class.java, R.layout.calendar_widget_countdown_wide);

    val countdown: Boolean get() = this == COUNTDOWN || this == COUNTDOWN_WIDE

    fun component(ctx: Context) = ComponentName(ctx, provider)
}

internal object CalendarWidgets {
    private val queued = AtomicBoolean(false)

    fun refreshSoon(ctx: Context) {
        val app = ctx.applicationContext
        if (!queued.compareAndSet(false, true)) return
        AppExecutors.bg.execute {
            queued.set(false)
            runCatching { refresh(app) }.onFailure { AppLog.d(app, "calendar", "刷新日历组件失败", it) }
        }
    }

    @Synchronized
    fun refresh(ctx: Context, type: CalendarWidgetType? = null, ids: IntArray = intArrayOf()) {
        val manager = AppWidgetManager.getInstance(ctx)
        val active = if (type == null) CalendarWidgetType.entries.associateWith {
            manager.getAppWidgetIds(it.component(ctx))
        }.filterValues { it.isNotEmpty() }
        else if (ids.isNotEmpty()) mapOf(type to ids) else emptyMap()

        if (active.isEmpty()) {
            val hasCalendar = type != null && CalendarWidgetType.entries.any {
                manager.getAppWidgetIds(it.component(ctx)).isNotEmpty()
            }
            if (!hasCalendar && !TodoWidgetCore.hasWidgets(ctx, manager)) {
                scheduleMidnight(ctx, null)
                return
            }
        }
        val zone = ZoneId.systemDefault()
        val today = LocalDate.now(zone)
        runCatching { scheduleMidnight(ctx, today.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()) }
            .onFailure { AppLog.d(ctx, "calendar", "安排日历组件跨天刷新失败", it) }

        if (active.isEmpty()) return

        val settings = Prefs(ctx)
        val appearance = settings.themeAppearance
        val dark = when (appearance) {
            "dark" -> true
            "light" -> false
            else -> ctx.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES
        }
        val calendarPrefs = CalendarPrefs(ctx)
        val action = calendarPrefs.widgetTapAction
        val frosted = calendarPrefs.widgetBackground == CalendarWidgetBackground.FROSTED
        val darkCard = frosted && dark
        val background = if (frosted) todoWidgetFrostedFill(lightText = darkCard, alpha = if (darkCard) 198 else 185)
            else Color.White.toArgb()
        val colors = buildScheme(accentOf(settings.themeAccent), darkCard, appearance != "auto")
        val data = WidgetCalendar(ctx, today, zone, calendarPrefs, colors, background, action)
        active.forEach { (kind, widgetIds) ->
            runCatching {
                if (kind.countdown) CalendarCountdownWidget.update(
                    ctx, manager, widgetIds, data.items, today, colors, background, action, kind,
                    data::labels, calendarPrefs.showSpecialActivities
                )
                else manager.updateAppWidget(widgetIds, data.views(kind))
            }.onFailure { AppLog.d(ctx, "calendar", "刷新日历组件失败 (${kind.name})", it) }
        }
    }

    private fun scheduleMidnight(ctx: Context, next: Long?) {
        val alarm = ctx.getSystemService(AlarmManager::class.java) ?: return
        val intent = Intent(ctx, CalendarReceiver::class.java).setAction(CalendarReminders.WIDGET_TICK)
        val lookup = if (next == null) PendingIntent.FLAG_NO_CREATE else PendingIntent.FLAG_UPDATE_CURRENT
        val pi = PendingIntent.getBroadcast(ctx, 0, intent, PendingIntent.FLAG_IMMUTABLE or lookup) ?: return
        if (next == null) {
            alarm.cancel(pi)
            pi.cancel()
        } else {
            setIdleAlarmWithFallback(alarm, AlarmManager.RTC, next, pi)
        }
    }
}

private class WidgetCalendar(
    private val ctx: Context,
    private val today: LocalDate,
    private val zone: ZoneId,
    private val prefs: CalendarPrefs,
    private val colors: ColorScheme,
    private val background: Int,
    private val action: CalendarWidgetTapAction
) {
    private val showLunar = prefs.showLunar
    private val showHolidays = prefs.showHolidays
    private val showSpecial = prefs.showSpecialActivities
    val items by lazy(LazyThreadSafetyMode.NONE) { CalendarRepo.get(ctx).load().orEmpty() }
    private val todos by lazy(LazyThreadSafetyMode.NONE) {
        if (prefs.showTodos) CalendarOccurrences.todos(MemoRepo.get(ctx).loadTodos(), zone) else emptyMap()
    }
    private val dayLabels = mutableMapOf<LocalDate, CalendarDayLabels>()
    private val occurrenceCache = mutableMapOf<Pair<LocalDate, LocalDate>, List<CalendarOccurrence>>()

    private fun occurrences(from: LocalDate, to: LocalDate): List<CalendarOccurrence> =
        occurrenceCache.getOrPut(from to to) { CalendarOccurrences.between(items, from, to) }

    fun labels(day: LocalDate): CalendarDayLabels = dayLabels.getOrPut(day) {
        CalendarDates.labels(day, showLunar, showHolidays)
    }

    private val dateLinks = mutableMapOf<LocalDate, PendingIntent>()

    private fun tap(day: LocalDate): PendingIntent = dateLinks.getOrPut(day) {
        CalendarLinks.widgetTap(ctx, day, action)
    }

    fun views(kind: CalendarWidgetType): RemoteViews = RemoteViews(ctx.packageName, kind.layout).apply {
        setInt(R.id.calendar_widget_body, "setBackgroundColor", background)
        when (kind) {
            CalendarWidgetType.TODAY -> bindToday()
            CalendarWidgetType.WEEK -> bindWeek()
            CalendarWidgetType.MONTH -> bindMonth(showAgenda = false)
            CalendarWidgetType.MONTH_AGENDA -> bindMonth(showAgenda = true)
            CalendarWidgetType.AGENDA -> bindAgenda()
            else -> error("倒计时使用独立布局")
        }
    }

    private fun RemoteViews.bindToday() {
        val labels = labels(today)
        val weekdayAndLunar = listOfNotNull("周${weekday(today)}", labels.lunar?.label()).joinToString(" · ")
        val special = CalendarOccurrences.specialLabels(occurrences(today, today), showSpecial)[today]
        val detail = if (special == null) listOfNotNull(weekdayAndLunar, labels.holidayCaption).joinToString("\n")
        else appendSpecialLine(listOfNotNull(weekdayAndLunar, labels.holidayCaption).joinToString(" · "), special, today)
        setTextViewText(R.id.calendar_widget_title, "${today.monthValue} 月 ${today.dayOfMonth} 日")
        setTextViewText(R.id.calendar_widget_detail, detail)
        setContentDescription(R.id.calendar_widget_detail,
            listOfNotNull("周${weekday(today)}", labels.detail().takeIf { it.isNotEmpty() },
                special?.let { "特殊活动 $it" }).joinToString(" · "))
        setTextColor(R.id.calendar_widget_title, colors.onSurface.toArgb())
        setTextColor(R.id.calendar_widget_detail, colors.onSurfaceVariant.toArgb())
        setOnClickPendingIntent(R.id.calendar_widget_body, tap(today))
    }

    private fun RemoteViews.bindWeek() {
        val start = CalendarDates.weekStart(today)
        val days = List(7) { start.plusDays(it.toLong()) }
        val events = occurrences(days.first(), days.last())
        bindDays(
            days, events.mapTo(HashSet()) { it.date },
            CalendarOccurrences.specialLabels(events, showSpecial), compact = true
        )
    }

    private fun RemoteViews.bindMonth(showAgenda: Boolean) {
        val month = YearMonth.from(today)
        val days = CalendarDates.monthGrid(month)
        val events = occurrences(days.first(), days.last())
        val marked = events.mapTo(HashSet()) { it.date }
        val specialLabels = CalendarOccurrences.specialLabels(events, showSpecial)
        bindHeader("${month.year} 年 ${month.monthValue} 月")
        removeAllViews(R.id.calendar_widget_rows)
        val week = RemoteViews(ctx.packageName, R.layout.calendar_widget_week)
        cells.forEachIndexed { index, cell ->
            week.setTextViewText(cell, WEEKDAYS[index].toString())
            week.setTextColor(cell, colors.onSurfaceVariant.toArgb())
        }
        addView(R.id.calendar_widget_rows, week)
        days.chunked(7).forEach { row ->
            addView(R.id.calendar_widget_rows, RemoteViews(ctx.packageName, R.layout.calendar_widget_week).apply {
                bindDays(row, marked, specialLabels, compact = false)
            })
        }

        val agenda = R.id.calendar_widget_month_agenda
        setViewVisibility(agenda, if (showAgenda) View.VISIBLE else View.GONE)
        if (showAgenda) {
            val title = "今日行程"
            val entries = agendaLines(today, today).take(2).map { it.format(includeDate = false) }
            val detail = entries.ifEmpty { listOf("今天暂无事项") }.joinToString("\n")
            setTextViewText(agenda, SpannableString("$title\n$detail").apply {
                setSpan(android.text.style.StyleSpan(android.graphics.Typeface.BOLD), 0, title.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            })
            setTextColor(agenda, colors.onSurface.toArgb())
            setOnClickPendingIntent(agenda, CalendarLinks.pending(ctx, today))
        }
    }

    private fun RemoteViews.bindHeader(title: String) {
        setTextViewText(R.id.calendar_widget_title, title)
        setTextColor(R.id.calendar_widget_title, colors.onSurface.toArgb())
        setTextColor(R.id.calendar_widget_add, colors.primary.toArgb())
        val openCalendar = CalendarLinks.pending(ctx, today)
        setOnClickPendingIntent(R.id.calendar_widget_title, openCalendar)
        setOnClickPendingIntent(R.id.calendar_widget_icon, openCalendar)
        setOnClickPendingIntent(R.id.calendar_widget_add, CalendarLinks.widgetTap(ctx, today, action, addInApp = true))
    }

    private fun appendSpecialLine(text: CharSequence, special: String, day: LocalDate): CharSequence =
        SpannableStringBuilder(text).append("\n").apply {
            val start = length
            append(special)
            val accent = if (day == today) colors.onPrimaryContainer else colors.primary
            setSpan(ForegroundColorSpan(accent.toArgb()), start, length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            setSpan(RelativeSizeSpan(0.86f), start, length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        }

    private fun RemoteViews.bindDays(
        days: List<LocalDate>, marked: Set<LocalDate>, specialLabels: Map<LocalDate, String>, compact: Boolean
    ) {
        days.forEachIndexed { index, day ->
            val cell = cells[index]
            val labels = labels(day)
            val holiday = labels.holiday
            val hasItem = day in marked || day in todos
            val special = specialLabels[day]
            val label = "${day.dayOfMonth}${labels.badge}${if (hasItem && special == null) "•" else ""}"
            val text = when {
                compact && special == null -> weekLabel(day, label, labels.cellCaption)
                special != null -> {
                    val heading = if (compact) "${weekday(day)} $label" else label
                    appendSpecialLine(listOfNotNull(heading, labels.cellCaption).joinToString("\n"), special, day)
                }
                else -> listOfNotNull(label, labels.cellCaption).joinToString("\n")
            }
            val color = when {
                day == today -> colors.onPrimaryContainer
                !compact && day.month != today.month -> colors.onSurfaceVariant.copy(alpha = 0.65f)
                holiday?.rest == true -> colors.error
                holiday?.work == true -> colors.tertiary
                else -> colors.onSurface
            }
            val fill = when {
                day == today -> colors.primaryContainer
                holiday?.rest == true -> colors.errorContainer.copy(alpha = 0.32f)
                else -> Color.Transparent
            }
            setInt(cell, "setBackgroundColor", fill.toArgb())
            setTextColor(cell, color.toArgb())
            setTextViewText(cell, text)
            setContentDescription(cell, listOfNotNull(
                "${day.format(dayFormat)} 周${weekday(day)}",
                labels.detail().takeIf { it.isNotEmpty() },
                special?.let { "特殊活动 $it" } ?: "有事项".takeIf { hasItem }
            ).joinToString("，"))
            setOnClickPendingIntent(cell, tap(day))
        }
    }

    private fun RemoteViews.bindAgenda() {
        val lines = agendaLines(today, today.plusDays(13))
        bindHeader("近日行程")
        agendaRows.forEachIndexed { index, id ->
            val line = lines.getOrNull(index)
            val text = line?.format(includeDate = true) ?: if (index == 0) "近期没有事项" else ""
            setTextColor(id, (if (line == null) colors.onSurfaceVariant else colors.onSurface).toArgb())
            setTextViewText(id, text)
            setOnClickPendingIntent(id, tap(line?.date ?: today))
        }
    }

    private fun agendaLines(from: LocalDate, to: LocalDate): List<AgendaLine> {
        val events = occurrences(from, to)
            .map {
                AgendaLine(
                    it.date, it.item.minute ?: -1, "${it.item.displayKind(showSpecial)} · ${it.item.title}",
                    special = showSpecial && it.item.isSpecial
                )
            }
        val upcomingTodos = todos.filterKeys { it in from..to }.flatMap { (day, list) ->
            list.map { AgendaLine(day, 1440, "待办 · ${it.title}") }
        }
        return (events + upcomingTodos).sortedWith(compareBy<AgendaLine> { it.date }.thenByDescending { it.special }.thenBy { it.minute })
    }

    private fun AgendaLine.format(includeDate: Boolean): String {
        val date = if (includeDate) {
            val labels = labels(date)
            listOfNotNull(date.format(dayFormat) + labels.badge, labels.cellCaption).joinToString(" ")
        } else null
        val clock = minute.takeIf { it in 0..1439 }?.let(::formatCalendarMinute)
        return listOfNotNull(date, clock, title).joinToString(" ")
    }

    private data class AgendaLine(val date: LocalDate, val minute: Int, val title: String, val special: Boolean = false)

    private companion object {
        val dayFormat: DateTimeFormatter = DateTimeFormatter.ofPattern("M/d")
        const val WEEKDAYS = "一二三四五六日"
        val cells = intArrayOf(R.id.cal_w0, R.id.cal_w1, R.id.cal_w2, R.id.cal_w3, R.id.cal_w4, R.id.cal_w5, R.id.cal_w6)
        val agendaRows = intArrayOf(R.id.calendar_widget_item1, R.id.calendar_widget_item2, R.id.calendar_widget_item3)

        fun weekday(day: LocalDate) = WEEKDAYS[day.dayOfWeek.value - 1]

        fun weekLabel(day: LocalDate, label: String, caption: String?): CharSequence =
            SpannableString(listOfNotNull(weekday(day).toString(), label, caption).joinToString("\n")).apply {
                setSpan(RelativeSizeSpan(0.86f), 0, 1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                setSpan(RelativeSizeSpan(1.15f), 2, 2 + label.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                if (caption != null) {
                    setSpan(RelativeSizeSpan(0.8f), 3 + label.length, length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                }
            }
    }
}

abstract class CalendarWidgetProvider internal constructor(private val type: CalendarWidgetType) : AppWidgetProvider() {
    private fun update(context: Context, ids: IntArray) {
        val pending = goAsync()
        val app = context.applicationContext
        AppExecutors.bg.execute {
            try {
                CalendarWidgets.refresh(app, type, ids)
            } catch (e: Exception) {
                AppLog.d(app, "calendar", "更新日历组件失败", e)
            } finally {
                pending.finish()
            }
        }
    }

    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) = update(context, ids)
    override fun onDisabled(context: Context) = update(context, intArrayOf())

    override fun onDeleted(context: Context, appWidgetIds: IntArray) {
        if (type.countdown) CountdownPrefs(context).delete(appWidgetIds)
    }

    override fun onRestored(context: Context, oldWidgetIds: IntArray, newWidgetIds: IntArray) {
        if (type.countdown) CountdownPrefs(context).restore(oldWidgetIds, newWidgetIds)
    }
}

class CalendarTodayWidget : CalendarWidgetProvider(CalendarWidgetType.TODAY)
class CalendarWeekWidget : CalendarWidgetProvider(CalendarWidgetType.WEEK)
class CalendarMonthWidget : CalendarWidgetProvider(CalendarWidgetType.MONTH)
class CalendarMonthAgendaWidget : CalendarWidgetProvider(CalendarWidgetType.MONTH_AGENDA)
class CalendarAgendaWidget : CalendarWidgetProvider(CalendarWidgetType.AGENDA)
class CalendarCountdownProvider : CalendarWidgetProvider(CalendarWidgetType.COUNTDOWN)
class CalendarWideCountdownProvider : CalendarWidgetProvider(CalendarWidgetType.COUNTDOWN_WIDE)
