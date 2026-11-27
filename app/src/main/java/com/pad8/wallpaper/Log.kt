package com.pad8.wallpaper

import android.content.Context
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * 极简运行日志：写到 filesDir/app_log.txt，超过 96KB 自动裁剪到最近 400 行。
 * 闹钟、兜底任务、小组件、手动切换的关键节点都记，出问题能直接看出是哪一环断了。
 *
 * 所有读写和时间格式化都在同一把锁里：SimpleDateFormat 不是线程安全的，
 * 闹钟线程、兜底任务和界面会同时写日志。
 */
object AppLog {

    private const val FILE_NAME = "app_log.txt"
    private const val MAX_BYTES = 96 * 1024L
    private const val KEEP_LINES = 400

    private val fmt = SimpleDateFormat("MM-dd HH:mm:ss.SSS", Locale.CHINA)

    fun d(ctx: Context, tag: String, msg: String) {
        write(ctx, tag, msg, null)
    }

    fun d(ctx: Context, tag: String, msg: String, t: Throwable) {
        write(ctx, tag, "$msg: ${t.javaClass.simpleName}: ${t.message}", t.stackTraceToString().take(1500))
    }

    @Synchronized
    private fun write(ctx: Context, tag: String, msg: String, extra: String?) {
        try {
            val f = File(ctx.applicationContext.filesDir, FILE_NAME)
            if (f.exists() && f.length() > MAX_BYTES) {
                val kept = f.readLines().takeLast(KEEP_LINES)
                f.writeText(kept.joinToString("\n") + "\n")
            }
            val sb = StringBuilder()
            sb.append(fmt.format(Date())).append(" [").append(tag).append("] ").append(msg).append('\n')
            if (extra != null) sb.append(extra).append('\n')
            f.appendText(sb.toString())
        } catch (t: Throwable) {
            // 日志本身失败就算了，不能影响主流程
        }
    }

    @Synchronized
    fun read(ctx: Context): String {
        return try {
            val f = File(ctx.applicationContext.filesDir, FILE_NAME)
            if (!f.exists()) "" else f.readText()
        } catch (t: Throwable) {
            "读取日志失败：${t.message}"
        }
    }

    @Synchronized
    fun clear(ctx: Context) {
        try {
            File(ctx.applicationContext.filesDir, FILE_NAME).writeText("")
        } catch (t: Throwable) {
            // 忽略
        }
    }

    @Synchronized
    fun time(ms: Long): String = if (ms <= 0L) "未设置" else fmt.format(Date(ms))
}
