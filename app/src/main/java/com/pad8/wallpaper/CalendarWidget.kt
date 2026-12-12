package com.pad8.wallpaper

import android.app.AlarmManager
import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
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
    MONTH_SIMPLE(CalendarSimpleMonthWidget::class.java, R.layout.calendar_widget_tablet),
    MONTH_GRID(CalendarGridMonthWidget::class.java, R.layout.calendar_widget_tablet),
    AGENDA(CalendarAgendaWidget::class.java, R.layout.calendar_widget_agenda),
    COUNTDOWN(CalendarCountdownProvider::class.java, R.layout.calendar_widget_countdown);

    val monthly: Boolean get() = this == MONTH_SIMPLE || this == MONTH_GRID
    val countdown: Boolean get() = this == COUNTDOWN

    fun component(ctx: Context) = ComponentName(ctx, provider)
}

/** 每个桌面实例各自记住正在查看的月份。回到当月就取消固定，跨月后随系统日期更新。 */
internal object CalendarMonthPages {
    private const val PREVIOUS = "com.pad8.wallpaper.MONTH_PREVIOUS"
    private const val NEXT = "com.pad8.wallpaper.MONTH_NEXT"
    private const val TODAY = "com.pad8.wallpaper.MONTH_TODAY"

    private fun prefs(ctx: Context) = ctx.getSharedPreferences("calendar_widget_pages", Context.MODE_PRIVATE)

    fun current(ctx: Context, id: Int, today: LocalDate): YearMonth {
        val actual = YearMonth.from(today)
        val raw = prefs(ctx).getString(id.toString(), null) ?: return actual
        val saved = runCatching { YearMonth.parse(raw) }.getOrNull()
        return saved?.takeIf { it.year in CalendarDates.supportedYears } ?: actual
    }

    fun link(ctx: Context, type: CalendarWidgetType, id: Int, step: Int): PendingIntent {
        val action = when (step) { -1 -> PREVIOUS; 1 -> NEXT; else -> TODAY }
        val intent = Intent(ctx, type.provider).setAction(action).putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id)
        return PendingIntent.getBroadcast(ctx, id, intent, PendingIntent.FLAG_IMMUTABLE)
    }

    // 在广播主线程依次处理点击，快速连点也从最新月份继续计算。
    fun change(ctx: Context, type: CalendarWidgetType, intent: Intent): Int? {
        val step = when (intent.action) {
            PREVIOUS -> -1L
            NEXT -> 1L
            TODAY -> 0L
            else -> return null
        }
        val id = intent.getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, AppWidgetManager.INVALID_APPWIDGET_ID)
        if (id <= 0 || AppWidgetManager.getInstance(ctx).getAppWidgetInfo(id)?.provider != type.component(ctx)) return null
        val today = LocalDate.now()
        val actual = YearMonth.from(today)
        val month = if (step == 0L) actual else current(ctx, id, today).plusMonths(step)
        if (month.year !in CalendarDates.supportedYears) return null
        val edit = prefs(ctx).edit()
        if (month == actual) edit.remove(id.toString()) else edit.putString(id.toString(), month.toString())
        edit.apply()
        return id
    }

    fun clear(ctx: Context, ids: IntArray) {
        val edit = prefs(ctx).edit()
        ids.forEach { edit.remove(it.toString()) }
        edit.apply()
    }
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
        val calendarPrefs = CalendarPrefs(ctx)
        val action = calendarPrefs.widgetTapAction
        val background = calendarWidgetFill(calendarPrefs, TodoWidgetPrefs(ctx))
        val colors = buildScheme(accentOf(settings.themeAccent), isDarkFill(background), appearance != "auto")
        val data = WidgetCalendar(ctx, today, zone, calendarPrefs, colors, background, action)
        active.forEach { (kind, widgetIds) ->
            runCatching {
                if (kind.countdown) CalendarCountdownWidget.update(
                    ctx, manager, widgetIds, data.items, today, colors, background, action, kind,
                    data::labels, calendarPrefs.showSpecialEvents, calendarPrefs.showSpecialDates
                )
                else if (kind.monthly) widgetIds.forEach { id ->
                    manager.updateAppWidget(id, data.views(kind, id))
                } else manager.updateAppWidget(widgetIds, data.views(kind))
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

internal fun calendarWidgetFill(calendar: CalendarPrefs, todo: TodoWidgetPrefs): Int =
    if (calendar.widgetBackground == CalendarWidgetBackground.FROSTED)
        todoWidgetFrostedFill(todo.textTheme != "dark", todo.backgroundAlpha)
    else Color.White.toArgb()

private fun isDarkFill(fill: Int) = android.graphics.Color.red(fill) < 128

internal fun RemoteViews.calendarBackground(fill: Int) {
    setInt(R.id.calendar_widget_body, "setBackgroundColor", fill)
    val border = when {
        fill == Color.White.toArgb() -> 0
        isDarkFill(fill) -> R.drawable.calendar_border_dark
        else -> R.drawable.calendar_border_light
    }
    setInt(R.id.calendar_border, "setBackgroundResource", border)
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
    private val showSpecial = prefs.showSpecialEvents
    private val showDates = prefs.showSpecialDates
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

    fun views(kind: CalendarWidgetType, id: Int = AppWidgetManager.INVALID_APPWIDGET_ID): RemoteViews =
        RemoteViews(ctx.packageName, kind.layout).apply {
            calendarBackground(background)
            when {
                kind.monthly -> {
                    val month = CalendarMonthPages.current(ctx, id, today)
                    val width = runCatching {
                        AppWidgetManager.getInstance(ctx).getAppWidgetOptions(id)
                            .getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH)
                    }.getOrDefault(0)
                    bindTabletMonth(month, kind == CalendarWidgetType.MONTH_GRID, width)
                    bindNavigation(kind, id, month)
                }
                kind == CalendarWidgetType.AGENDA -> bindAgenda()
                else -> error("倒计时使用独立布局")
            }
        }

    private fun RemoteViews.bindNavigation(kind: CalendarWidgetType, id: Int, month: YearMonth) {
        fun arrow(view: Int, step: Int) {
            val enabled = month.plusMonths(step.toLong()).year in CalendarDates.supportedYears
            setViewVisibility(view, if (enabled) View.VISIBLE else View.INVISIBLE)
            setTextColor(view, colors.primary.toArgb())
            setOnClickPendingIntent(view, CalendarMonthPages.link(ctx, kind, id, step))
        }
        arrow(R.id.calendar_previous, -1)
        arrow(R.id.calendar_next, 1)
        val isCurrent = month == YearMonth.from(today)
        setTextViewText(R.id.calendar_widget_detail, if (isCurrent) labels(today).lunar?.label().orEmpty() else "今天")
        setTextColor(R.id.calendar_widget_detail, (if (isCurrent) colors.onSurfaceVariant else colors.primary).toArgb())
        setOnClickPendingIntent(R.id.calendar_widget_detail, if (isCurrent) CalendarLinks.pending(ctx, today)
            else CalendarMonthPages.link(ctx, kind, id, 0))
        setOnClickPendingIntent(R.id.calendar_widget_title, CalendarLinks.pending(ctx, if (isCurrent) today else month.atDay(1)))
        setContentDescription(R.id.calendar_widget_title, "${month.year}年${month.monthValue}月，打开日历")
    }

    private fun captionColor(key: String): Color {
        val chosen = ACCENTS.firstOrNull { it.key == key } ?: return colors.primary
        // 浅色底加深彩字，深色底提亮，保留用户选中的色相。
        return androidx.compose.ui.graphics.lerp(chosen.seed, colors.onSurface,
            if (colors.onSurface.red > 0.5f) 0.42f else 0.22f)
    }

    private fun RemoteViews.bindTabletMonth(month: YearMonth, grid: Boolean, width: Int) {
        val days = CalendarDates.monthGrid(month)
        val events = occurrences(days.first(), days.last()).groupBy { it.date }
        // 宽月历保持日期居中，窄月历给右上角圆形角标让出空间。
        val badgeSpace = if (width >= 270) 0 else kotlin.math.ceil(ctx.resources.displayMetrics.density * 9f).toInt()
        val specialEventColor = captionColor(prefs.specialEventColor)
        val specialDateColor = captionColor(prefs.specialDateColor)
        setTextViewText(R.id.calendar_widget_title, month.format(monthFormat))
        setTextColor(R.id.calendar_widget_title, colors.onSurface.toArgb())
        cells.forEachIndexed { index, id ->
            setTextViewText(id, WEEKDAYS[index].toString())
            setTextColor(id, (if (index >= 5) colors.primary else colors.onSurface).toArgb())
        }
        removeAllViews(R.id.calendar_widget_rows)
        days.chunked(7).forEach { week ->
            val row = RemoteViews(ctx.packageName, R.layout.calendar_tablet_row)
            week.forEach { day ->
                val dayLabels = labels(day)
                val daily = events[day].orEmpty()
                val event = daily.maxByOrNull { it.item.priority(showSpecial, showDates) }
                    ?.takeIf { it.item.priority(showSpecial, showDates) > 0 }
                val caption = event?.item?.title?.replace('\n', ' ') ?: dayLabels.lunar?.let {
                    if (it.day == 1) it.monthLabel() else it.dayLabel()
                }.orEmpty()
                val selected = day == today
                val adjacent = YearMonth.from(day) != month
                val number = when {
                    selected -> colors.onPrimary
                    adjacent -> colors.onSurfaceVariant.copy(alpha = 0.52f)
                    day.dayOfWeek.value >= 6 -> colors.primary
                    else -> colors.onSurface
                }
                val subtitle = when {
                    selected -> colors.onPrimary
                    event?.item?.kind == CalendarKind.SPECIAL_EVENT -> specialEventColor
                    event?.item?.kind == CalendarKind.SPECIAL_DATE -> specialDateColor
                    adjacent -> number
                    else -> colors.onSurfaceVariant
                }
                val cell = RemoteViews(ctx.packageName, R.layout.calendar_tablet_day).apply {
                    setInt(R.id.calendar_day, "setBackgroundResource",
                        if (grid) R.drawable.calendar_day_grid else R.drawable.calendar_day_clip)
                    setInt(R.id.calendar_day_fill, "setBackgroundColor",
                        if (selected) colors.primary.toArgb() else Color.Transparent.toArgb())
                    setTextViewText(R.id.calendar_day_number, day.dayOfMonth.toString())
                    setTextColor(R.id.calendar_day_number, number.toArgb())
                    setTextViewText(R.id.calendar_day_caption, caption)
                    setTextColor(R.id.calendar_day_caption, subtitle.toArgb())
                    val inset = if (dayLabels.badge.isEmpty()) 0 else badgeSpace
                    setViewPadding(R.id.calendar_day_number, 0, 0, inset, 0)
                    // 空心描边直接透出日期格底色，避免磨砂透明度叠加。
                    if (dayLabels.badge.isNotEmpty()) {
                        val lightInk = if (selected) colors.onPrimary.red > 0.5f else isDarkFill(background)
                        setInt(R.id.calendar_day_badge, "setBackgroundResource",
                            if (lightInk) R.drawable.calendar_day_badge_light else R.drawable.calendar_day_badge)
                        setTextColor(R.id.calendar_day_badge, ctx.getColor(
                            if (lightInk) R.color.calendar_badge_ink_light else R.color.calendar_badge_ink))
                    }
                    setTextViewText(R.id.calendar_day_badge, dayLabels.badge)
                    setViewVisibility(R.id.calendar_day_badge, if (dayLabels.badge.isEmpty()) View.GONE else View.VISIBLE)
                    setContentDescription(R.id.calendar_day, listOfNotNull(
                        "${day.format(dayFormat)} 周${weekday(day)}", dayLabels.detail().ifEmpty { null },
                        event?.item?.title ?: "有事项".takeIf { daily.isNotEmpty() || day in todos }
                    ).joinToString("，"))
                    setOnClickPendingIntent(R.id.calendar_day, tap(day))
                }
                row.addView(R.id.calendar_tablet_row, cell)
            }
            addView(R.id.calendar_widget_rows, row)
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

    private fun RemoteViews.bindAgenda() {
        val lines = agendaLines(today, today.plusDays(13))
        bindHeader("近日行程")
        agendaRows.forEachIndexed { index, id ->
            val line = lines.getOrNull(index)
            val text = line?.format() ?: if (index == 0) "近期没有事项" else ""
            setTextColor(id, (if (line == null) colors.onSurfaceVariant else colors.onSurface).toArgb())
            setTextViewText(id, text)
            setOnClickPendingIntent(id, tap(line?.date ?: today))
        }
    }

    private fun agendaLines(from: LocalDate, to: LocalDate): List<AgendaLine> {
        val events = occurrences(from, to)
            .map {
                AgendaLine(
                    it.date, it.item.minute ?: -1, "${it.item.kind.label} · ${it.item.title}",
                    priority = it.item.kind.priority
                )
            }
        val upcomingTodos = todos.filterKeys { it in from..to }.flatMap { (day, list) ->
            list.map { AgendaLine(day, 1440, "待办 · ${it.title}") }
        }
        return (events + upcomingTodos).sortedWith(compareBy<AgendaLine> { it.date }.thenByDescending { it.priority }.thenBy { it.minute })
    }

    private fun AgendaLine.format(): String {
        val labels = labels(date)
        val dateText = listOfNotNull(date.format(dayFormat) + labels.badge, labels.cellCaption).joinToString(" ")
        val clock = minute.takeIf { it in 0..1439 }?.let(::formatCalendarMinute)
        return listOfNotNull(dateText, clock, title).joinToString(" ")
    }

    private data class AgendaLine(val date: LocalDate, val minute: Int, val title: String, val priority: Int = 0)

    private companion object {
        val monthFormat = DateTimeFormatter.ofPattern("yyyy/MM", java.util.Locale.ROOT)
        val dayFormat: DateTimeFormatter = DateTimeFormatter.ofPattern("M/d")
        const val WEEKDAYS = "一二三四五六日"
        val cells = intArrayOf(R.id.cal_w0, R.id.cal_w1, R.id.cal_w2, R.id.cal_w3, R.id.cal_w4, R.id.cal_w5, R.id.cal_w6)
        val agendaRows = intArrayOf(R.id.calendar_widget_item1, R.id.calendar_widget_item2, R.id.calendar_widget_item3)

        fun weekday(day: LocalDate) = WEEKDAYS[day.dayOfWeek.value - 1]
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

    override fun onReceive(context: Context, intent: Intent) {
        if (type.monthly) {
            val id = CalendarMonthPages.change(context, type, intent)
            if (id != null) {
                update(context, intArrayOf(id))
                return
            }
        }
        super.onReceive(context, intent)
    }

    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) = update(context, ids)
    override fun onDisabled(context: Context) = update(context, intArrayOf())

    override fun onDeleted(context: Context, appWidgetIds: IntArray) {
        if (type.monthly) CalendarMonthPages.clear(context, appWidgetIds)
        if (type.countdown) CountdownPrefs(context).delete(appWidgetIds)
    }

    override fun onRestored(context: Context, oldWidgetIds: IntArray, newWidgetIds: IntArray) {
        if (type.monthly) CalendarMonthPages.clear(context, oldWidgetIds)
        if (type.countdown) CountdownPrefs(context).restore(oldWidgetIds, newWidgetIds)
    }
}

class CalendarSimpleMonthWidget : CalendarWidgetProvider(CalendarWidgetType.MONTH_SIMPLE)
class CalendarGridMonthWidget : CalendarWidgetProvider(CalendarWidgetType.MONTH_GRID)
class CalendarAgendaWidget : CalendarWidgetProvider(CalendarWidgetType.AGENDA)
class CalendarCountdownProvider : CalendarWidgetProvider(CalendarWidgetType.COUNTDOWN)
