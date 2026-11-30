package com.pad8.wallpaper

import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build

/** 待办事项定时提醒：复用 AlarmManager 精确闹钟 + 系统通知 */
object TodoReminder {

    const val ACTION_REMIND = "com.pad8.wallpaper.ACTION_TODO_REMIND"
    private const val CHANNEL_ID = "bizhi_todo_reminder"
    private const val EXTRA_ID = "todo_id"
    private const val EXTRA_TITLE = "todo_title"

    private fun requestCodeFor(id: String): Int = 30000 + (id.hashCode() and 0x7FFF)

    private fun pendingIntent(ctx: Context, id: String, title: String): PendingIntent {
        val intent = Intent(ctx, TodoReminderReceiver::class.java)
            .setAction(ACTION_REMIND)
            .putExtra(EXTRA_ID, id)
            .putExtra(EXTRA_TITLE, title)
        return PendingIntent.getBroadcast(
            ctx,
            requestCodeFor(id),
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    fun schedule(ctx: Context, item: TodoItem) {
        if (item.done || item.dueAt <= System.currentTimeMillis()) {
            cancel(ctx, item.id)
            return
        }
        val am = ctx.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return
        val pi = pendingIntent(ctx, item.id, item.title)
        val exact = Build.VERSION.SDK_INT < Build.VERSION_CODES.S || am.canScheduleExactAlarms()
        try {
            if (exact) {
                am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, item.dueAt, pi)
            } else {
                am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, item.dueAt, pi)
            }
            AppLog.d(ctx, "todo", "排待办提醒 ${AppLog.time(item.dueAt)}: ${item.title}")
        } catch (t: Throwable) {
            try {
                am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, item.dueAt, pi)
            } catch (t2: Throwable) {
                AppLog.d(ctx, "todo", "排待办提醒失败", t2)
            }
        }
    }

    fun cancel(ctx: Context, id: String) {
        try {
            val am = ctx.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return
            am.cancel(pendingIntent(ctx, id, ""))
        } catch (t: Throwable) {
            // 忽略
        }
    }

    /** 开机或应用更新后，把未完成且未过期的提醒重新排上 */
    fun rescheduleAll(ctx: Context) {
        val now = System.currentTimeMillis()
        MemoRepo.get(ctx).loadTodos()
            .filter { !it.done && it.dueAt > now }
            .forEach { schedule(ctx, it) }
    }

    fun notifyNow(ctx: Context, id: String, title: String) {
        try {
            val nm = ctx.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                val ch = NotificationChannel(
                    CHANNEL_ID,
                    "待办提醒",
                    NotificationManager.IMPORTANCE_HIGH
                ).apply {
                    description = "待办事项到期提醒"
                }
                nm.createNotificationChannel(ch)
            }
            val openIntent = Intent(ctx, MainActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
            val contentPi = PendingIntent.getActivity(
                ctx,
                requestCodeFor(id),
                openIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            val builder = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                Notification.Builder(ctx, CHANNEL_ID)
            } else {
                @Suppress("DEPRECATION")
                Notification.Builder(ctx)
            }
            val n = builder
                .setSmallIcon(R.mipmap.ic_launcher)
                .setContentTitle("待办提醒")
                .setContentText(title)
                .setAutoCancel(true)
                .setContentIntent(contentPi)
                .build()
            nm.notify(requestCodeFor(id), n)
        } catch (t: Throwable) {
            AppLog.d(ctx, "todo", "发送待办通知失败", t)
        }
    }
}

class TodoReminderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val ctx = context.applicationContext
        val id = intent.getStringExtra("todo_id") ?: return
        val fallbackTitle = intent.getStringExtra("todo_title") ?: "有待办事项到期"
        val pending = goAsync()
        AppExecutors.bg.execute {
            try {
                val item = MemoRepo.get(ctx).loadTodos().firstOrNull { it.id == id }
                // 已完成或已删除的待办不再弹出过时通知
                if (item != null && !item.done) {
                    TodoReminder.notifyNow(ctx, item.id, item.title.ifBlank { fallbackTitle })
                }
            } catch (t: Throwable) {
                AppLog.d(ctx, "todo", "处理提醒广播异常", t)
            } finally {
                pending.finish()
            }
        }
    }
}
