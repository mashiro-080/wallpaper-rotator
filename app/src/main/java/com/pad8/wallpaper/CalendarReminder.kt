package com.pad8.wallpaper

import android.Manifest
import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import java.time.LocalDate
import java.time.ZoneId

internal fun CalendarItem.reminderExpired(zone: ZoneId = ZoneId.systemDefault()): Boolean =
    !annual && reminderAt(date, zone)?.let { it <= System.currentTimeMillis() } == true

internal fun Context.needsCalendarNotificationPermission(item: CalendarItem): Boolean =
    item.reminder != null && Build.VERSION.SDK_INT >= 33 &&
        checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED

internal data class CalendarOpenRequest(val day: LocalDate, val add: Boolean)

internal object CalendarLinks {
    fun pending(ctx: Context, day: LocalDate, add: Boolean = false): PendingIntent {
        val uri = Uri.parse("violet-toolbox://calendar/${day.toEpochDay()}/${if (add) "add" else "view"}")
        val intent = Intent(ctx, MainActivity::class.java).setAction(Intent.ACTION_VIEW).setData(uri)
            .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        return PendingIntent.getActivity(ctx, 0, intent, PendingIntent.FLAG_IMMUTABLE)
    }

    fun widgetTap(ctx: Context, day: LocalDate, action: CalendarWidgetTapAction, addInApp: Boolean = false): PendingIntent {
        if (action == CalendarWidgetTapAction.OPEN) return pending(ctx, day, add = addInApp)
        val intent = Intent(ctx, QuickAddCalendarActivity::class.java)
            .setAction(Intent.ACTION_VIEW)
            .setData(Uri.parse("violet-toolbox://calendar/${day.toEpochDay()}/quick-add"))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        return PendingIntent.getActivity(ctx, 0, intent, PendingIntent.FLAG_IMMUTABLE)
    }

    fun parse(intent: Intent?): CalendarOpenRequest? {
        val (day, action) = readLink(intent) ?: return null
        if (action != "view" && action != "add") return null
        return CalendarOpenRequest(day, action == "add")
    }

    fun parseQuickAdd(intent: Intent?): LocalDate? =
        readLink(intent)?.takeIf { it.second == "quick-add" }?.first

    private fun readLink(intent: Intent?): Pair<LocalDate, String>? {
        if (intent?.action != Intent.ACTION_VIEW) return null
        val uri = intent.data ?: return null
        if (uri.scheme != "violet-toolbox" || uri.host != "calendar") return null
        val parts = uri.pathSegments
        if (parts.size != 2) return null
        val epoch = parts[0].toLongOrNull() ?: return null
        val day = runCatching { LocalDate.ofEpochDay(epoch) }.getOrNull() ?: return null
        if (day.year !in CalendarDates.supportedYears) return null
        return day to parts[1]
    }
}

internal object CalendarReminders {
    const val ACTION = "com.pad8.wallpaper.CALENDAR_REMINDER"
    const val WIDGET_TICK = "com.pad8.wallpaper.CALENDAR_WIDGET_TICK"
    private const val CHANNEL = "violet_calendar_reminders"
    private const val NOTIFICATION_ID = 31101

    private fun alarmIntent(ctx: Context, id: String) = Intent(ctx, CalendarReceiver::class.java)
        .setAction(ACTION).setData(Uri.fromParts("violet-calendar-alarm", id, null))

    fun schedule(ctx: Context, item: CalendarItem, after: Long = System.currentTimeMillis()) {
        try {
            val zone = ZoneId.systemDefault()
            val next = CalendarOccurrences.next(item, after, zone) ?: return
            val due = item.reminderAt(next.date, zone) ?: return
            val intent = alarmIntent(ctx, item.id).putExtra("due", due).putExtra("date", next.date.toEpochDay())
            val pending = PendingIntent.getBroadcast(
                ctx, 0, intent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            val alarm = ctx.getSystemService(AlarmManager::class.java) ?: return
            setIdleAlarmWithFallback(alarm, AlarmManager.RTC_WAKEUP, due, pending)
        } catch (e: Exception) {
            AppLog.d(ctx, "calendar", "日历通知排程失败", e)
        }
    }

    fun cancel(ctx: Context, id: String, dismiss: Boolean = true) {
        runCatching {
            val pi = PendingIntent.getBroadcast(ctx, 0, alarmIntent(ctx, id),
                PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE)
            if (pi != null) {
                ctx.getSystemService(AlarmManager::class.java)?.cancel(pi)
                pi.cancel()
            }
        }.onFailure { AppLog.d(ctx, "calendar", "取消日历通知排程失败", it) }
        if (dismiss) runCatching { ctx.getSystemService(NotificationManager::class.java)?.cancel(id, NOTIFICATION_ID) }
    }

    fun reschedule(ctx: Context) {
        val repo = CalendarRepo.get(ctx)
        synchronized(repo) {
            repo.load().orEmpty().forEach {
                cancel(ctx, it.id, dismiss = false)
                schedule(ctx, it)
            }
        }
        CalendarWidgets.refreshSoon(ctx)
    }

    fun deliver(ctx: Context, intent: Intent) {
        val id = intent.data?.schemeSpecificPart ?: return
        val due = intent.getLongExtra("due", Long.MIN_VALUE)
        val day = intent.getLongExtra("date", Long.MIN_VALUE)
        if (day == Long.MIN_VALUE) return
        val date = LocalDate.ofEpochDay(day)
        val now = System.currentTimeMillis()
        val zone = ZoneId.systemDefault()
        val repo = CalendarRepo.get(ctx)
        synchronized(repo) {
            val item = repo.load()?.firstOrNull { it.id == id } ?: return
            if (item.reminderAt(date, zone) != due ||
                CalendarOccurrences.between(listOf(item), date, date).isEmpty()) return
            if (due > now) {
                schedule(ctx, item, now)
                return
            }
            // 即便通知权限关闭，也要安排下一年的事项。
            schedule(ctx, item, now)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                ctx.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return
            val manager = ctx.getSystemService(NotificationManager::class.java) ?: return
            manager.createNotificationChannel(NotificationChannel(CHANNEL, "日历提醒", NotificationManager.IMPORTANCE_HIGH))
            val time = item.minute?.let { String.format(java.util.Locale.ROOT, " %02d:%02d", it / 60, it % 60) }.orEmpty()
            val notification = Notification.Builder(ctx, CHANNEL)
                .setSmallIcon(R.drawable.ic_calendar_notification)
                .setContentTitle(item.title)
                .setContentText("${item.kind.label} · ${date.monthValue} 月 ${date.dayOfMonth} 日$time")
                .setVisibility(Notification.VISIBILITY_PRIVATE)
                .setContentIntent(CalendarLinks.pending(ctx, date))
                .setAutoCancel(true)
                .build()
            manager.notify(id, NOTIFICATION_ID, notification)
        }
    }
}

class CalendarReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val app = context.applicationContext
        val pending = goAsync()
        AppExecutors.bg.execute {
            try {
                when (intent.action) {
                    CalendarReminders.ACTION -> CalendarReminders.deliver(app, intent)
                    CalendarReminders.WIDGET_TICK -> {
                        TodoWidgetCore.scheduleFastRefresh(app)
                        CalendarWidgets.refresh(app)
                    }
                    else -> {
                        TodoWidgetCore.scheduleFastRefresh(app)
                        CalendarReminders.reschedule(app)
                    }
                }
            } catch (e: Exception) {
                AppLog.d(app, "calendar", "日历后台任务失败", e)
            } finally {
                pending.finish()
            }
        }
    }
}
