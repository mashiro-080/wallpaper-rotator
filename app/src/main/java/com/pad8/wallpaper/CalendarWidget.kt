package com.pad8.wallpaper

import android.app.AlarmManager
import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.os.Bundle
import android.widget.RemoteViews
import androidx.compose.ui.graphics.toArgb
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.concurrent.atomic.AtomicBoolean

internal object CalendarWidgets {
    private val queued = AtomicBoolean(false)
    private val dayFormat = DateTimeFormatter.ofPattern("M/d")
    private val cells = intArrayOf(R.id.cal_w0, R.id.cal_w1, R.id.cal_w2, R.id.cal_w3, R.id.cal_w4, R.id.cal_w5, R.id.cal_w6)

    fun refreshSoon(ctx: Context) {
        val app = ctx.applicationContext
        if (!queued.compareAndSet(false, true)) return
        AppExecutors.bg.execute {
            queued.set(false)
            runCatching { refresh(app) }.onFailure { AppLog.d(app, "calendar", "刷新日历组件失败", it) }
        }
    }

    @Synchronized
    fun refresh(ctx: Context) {
        val manager = AppWidgetManager.getInstance(ctx)
        val months = manager.getAppWidgetIds(ComponentName(ctx, CalendarMonthWidget::class.java))
        val agendas = manager.getAppWidgetIds(ComponentName(ctx, CalendarAgendaWidget::class.java))
        val countdowns = manager.getAppWidgetIds(ComponentName(ctx, CalendarCountdownProvider::class.java))
        if (months.isEmpty() && agendas.isEmpty() && countdowns.isEmpty()) {
            scheduleMidnight(ctx, false)
            return
        }
        val zone = ZoneId.systemDefault()
        val today = LocalDate.now(zone)
        val prefs = CalendarPrefs(ctx)
        val settings = Prefs(ctx)
        val appearance = settings.themeAppearance
        val dark = when (appearance) {
            "dark" -> true
            "light" -> false
            else -> ctx.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES
        }
        val colors = buildScheme(accentOf(settings.themeAccent), dark, appearance != "auto")
        val items = CalendarRepo.get(ctx).load().orEmpty()
        scheduleMidnight(ctx, true)
        if (countdowns.isNotEmpty()) {
            runCatching { CalendarCountdownWidget.update(ctx, manager, countdowns, items, today, colors, dark) }
                .onFailure { AppLog.d(ctx, "calendar", "刷新倒计时失败", it) }
        }
        if (months.isEmpty() && agendas.isEmpty()) return
        val todos = if (prefs.showTodos) CalendarOccurrences.todos(MemoRepo.get(ctx).loadTodos(), zone) else emptyMap()

        fun base(layout: Int, title: String, actionDay: LocalDate, add: Boolean) =
            RemoteViews(ctx.packageName, layout).apply {
                setInt(R.id.calendar_widget_body, "setBackgroundColor", colors.surfaceContainer.toArgb())
                setTextViewText(R.id.calendar_widget_title, title)
                setTextColor(R.id.calendar_widget_title, colors.onSurface.toArgb())
                setTextColor(R.id.calendar_widget_add, colors.primary.toArgb())
                setOnClickPendingIntent(R.id.calendar_widget_title, CalendarLinks.pending(ctx, today))
                setOnClickPendingIntent(R.id.calendar_widget_add, CalendarLinks.pending(ctx, actionDay, add))
            }

        if (months.isNotEmpty()) {
            val month = YearMonth.from(today)
            val days = CalendarDates.monthGrid(month)
            val hasEvent = CalendarOccurrences.between(items, days.first(), days.last()).mapTo(HashSet()) { it.date }
            val views = base(R.layout.calendar_widget_month, "${today.year} 年 ${today.monthValue} 月", today, true)
            views.removeAllViews(R.id.calendar_widget_rows)
            val week = RemoteViews(ctx.packageName, R.layout.calendar_widget_week)
            cells.forEachIndexed { index, cell ->
                week.setTextViewText(cell, "一二三四五六日"[index].toString())
                week.setTextColor(cell, colors.onSurfaceVariant.toArgb())
            }
            views.addView(R.id.calendar_widget_rows, week)
            days.chunked(7).forEach { dates ->
                val row = RemoteViews(ctx.packageName, R.layout.calendar_widget_week)
                dates.forEachIndexed { index, date ->
                    val cell = cells[index]
                    val lunar = if (prefs.showLunar || prefs.showHolidays) CalendarDates.lunar(date) else null
                    val holiday = lunar?.takeIf { prefs.showHolidays }?.let { CalendarHolidays.on(date, it) }
                    val badge = when {
                        holiday?.work == true -> "班"
                        holiday?.rest == true -> "休"
                        else -> ""
                    }
                    val sub = holiday?.name ?: lunar?.takeIf { prefs.showLunar }?.let {
                        if (it.day == 1) it.monthLabel() else it.dayLabel()
                    }.orEmpty()
                    val mark = if (date in hasEvent || date in todos) "•" else ""
                    row.setTextViewText(cell, "${date.dayOfMonth}$badge$mark" + if (sub.isNotBlank()) "\n$sub" else "")
                    val color = when {
                        date == today -> colors.onPrimaryContainer
                        date.month != month.month -> colors.onSurfaceVariant.copy(alpha = 0.65f)
                        holiday?.rest == true -> colors.error
                        holiday?.work == true -> colors.tertiary
                        else -> colors.onSurface
                    }
                    if (date == today) row.setInt(cell, "setBackgroundColor", colors.primaryContainer.toArgb())
                    row.setTextColor(cell, color.toArgb())
                    row.setContentDescription(cell, "${dayFormat.format(date)} ${holiday?.name.orEmpty()}$badge ${if (mark.isNotEmpty()) "有事项" else ""}")
                    row.setOnClickPendingIntent(cell, CalendarLinks.pending(ctx, date))
                }
                views.addView(R.id.calendar_widget_rows, row)
            }
            manager.updateAppWidget(months, views)
        }

        if (agendas.isNotEmpty()) {
            val views = base(R.layout.calendar_widget_agenda, "近日行程", today, true)
            val days = today.plusDays(13)
            val entries = (CalendarOccurrences.between(items, today, days).map { occurrence ->
                WidgetAgendaLine(occurrence.date, occurrence.item.minute ?: -1,
                    "${occurrence.item.kind.label} · ${occurrence.item.title}")
            } + todos.asSequence().filter { it.key in today..days }.flatMap { (day, entries) ->
                entries.asSequence().map { WidgetAgendaLine(day, 1440, "待办 · ${it.title}") }
            }).sortedWith(compareBy({ it.date }, { it.minute })).take(3)
            intArrayOf(R.id.calendar_widget_item1, R.id.calendar_widget_item2, R.id.calendar_widget_item3)
                .forEachIndexed { index, id ->
                    val line = entries.getOrNull(index)
                    val clock = line?.minute?.takeIf { it in 0..1439 }?.let { " ${formatCalendarMinute(it)}" }.orEmpty()
                    views.setTextColor(id, if (line == null) colors.onSurfaceVariant.toArgb() else colors.onSurface.toArgb())
                    views.setTextViewText(id, line?.let { "${dayFormat.format(it.date)}$clock   ${it.title}" } ?: if (index == 0) "近期没有事项" else "")
                    views.setOnClickPendingIntent(id, CalendarLinks.pending(ctx, line?.date ?: today))
                }
            manager.updateAppWidget(agendas, views)
        }

    }

    private data class WidgetAgendaLine(val date: LocalDate, val minute: Int, val title: String)

    private fun scheduleMidnight(ctx: Context, active: Boolean) {
        val alarm = ctx.getSystemService(AlarmManager::class.java) ?: return
        val intent = Intent(ctx, CalendarReceiver::class.java).setAction(CalendarReminders.WIDGET_TICK)
        val pi = PendingIntent.getBroadcast(ctx, 0, intent,
            PendingIntent.FLAG_IMMUTABLE or if (active) PendingIntent.FLAG_UPDATE_CURRENT else PendingIntent.FLAG_NO_CREATE) ?: return
        if (active) {
            val zone = ZoneId.systemDefault()
            val next = LocalDate.now(zone).plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()
            if (android.os.Build.VERSION.SDK_INT < android.os.Build.VERSION_CODES.S || alarm.canScheduleExactAlarms()) {
                try {
                    alarm.setExactAndAllowWhileIdle(AlarmManager.RTC, next, pi)
                    return
                } catch (_: SecurityException) {
                    // 权限可能在查询后变化，继续用普通闹钟跨天刷新。
                }
            }
            alarm.setAndAllowWhileIdle(AlarmManager.RTC, next, pi)
        } else {
            alarm.cancel(pi)
            pi.cancel()
        }
    }
}

abstract class CalendarWidgetProvider : AppWidgetProvider() {
    private fun update(context: Context) {
        val pending = goAsync()
        val app = context.applicationContext
        AppExecutors.bg.execute {
            try {
                CalendarWidgets.refresh(app)
            } catch (e: Exception) {
                AppLog.d(app, "calendar", "更新日历组件失败", e)
            } finally {
                pending.finish()
            }
        }
    }

    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) = update(context)
    override fun onAppWidgetOptionsChanged(context: Context, manager: AppWidgetManager, id: Int, options: Bundle) = update(context)
    override fun onDisabled(context: Context) = update(context)
}

class CalendarMonthWidget : CalendarWidgetProvider()
class CalendarAgendaWidget : CalendarWidgetProvider()
