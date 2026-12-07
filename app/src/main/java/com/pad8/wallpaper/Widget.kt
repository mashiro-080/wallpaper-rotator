package com.pad8.wallpaper

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.RectF
import android.widget.RemoteViews
import java.io.File
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

/**
 * 小组件的公共逻辑。
 * 带按钮、纯净横版和纯净竖版共用当前壁纸预览与点击切换。
 */
object WidgetCore {

    const val ACTION_SWITCH = "com.pad8.wallpaper.WIDGET_SWITCH"

    enum class Style { BUTTON, PLAIN, PORTRAIT }

    /** 刷新所有壁纸小组件实例 */
    fun refreshAll(ctx: Context) {
        try {
            val mgr = AppWidgetManager.getInstance(ctx)
            refreshProvider(ctx, mgr, SwitchWidgetProvider::class.java, Style.BUTTON)
            refreshProvider(ctx, mgr, PlainWidgetProvider::class.java, Style.PLAIN)
            refreshProvider(ctx, mgr, PortraitWidgetProvider::class.java, Style.PORTRAIT)
        } catch (t: Throwable) {
            AppLog.d(ctx, "widget", "刷新小组件失败", t)
        }
    }

    private val refreshPending = AtomicBoolean(false)
    private val refreshExecutor = Executors.newSingleThreadScheduledExecutor { r ->
        Thread(r, "widget-refresh").apply { isDaemon = true }
    }

    fun scheduleRefresh(ctx: Context) {
        val app = ctx.applicationContext
        if (!refreshPending.compareAndSet(false, true)) return
        try {
            refreshExecutor.schedule({
                refreshPending.set(false)
                refreshAll(app)
            }, 300, TimeUnit.MILLISECONDS)
        } catch (e: RuntimeException) {
            refreshPending.set(false)
            AppLog.d(app, "widget", "排刷新任务失败", e)
        }
    }

    fun refreshProvider(
        ctx: Context,
        mgr: AppWidgetManager,
        cls: Class<out AppWidgetProvider>,
        style: Style,
        requestedIds: IntArray? = null
    ) {
        val ids = mgr.getAppWidgetIds(ComponentName(ctx, cls))
        val requested = requestedIds?.toSet()
        ids.forEach { if (requested == null || it in requested) updateOne(ctx, mgr, it, style) }
    }

    @Synchronized
    private fun updateOne(ctx: Context, mgr: AppWidgetManager, id: Int, style: Style) {
        val prefs = Prefs(ctx)
        try {
            val size = widgetSizePx(ctx, mgr, id, style)
            var width = size.first
            var height = size.second
            val layout = if (style == Style.BUTTON) R.layout.widget_switch else R.layout.widget_plain

            // 万一 Binder 因为图片太大失败，就缩一半重试一次
            repeat(2) { attempt ->
                val views = RemoteViews(ctx.packageName, layout)
                val bmp = loadBackdrop(ctx, prefs.currentFile, width, height)
                if (bmp != null) {
                    views.setImageViewBitmap(R.id.widget_bg, bmp)
                } else {
                    views.setImageViewResource(R.id.widget_bg, R.mipmap.ic_launcher)
                }
                if (style == Style.BUTTON) {
                    views.setTextViewText(R.id.widget_button, "换一张")
                }
                if (style == Style.PORTRAIT) {
                    views.setContentDescription(R.id.widget_root, ctx.getString(R.string.widget_action_switch))
                }
                val pi = actionIntent(ctx, if (style == Style.BUTTON) 2001 else 2002)
                views.setOnClickPendingIntent(R.id.widget_root, pi)
                if (style == Style.BUTTON) {
                    views.setOnClickPendingIntent(R.id.widget_button, pi)
                    views.setOnClickPendingIntent(R.id.widget_bg, pi)
                }
                try {
                    mgr.updateAppWidget(id, views)
                    bmp?.recycle()
                    return
                } catch (t: Throwable) {
                    bmp?.recycle()
                    AppLog.d(ctx, "widget", "第 ${attempt + 1} 次更新失败（${width}x${height}）", t)
                    width = (width / 2).coerceAtLeast(if (style == Style.PORTRAIT) 1 else 240)
                    height = (height / 2).coerceAtLeast(if (style == Style.PORTRAIT) 1 else 100)
                }
            }
        } catch (t: Throwable) {
            AppLog.d(ctx, "widget", "更新小组件失败", t)
        }
    }

    private fun actionIntent(ctx: Context, requestCode: Int): PendingIntent {
        return PendingIntent.getBroadcast(
            ctx,
            requestCode,
            Intent(ctx, WidgetActionReceiver::class.java).setAction(ACTION_SWITCH),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    /** 按小组件实际尺寸取像素，并按总像素 <= 220,000（< 880KB）封顶，一次成功绝不撞 Binder 1MB 红线 */
    private fun widgetSizePx(ctx: Context, mgr: AppWidgetManager, id: Int, style: Style): Pair<Int, Int> {
        val density = ctx.resources.displayMetrics.density
        val opts = try {
            mgr.getAppWidgetOptions(id)
        } catch (t: Throwable) {
            null
        }
        if (style == Style.PORTRAIT) {
            val dpW = opts?.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH)
                ?.takeIf { it > 0 } ?: 64
            val dpH = opts?.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT)
                ?.takeIf { it > 0 } ?: 128
            val w = dpW * density
            val h = dpH * density
            // 等比缩小，避免高像素密度下分别截断宽高而改变裁剪比例。
            val scale = minOf(1f, 600f / h, kotlin.math.sqrt(220_000f / (w * h)))
            return (w * scale).toInt().coerceAtLeast(1) to (h * scale).toInt().coerceAtLeast(1)
        }
        val dpW = opts?.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, 300) ?: 300
        val dpH = opts?.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT, 100) ?: 100
        var w = (dpW * density).toInt().coerceIn(240, 960)
        var h = (dpH * density).toInt().coerceIn(100, 600)
        val maxPixels = 220_000.0
        val area = w.toDouble() * h.toDouble()
        if (area > maxPixels) {
            val scale = kotlin.math.sqrt(maxPixels / area)
            w = (w * scale).toInt().coerceAtLeast(180)
            h = (h * scale).toInt().coerceAtLeast(90)
        }
        return w to h
    }

    private fun loadBackdrop(ctx: Context, fileName: String?, w: Int, h: Int): Bitmap? {
        if (fileName.isNullOrEmpty()) return null
        val orig = File(File(ctx.filesDir, "wallpapers"), fileName)
        if (!orig.exists()) return null
        // 优先复用已按屏幕裁好的缓存图，解码速度提升 3~5 倍、大幅降低内存与耗电
        val cached = WallpaperSetter.cropCacheFile(ctx, orig)
        val f = if (cached.exists() && cached.length() > 0L) cached else orig
        return try {
            val sized = WallpaperSetter.decodeAndCrop(f, w, h)
                ?: if (f != orig) WallpaperSetter.decodeAndCrop(orig, w, h) else null
            sized ?: return null
            roundCorners(ctx, sized)
        } catch (t: Throwable) {
            AppLog.d(ctx, "widget", "加载壁纸缩略图失败", t)
            null
        }
    }

    /** 把壁纸图切成圆角，保证不同桌面启动器下都有一致的圆角效果 */
    private fun roundCorners(ctx: Context, src: Bitmap): Bitmap {
        val w = src.width
        val h = src.height
        if (w <= 0 || h <= 0) return src
        return try {
            val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(out)
            val paint = Paint(Paint.ANTI_ALIAS_FLAG)
            val sysRadius = runCatching { ctx.resources.getDimension(R.dimen.widget_corner_radius) }
                .getOrElse { 24f * ctx.resources.displayMetrics.density }
            val radius = minOf(sysRadius, minOf(w, h) * 0.25f)
            val path = Path().apply {
                addRoundRect(RectF(0f, 0f, w.toFloat(), h.toFloat()), radius, radius, Path.Direction.CW)
            }
            paint.color = android.graphics.Color.WHITE
            canvas.drawPath(path, paint)
            paint.xfermode = PorterDuffXfermode(PorterDuff.Mode.SRC_IN)
            canvas.drawBitmap(src, 0f, 0f, paint)
            paint.xfermode = null
            if (out !== src) src.recycle()
            out
        } catch (t: Throwable) {
            AppLog.d(ctx, "widget", "圆角处理失败，用原图", t)
            src
        }
    }
}

/**
 * 在后台线程刷新某一种小组件。
 * 用 goAsync() 告诉系统广播还没处理完，避免解码图片期间进程被当成空闲回收。
 */
abstract class WallpaperWidgetProvider(private val style: WidgetCore.Style) : AppWidgetProvider() {
    override fun onUpdate(context: Context, appWidgetManager: AppWidgetManager, appWidgetIds: IntArray) {
        refresh(context, appWidgetManager, appWidgetIds)
    }

    override fun onAppWidgetOptionsChanged(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetId: Int,
        newOptions: android.os.Bundle
    ) {
        refresh(context, appWidgetManager, intArrayOf(appWidgetId))
    }

    private fun refresh(context: Context, manager: AppWidgetManager, ids: IntArray) {
        val app = context.applicationContext
        val pending = goAsync()
        AppExecutors.bg.execute {
            try {
                WidgetCore.refreshProvider(app, manager, javaClass, style, ids)
            } catch (t: Throwable) {
                AppLog.d(app, "widget", "刷新小组件失败", t)
            } finally {
                pending.finish()
            }
        }
    }
}

class SwitchWidgetProvider : WallpaperWidgetProvider(WidgetCore.Style.BUTTON)
class PlainWidgetProvider : WallpaperWidgetProvider(WidgetCore.Style.PLAIN)
class PortraitWidgetProvider : WallpaperWidgetProvider(WidgetCore.Style.PORTRAIT)

/** 点小组件后执行切换（Switcher.run 内已调度小组件刷新，不再重复解码刷新） */
class WidgetActionReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != WidgetCore.ACTION_SWITCH) return
        val app = context.applicationContext
        AppLog.d(app, "widget", "小组件被点击")
        val pending = goAsync()
        AppExecutors.bg.execute {
            try {
                Switcher.run(app, "小组件", force = true)
            } catch (t: Throwable) {
                AppLog.d(app, "widget", "小组件切换异常", t)
            } finally {
                pending.finish()
            }
        }
    }
}
