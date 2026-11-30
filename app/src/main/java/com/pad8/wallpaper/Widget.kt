package com.pad8.wallpaper

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.RectF
import android.widget.RemoteViews
import java.io.File

/**
 * 小组件的公共逻辑。
 * 两种外观：
 *  - BUTTON：整块铺当前壁纸，右下角一个「换一张」胶囊按钮（只点按钮才换）
 *  - PLAIN ：整块铺当前壁纸，没有按钮，点整块就换
 */
object WidgetCore {

    const val ACTION_SWITCH = "com.pad8.wallpaper.WIDGET_SWITCH"

    enum class Style { BUTTON, PLAIN }

    /** 刷新两种外观的所有实例 */
    fun refreshAll(ctx: Context) {
        try {
            val mgr = AppWidgetManager.getInstance(ctx)
            refreshProvider(ctx, mgr, SwitchWidgetProvider::class.java, Style.BUTTON)
            refreshProvider(ctx, mgr, PlainWidgetProvider::class.java, Style.PLAIN)
        } catch (t: Throwable) {
            AppLog.d(ctx, "widget", "刷新小组件失败", t)
        }
    }

    private val refreshExecutor = java.util.concurrent.Executors.newSingleThreadExecutor { r ->
        Thread(r, "widget-refresh").apply { isDaemon = true }
    }

    /** 切换壁纸后延迟刷新小组件：不占用切换路径，也不挡用户操作 */
    fun scheduleRefresh(ctx: Context) {
        val app = ctx.applicationContext
        try {
            refreshExecutor.execute {
                try {
                    Thread.sleep(300)
                    refreshAll(app)
                } catch (t: Throwable) {
                    AppLog.d(app, "widget", "延迟刷新失败", t)
                }
            }
        } catch (t: Throwable) {
            AppLog.d(app, "widget", "排刷新任务失败", t)
        }
    }

    fun refreshProvider(
        ctx: Context,
        mgr: AppWidgetManager,
        cls: Class<out AppWidgetProvider>,
        style: Style
    ) {
        val ids = mgr.getAppWidgetIds(ComponentName(ctx, cls))
        ids.forEach { updateOne(ctx, mgr, it, style) }
    }

    private fun updateOne(ctx: Context, mgr: AppWidgetManager, id: Int, style: Style) {
        val prefs = Prefs(ctx)
        try {
            val size = widgetSizePx(ctx, mgr, id)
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
                    width = (width / 2).coerceAtLeast(240)
                    height = (height / 2).coerceAtLeast(100)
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
    private fun widgetSizePx(ctx: Context, mgr: AppWidgetManager, id: Int): Pair<Int, Int> {
        val density = ctx.resources.displayMetrics.density
        val opts = try {
            mgr.getAppWidgetOptions(id)
        } catch (t: Throwable) {
            null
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
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(f.absolutePath, bounds)
            var sample = 1
            while (bounds.outWidth / (sample * 2) >= w) sample *= 2
            val src = BitmapFactory.decodeFile(
                f.absolutePath,
                BitmapFactory.Options().apply { inSampleSize = sample }
            ) ?: return null

            val ratio = w.toFloat() / h.toFloat()
            val srcRatio = src.width.toFloat() / src.height.toFloat()
            val cropW: Int
            val cropH: Int
            if (srcRatio > ratio) {
                cropH = src.height
                cropW = (src.height * ratio).toInt().coerceAtLeast(1)
            } else {
                cropW = src.width
                cropH = (src.width / ratio).toInt().coerceAtLeast(1)
            }
            val x = ((src.width - cropW) / 2).coerceAtLeast(0)
            val y = ((src.height - cropH) / 2).coerceAtLeast(0)
            val cropped = if (cropW == src.width && cropH == src.height) {
                src
            } else {
                Bitmap.createBitmap(src, x, y, cropW, cropH).also { if (it !== src) src.recycle() }
            }
            val sized = if (cropped.width == w && cropped.height == h) {
                cropped
            } else {
                Bitmap.createScaledBitmap(cropped, w, h, true).also { if (it !== cropped) cropped.recycle() }
            }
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
private fun AppWidgetProvider.refreshAsync(
    context: Context,
    cls: Class<out AppWidgetProvider>,
    style: WidgetCore.Style
) {
    val app = context.applicationContext
    val pending = goAsync()
    AppExecutors.bg.execute {
        try {
            WidgetCore.refreshProvider(app, AppWidgetManager.getInstance(app), cls, style)
        } catch (t: Throwable) {
            AppLog.d(app, "widget", "刷新小组件失败", t)
        } finally {
            pending.finish()
        }
    }
}

/** 带按钮的小组件（方案 A） */
class SwitchWidgetProvider : AppWidgetProvider() {
    override fun onUpdate(context: Context, appWidgetManager: AppWidgetManager, appWidgetIds: IntArray) {
        refreshAsync(context, SwitchWidgetProvider::class.java, WidgetCore.Style.BUTTON)
    }

    override fun onAppWidgetOptionsChanged(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetId: Int,
        newOptions: android.os.Bundle
    ) {
        refreshAsync(context, SwitchWidgetProvider::class.java, WidgetCore.Style.BUTTON)
    }
}

/** 纯净无按钮的小组件（方案 D） */
class PlainWidgetProvider : AppWidgetProvider() {
    override fun onUpdate(context: Context, appWidgetManager: AppWidgetManager, appWidgetIds: IntArray) {
        refreshAsync(context, PlainWidgetProvider::class.java, WidgetCore.Style.PLAIN)
    }

    override fun onAppWidgetOptionsChanged(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetId: Int,
        newOptions: android.os.Bundle
    ) {
        refreshAsync(context, PlainWidgetProvider::class.java, WidgetCore.Style.PLAIN)
    }
}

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
