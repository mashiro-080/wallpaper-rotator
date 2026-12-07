package com.pad8.wallpaper

import android.content.Context
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executors

/**
 * 极简运行日志：单线程异步写入 filesDir/app_log.txt，超过 96KB 自动裁剪到最近 400 行。
 * 写日志绝不阻塞主线程/无障碍回调/广播接收器，显著减少磁盘同步 I/O 唤醒功耗。
 */
object AppLog {

    private const val FILE_NAME = "app_log.txt"
    private const val MAX_BYTES = 96 * 1024L
    private const val KEEP_LINES = 400

    private val lock = Any()
    private val fmt = ThreadLocal.withInitial { SimpleDateFormat("MM-dd HH:mm:ss.SSS", Locale.CHINA) }
    @Volatile private var generation = 0L
    private val writer = Executors.newSingleThreadExecutor { r ->
        Thread(r, "vt-log-io").apply {
            isDaemon = true
            priority = Thread.MIN_PRIORITY
        }
    }

    fun d(ctx: Context, tag: String, msg: String) {
        enqueue(ctx.applicationContext, tag, msg, null)
    }

    fun d(ctx: Context, tag: String, msg: String, t: Throwable) {
        enqueue(ctx.applicationContext, tag, "$msg: ${t.javaClass.simpleName}: ${t.message}", t.stackTraceToString().take(1500))
    }

    private fun enqueue(app: Context, tag: String, msg: String, extra: String?) {
        val entryGeneration = generation
        val ts = fmt.get()!!.format(Date())
        runCatching {
            writer.execute {
                synchronized(lock) {
                    if (entryGeneration != generation) return@synchronized
                    try {
                        val f = File(app.filesDir, FILE_NAME)
                        if (f.exists() && f.length() > MAX_BYTES) {
                            val kept = f.readLines().takeLast(KEEP_LINES)
                            f.writeText(kept.joinToString("\n") + "\n")
                        }
                        val sb = StringBuilder()
                        sb.append(ts).append(" [").append(tag).append("] ").append(msg).append('\n')
                        if (extra != null) sb.append(extra).append('\n')
                        f.appendText(sb.toString())
                    } catch (t: Throwable) {
                        // 日志本身失败不影响主流程
                    }
                }
            }
        }
    }

    fun read(ctx: Context): String = synchronized(lock) {
        try {
            val f = File(ctx.applicationContext.filesDir, FILE_NAME)
            if (!f.exists()) "" else f.readText()
        } catch (t: Throwable) {
            "读取日志失败：${t.message}"
        }
    }

    fun clear(ctx: Context) {
        val app = ctx.applicationContext
        synchronized(lock) {
            try {
                File(app.filesDir, FILE_NAME).writeText("")
                generation++
            } catch (t: Throwable) {
                // 忽略
            }
        }
    }

    fun time(ms: Long): String = if (ms <= 0L) "未设置" else fmt.get()!!.format(Date(ms))
}

