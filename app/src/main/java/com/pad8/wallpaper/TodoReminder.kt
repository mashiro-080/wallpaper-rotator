package com.pad8.wallpaper

import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build

/** 待办事项定时提醒：复用 AlarmManager 精确闹钟 + 系统通知 */
object TodoReminder {

    const val ACTION_REMIND = "com.pad8.wallpaper.ACTION_TODO_REMIND"
    private const val CHANNEL_ID = "bizhi_todo_reminder"
    internal const val EXTRA_ID = "todo_id"
    internal const val EXTRA_DUE_AT = "todo_due_at"
    private const val REQUEST_CODE = 30000

    private fun pendingIntent(ctx: Context, id: String, dueAt: Long? = null): PendingIntent? {
        val intent = Intent(ctx, TodoReminderReceiver::class.java)
            .setAction(ACTION_REMIND)
            .setData(Uri.fromParts("violet-todo", id, null))
            .putExtra(EXTRA_ID, id)
        if (dueAt != null) intent.putExtra(EXTRA_DUE_AT, dueAt)
        val flags = if (dueAt == null) PendingIntent.FLAG_NO_CREATE else PendingIntent.FLAG_UPDATE_CURRENT
        return PendingIntent.getBroadcast(
            ctx,
            REQUEST_CODE,
            intent,
            flags or PendingIntent.FLAG_IMMUTABLE
        )
    }

    fun schedule(ctx: Context, item: TodoItem) {
        if (item.done || item.dueAt <= System.currentTimeMillis()) {
            cancel(ctx, item.id)
            return
        }
        try {
            val am = ctx.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return
            val pi = pendingIntent(ctx, item.id, item.dueAt) ?: return
            val exact = Build.VERSION.SDK_INT < Build.VERSION_CODES.S || am.canScheduleExactAlarms()
            if (exact) {
                try {
                    am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, item.dueAt, pi)
                } catch (_: RuntimeException) {
                    // 权限可能在查询与排程之间被收回。
                    am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, item.dueAt, pi)
                }
            } else {
                am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, item.dueAt, pi)
            }
            dismissNotification(ctx, item.id)
            AppLog.d(ctx, "todo", "排待办提醒 ${AppLog.time(item.dueAt)}")
        } catch (e: Exception) {
            AppLog.d(ctx, "todo", "排待办提醒失败", e)
        }
    }

    private fun dismissNotification(ctx: Context, id: String) {
        ctx.getSystemService(NotificationManager::class.java)?.cancel(id, REQUEST_CODE)
    }

    fun cancel(ctx: Context, id: String) {
        try {
            val pi = pendingIntent(ctx, id)
            if (pi != null) {
                ctx.getSystemService(AlarmManager::class.java)?.cancel(pi)
                pi.cancel()
            }
        } catch (e: Exception) {
            AppLog.d(ctx, "todo", "撤销待办闹钟失败", e)
        }
        runCatching { dismissNotification(ctx, id) }
    }

    /** 开机或应用更新后，把未完成且未过期的提醒重新排上 */
    fun rescheduleAll(ctx: Context) {
        val repo = MemoRepo.get(ctx)
        synchronized(repo) {
            val now = System.currentTimeMillis()
            repo.loadTodos().forEach { if (!it.done && it.dueAt > now) schedule(ctx, it) }
        }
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
                REQUEST_CODE,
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
            nm.notify(id, REQUEST_CODE, n)
        } catch (t: Throwable) {
            AppLog.d(ctx, "todo", "发送待办通知失败", t)
        }
    }
}

class TodoReminderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != TodoReminder.ACTION_REMIND) return
        val ctx = context.applicationContext
        val id = intent.getStringExtra(TodoReminder.EXTRA_ID) ?: return
        val scheduledDueAt = intent.getLongExtra(TodoReminder.EXTRA_DUE_AT, 0L)
        val pending = goAsync()
        AppExecutors.bg.execute {
            try {
                val repo = MemoRepo.get(ctx)
                synchronized(repo) {
                    val item = repo.loadTodos().firstOrNull { it.id == id }
                    // 升级前已排定的闹钟没有时间戳，仍以当前待办的到期时间检查。
                    if (item != null && !item.done && item.dueAt in 1L..System.currentTimeMillis() &&
                        (scheduledDueAt == 0L || scheduledDueAt == item.dueAt)
                    ) {
                        TodoReminder.notifyNow(ctx, item.id, item.title.ifBlank { "有待办事项到期" })
                    }
                }
            } catch (t: Throwable) {
                AppLog.d(ctx, "todo", "处理提醒广播异常", t)
            } finally {
                pending.finish()
            }
        }
    }
}
