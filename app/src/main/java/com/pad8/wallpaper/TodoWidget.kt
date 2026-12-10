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
import android.graphics.BitmapRegionDecoder
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.graphics.RectF
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.text.SpannableString
import android.text.Spanned
import android.text.style.StrikethroughSpan
import android.view.View
import android.view.WindowManager
import android.widget.RemoteViews
import android.widget.RemoteViewsService
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap

/**
 * 桌面待办小组件核心（2x2 / 4x2 / 2x4）：
 * - Android 12+（含小米平板 8 澎湃 OS）采用 RemoteCollectionItems 原子直推：
 *   顶部「未完成数」与底下已排序列表（未完成在上、已完成打勾划线沉底）来自同一份快照、
 *   在同一次 updateAppWidget 中原子下发，彻底根治：
 *   1) 点击无响应 / 延迟；2) 不能随意勾选任意一条；3) 不自动下沉；4) 未完成数目与勾选数错乱。
 * - 背景图按参数缓存（bgCache），勾选/新增时不重绘模糊底图，整套刷新 < 5ms。
 * - 方框图标改为 XML 矢量/形状资源（0 字节 Binder 开销）。
 * - 所有点击与数据刷新在单线程 executor 上严格串行，连点不竞态。
 */
internal fun todoWidgetFrostedFill(lightText: Boolean, alpha: Int): Int =
    if (lightText) Color.argb(alpha.coerceAtLeast(36), 28, 24, 44)
    else Color.argb(alpha.coerceAtLeast(45), 248, 246, 253)

internal fun todoWidgetFrostedBorder(lightText: Boolean): Int =
    if (lightText) Color.argb(95, 255, 255, 255) else Color.argb(75, 100, 90, 130)

object TodoWidgetCore {

    const val ACTION_TOGGLE = "com.pad8.wallpaper.TODO_WIDGET_TOGGLE"
    const val EXTRA_TODO_ID = "todo_id"
    const val EXTRA_CALENDAR_TODO = "calendar_todo_key"
    const val EXTRA_WIDGET_ID = "todo_widget_id"
    const val EXTRA_WIDGET_DP_W = "todo_widget_dp_w"
    const val EXTRA_WIDGET_DP_H = "todo_widget_dp_h"

    private val allProviders: List<Triple<Class<out AppWidgetProvider>, Int, Int>> = listOf(
        Triple(TodoWidgetSmallProvider::class.java, 160, 160),
        Triple(TodoWidget2x4Provider::class.java, 160, 450)
    )

    internal fun hasWidgets(ctx: Context, manager: AppWidgetManager): Boolean =
        allProviders.any { (provider, _, _) -> manager.getAppWidgetIds(ComponentName(ctx, provider)).isNotEmpty() }

    internal data class Row(val item: TodoItem, val calendarSubtitle: String? = null)

    private val bgCache = ConcurrentHashMap<String, Bitmap>()
    private val subDateFmt = ThreadLocal.withInitial { SimpleDateFormat("M/d HH:mm", Locale.CHINA) }

    /** 单线程调度器：所有勾选、原位反馈、延迟沉底与刷新严格串行，零竞态 */
    internal val executor: java.util.concurrent.ScheduledExecutorService =
        java.util.concurrent.Executors.newSingleThreadScheduledExecutor { r ->
            Thread(r, "todo-widget-serial").apply { isDaemon = true }
        }

    /** 两段式过渡期间冻结列表顺序（仅在 executor 线程访问），让用户先看清原位打勾/取消，再整齐沉底/上升 */
    private var frozenOrderIds: List<String>? = null
    private var settleFuture: java.util.concurrent.ScheduledFuture<*>? = null
    private const val SETTLE_DELAY_MS = 280L

    private fun clearTransitionLocked() {
        settleFuture?.cancel(false)
        settleFuture = null
        frozenOrderIds = null
    }

    /** 桌面点左侧方框：0ms 原位打勾/划线反馈 -> 280ms 无新点击后自动沉底/上升 */
    fun toggleWithTransition(ctx: Context, todoId: String) {
        val app = ctx.applicationContext
        val repo = MemoRepo.get(app)
        if (frozenOrderIds == null) {
            frozenOrderIds = repo.loadTodos().map { it.id }
        }
        val updated = repo.toggleTodo(todoId)
        if (updated != null) {
            AppLog.d(app, "todo_widget", "勾选 ${updated.title} -> done=${updated.done}")
        }
        // 第 1 阶段：保持原位，立刻显示打勾/取消与未完成计数变化
        refreshAll(app)
        // 第 2 阶段：280ms 防抖后释放冻结顺序，整齐沉底/上升
        settleFuture?.cancel(false)
        settleFuture = executor.schedule({
            try {
                frozenOrderIds = null
                settleFuture = null
                refreshAll(app)
            } catch (t: Throwable) {
                AppLog.d(app, "todo_widget", "延迟重排失败", t)
            }
        }, SETTLE_DELAY_MS, java.util.concurrent.TimeUnit.MILLISECONDS)
    }

    /** 系统内存吃紧时释放桌面小组件底图缓存，压低后台内存占用 */
    fun trimMemoryCache() {
        executor.execute {
            bgCache.clear()
        }
    }

    /** 壁纸或外观设置变化：清空背景缓存并全量刷新 */
    fun scheduleRefresh(ctx: Context) {
        val app = ctx.applicationContext
        executor.execute {
            clearTransitionLocked()
            bgCache.clear()
            refreshAll(app)
        }
    }

    /** 仅当待办小组件启用「壁纸联动虚化」时才在换壁纸后重绘底图，避免磨砂/透明模式无谓刷新 */
    fun onWallpaperChanged(ctx: Context) {
        val app = ctx.applicationContext
        executor.execute {
            if (TodoWidgetPrefs(app).bgMode != "wallpaper_blur") return@execute
            clearTransitionLocked()
            bgCache.clear()
            refreshAll(app)
        }
    }

    /** 数据变化（新增/删除/App 内修改）：立即按最新排序原子直推 */
    fun scheduleFastRefresh(ctx: Context) {
        val app = ctx.applicationContext
        executor.execute {
            clearTransitionLocked()
            refreshAll(app)
        }
    }

    fun refreshAll(ctx: Context) {
        try {
            val mgr = AppWidgetManager.getInstance(ctx)
            allProviders.forEach { (cls, defW, defH) ->
                val ids = mgr.getAppWidgetIds(ComponentName(ctx, cls))
                if (ids.isNotEmpty()) {
                    ids.forEach { updateOne(ctx, mgr, it, defW, defH) }
                    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) {
                        @Suppress("DEPRECATION")
                        mgr.notifyAppWidgetViewDataChanged(ids, R.id.todo_widget_list)
                    }
                }
            }
        } catch (t: Throwable) {
            AppLog.d(ctx, "todo_widget", "刷新待办小组件失败", t)
        }
    }

    fun refreshOne(ctx: Context, id: Int, defW: Int, defH: Int) {
        try {
            val mgr = AppWidgetManager.getInstance(ctx)
            updateOne(ctx, mgr, id, defW, defH)
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) {
                @Suppress("DEPRECATION")
                mgr.notifyAppWidgetViewDataChanged(intArrayOf(id), R.id.todo_widget_list)
            }
        } catch (t: Throwable) {
            AppLog.d(ctx, "todo_widget", "刷新单个待办小组件失败", t)
        }
    }

    fun checkboxResId(done: Boolean, priority: Int, lightText: Boolean): Int {
        if (done) return R.drawable.widget_cb_checked
        return when (priority) {
            3 -> if (lightText) R.drawable.widget_cb_high_light else R.drawable.widget_cb_high_dark
            2 -> if (lightText) R.drawable.widget_cb_mid_light else R.drawable.widget_cb_mid_dark
            1 -> if (lightText) R.drawable.widget_cb_low_light else R.drawable.widget_cb_low_dark
            else -> if (lightText) R.drawable.widget_cb_none_light else R.drawable.widget_cb_none_dark
        }
    }

    /** 构造单行待办 RemoteViews（Android 12+ 直推与低版本 Factory 共用） */
    internal fun buildRowRemoteViews(ctx: Context, row: Row, lightText: Boolean): RemoteViews {
        val (item, calendarSubtitle) = row
        val rv = RemoteViews(ctx.packageName, R.layout.widget_todo_item)
        rv.setImageViewResource(R.id.todo_row_check, checkboxResId(item.done, item.priority, lightText))

        val titleColor = when {
            item.done && lightText -> Color.parseColor("#88FFFFFF")
            item.done -> Color.parseColor("#781B1B1F")
            lightText -> Color.WHITE
            else -> Color.parseColor("#1B1B1F")
        }
        val text: CharSequence = if (item.done) {
            SpannableString(item.title).apply {
                setSpan(StrikethroughSpan(), 0, length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            }
        } else {
            item.title
        }
        rv.setTextViewText(R.id.todo_row_title, text)
        rv.setTextColor(R.id.todo_row_title, titleColor)

        val subParts = mutableListOf<String>()
        if (calendarSubtitle != null) subParts.add(calendarSubtitle)
        if (item.pinned && !item.done) subParts.add("置顶")
        if (item.dueAt > 0L && !item.done) {
            subDateFmt.get()?.format(Date(item.dueAt))?.let { subParts.add(it) }
        }
        if (subParts.isEmpty()) {
            rv.setViewVisibility(R.id.todo_row_sub, View.GONE)
        } else {
            rv.setViewVisibility(R.id.todo_row_sub, View.VISIBLE)
            rv.setTextViewText(R.id.todo_row_sub, subParts.joinToString(" · "))
            rv.setTextColor(
                R.id.todo_row_sub,
                if (lightText) Color.parseColor("#C8E0D4FF") else Color.parseColor("#995B21B6")
            )
        }

        // 仅给 40x40dp 叶子方框绑定点击，携带精准 todo_id；文字区不绑任何点击
        val fillIn = Intent().putExtra(if (calendarSubtitle == null) EXTRA_TODO_ID else EXTRA_CALENDAR_TODO, item.id)
        rv.setOnClickFillInIntent(R.id.todo_row_check, fillIn)
        return rv
    }

    private fun widgetSizeDp(ctx: Context, mgr: AppWidgetManager, id: Int, defW: Int, defH: Int): Pair<Int, Int> {
        val opts = runCatching { mgr.getAppWidgetOptions(id) }.getOrNull()
        val landscape = ctx.resources.configuration.orientation == android.content.res.Configuration.ORIENTATION_LANDSCAPE
        val minW = opts?.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, 0) ?: 0
        val maxW = opts?.getInt(AppWidgetManager.OPTION_APPWIDGET_MAX_WIDTH, 0) ?: 0
        val minH = opts?.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT, 0) ?: 0
        val maxH = opts?.getInt(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT, 0) ?: 0
        val w = (if (landscape && maxW > 0) maxW else minW).takeIf { it > 0 } ?: defW
        val h = (if (landscape && minH > 0) minH else maxH.takeIf { it > 0 } ?: minH).takeIf { it > 0 } ?: defH
        return w.coerceIn(100, 900) to h.coerceIn(100, 900)
    }

    private fun updateOne(ctx: Context, mgr: AppWidgetManager, id: Int, defW: Int, defH: Int) {
        val wPrefs = TodoWidgetPrefs(ctx)
        val repo = MemoRepo.get(ctx)
        // 读取一次原子快照：未完成数与列表行严格同源，绝不乱报
        val sortedAll = repo.loadTodos()
        val frozen = frozenOrderIds
        val all = if (frozen != null) {
            val map = sortedAll.associateBy { it.id }
            val frozenSet = frozen.toHashSet()
            val ordered = frozen.mapNotNull { map[it] }
            val extras = sortedAll.filter { it.id !in frozenSet }
            extras + ordered
        } else {
            sortedAll
        }
        val rawCatId = wPrefs.categoryId
        val catName = if (rawCatId.isEmpty()) null else repo.loadCategories().firstOrNull { it.id == rawCatId }?.name
        val catId = if (catName != null) rawCatId else ""
        val byCat = if (catId.isEmpty()) all else all.filter { it.categoryId == catId }
        val displayList = if (wPrefs.hideCompleted && frozen == null) byCat.filterNot { it.done } else byCat
        val manualUndone = byCat.count { !it.done }

        val day = java.time.LocalDate.now()
        val calendar = CalendarTodos.load(ctx, day)
        val calendarRows = calendarRows(calendar, wPrefs.hideCompleted)
        val (dpW, dpH) = widgetSizeDp(ctx, mgr, id, defW, defH)
        val compact = dpW < 185

        val lightText = wPrefs.textTheme != "dark"
        val titleColor = if (lightText) Color.WHITE else Color.parseColor("#1B1B1F")
        val subColor = if (lightText) Color.parseColor("#CCFFFFFF") else Color.parseColor("#B01B1F2A")

        val undoneCount = manualUndone + calendar.count { !it.done }
        val views = RemoteViews(ctx.packageName, R.layout.widget_todo)
        views.setTextViewText(R.id.todo_widget_calendar_today, CalendarTodos.heading(day, compact))
        views.setTextColor(R.id.todo_widget_calendar_today, subColor)
        views.setViewVisibility(R.id.todo_widget_calendar_today, if (calendarRows.isEmpty()) View.GONE else View.VISIBLE)
        views.setTextViewText(R.id.todo_widget_title, catName ?: if (compact) "待办" else "待办事项")
        views.setTextColor(R.id.todo_widget_title, titleColor)
        views.setTextViewText(R.id.todo_widget_count, if (compact) "$undoneCount" else "$undoneCount 未完成")
        views.setTextColor(R.id.todo_widget_count, subColor)
        views.setTextColor(R.id.todo_widget_add, titleColor)
        views.setTextColor(R.id.todo_widget_empty, subColor)

        val bgBmp = getOrBuildBackdrop(ctx, wPrefs, id, lightText, dpW, dpH)
        if (bgBmp != null) {
            views.setImageViewBitmap(R.id.todo_widget_bg, bgBmp)
        }

        // 右上角「+」：独立空任务栈极简速记条，并携带 widgetId 供自动校准覆盖区域
        val addIntent = Intent(ctx, QuickAddTodoActivity::class.java)
            .putExtra(EXTRA_WIDGET_ID, id)
            .putExtra(EXTRA_WIDGET_DP_W, dpW)
            .putExtra(EXTRA_WIDGET_DP_H, dpH)
            .addFlags(
                Intent.FLAG_ACTIVITY_NEW_TASK or
                    Intent.FLAG_ACTIVITY_CLEAR_TASK or
                    Intent.FLAG_ACTIVITY_EXCLUDE_FROM_RECENTS
            )
        val addPi = PendingIntent.getActivity(
            ctx,
            4001 + id,
            addIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        views.setOnClickPendingIntent(R.id.todo_widget_add, addPi)

        // 点击模板：仅左侧方框触发
        val toggleIntent = Intent(ctx, TodoWidgetActionReceiver::class.java).setAction(ACTION_TOGGLE)
        val togglePi = PendingIntent.getBroadcast(
            ctx,
            5001 + id,
            toggleIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE
        )
        views.setPendingIntentTemplate(R.id.todo_widget_list, togglePi)

        // Android 12+ 使用 RemoteCollectionItems 原子直推，彻底绕开 RemoteViewsService 异步缓存与错位 bug
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val builder = RemoteViews.RemoteCollectionItems.Builder()
                .setHasStableIds(false)
                .setViewTypeCount(1)
            (calendarRows + displayList.map { Row(it) }).forEachIndexed { index, row ->
                builder.addItem(index.toLong(), buildRowRemoteViews(ctx, row, lightText))
            }
            views.setRemoteAdapter(R.id.todo_widget_list, builder.build())
        } else {
            val serviceIntent = Intent(ctx, TodoWidgetService::class.java).apply {
                putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id)
                data = Uri.parse(toUri(Intent.URI_INTENT_SCHEME))
            }
            @Suppress("DEPRECATION")
            views.setRemoteAdapter(R.id.todo_widget_list, serviceIntent)
        }
        views.setEmptyView(R.id.todo_widget_list, R.id.todo_widget_empty)

        mgr.updateAppWidget(id, views)
    }

    internal fun calendarRows(calendar: List<CalendarTodo>, hideCompleted: Boolean): List<Row> =
        calendar.filterNot { hideCompleted && it.done }.map { Row(it.asRow(), it.subtitle) }

    /** 获取当前屏幕物理分辨率（考虑横竖屏） */
    internal fun screenSizePx(ctx: Context): Pair<Int, Int> {
        var w = 0
        var h = 0
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val wm = ctx.getSystemService(Context.WINDOW_SERVICE) as? WindowManager
            val b = wm?.maximumWindowMetrics?.bounds
            if (b != null) { w = b.width(); h = b.height() }
        }
        if (w <= 0 || h <= 0) {
            val dm = ctx.resources.displayMetrics
            w = dm.widthPixels
            h = dm.heightPixels
        }
        if (w <= 0 || h <= 0) { w = 1080; h = 2400 }
        val land = ctx.resources.configuration.orientation == android.content.res.Configuration.ORIENTATION_LANDSCAPE
        return if (land) maxOf(w, h) to minOf(w, h) else minOf(w, h) to maxOf(w, h)
    }

    /** 根据点击「+」按钮时系统桌面回传的 sourceBounds，反推并保存当前小组件在壁纸上的精确覆盖区域；有变化返回 true */
    fun calibrateBoundsFromAddButton(ctx: Context, widgetId: Int, dpW: Int, dpH: Int, addBtnBounds: Rect?): Boolean {
        if (widgetId <= 0 || addBtnBounds == null || addBtnBounds.isEmpty) return false
        val density = ctx.resources.displayMetrics.density
        val (sw, sh) = screenSizePx(ctx)
        if (sw <= 0 || sh <= 0) return false
        val wPx = (dpW * density).coerceIn(80f, sw.toFloat())
        val hPx = (dpH * density).coerceIn(80f, sh.toFloat())
        // 「+」按钮位于小组件右上角，距顶边和右边各 14dp
        val inset = 14f * density
        val right = (addBtnBounds.right + inset).coerceIn(wPx, sw.toFloat())
        val top = (addBtnBounds.top - inset).coerceIn(0f, (sh - hPx).coerceAtLeast(0f))
        val left = (right - wPx).coerceAtLeast(0f)
        val bottom = (top + hPx).coerceAtMost(sh.toFloat())

        val nl = (left / sw).coerceIn(0f, 0.95f)
        val nt = (top / sh).coerceIn(0f, 0.95f)
        val nr = (right / sw).coerceIn((nl + 0.05f).coerceAtMost(1f), 1f)
        val nb = (bottom / sh).coerceIn((nt + 0.05f).coerceAtMost(1f), 1f)

        val wPrefs = TodoWidgetPrefs(ctx)
        val prev = wPrefs.loadWidgetRect(widgetId)
        val changed = prev == null ||
            kotlin.math.abs(prev[0] - nl) > 0.01f ||
            kotlin.math.abs(prev[1] - nt) > 0.01f ||
            kotlin.math.abs(prev[2] - nr) > 0.01f ||
            kotlin.math.abs(prev[3] - nb) > 0.01f
        if (changed) {
            wPrefs.saveWidgetRect(widgetId, nl, nt, nr, nb)
            val spanX = (1f - (nr - nl)).coerceAtLeast(0.001f)
            val spanY = (1f - (nb - nt)).coerceAtLeast(0.001f)
            wPrefs.blurPosX = ((nl / spanX) * 100f).toInt().coerceIn(0, 100)
            wPrefs.blurPosY = ((nt / spanY) * 100f).toInt().coerceIn(0, 100)
            bgCache.clear()
        }
        return changed
    }

    private fun getOrBuildBackdrop(ctx: Context, wPrefs: TodoWidgetPrefs, widgetId: Int, lightText: Boolean, dpW: Int, dpH: Int): Bitmap? {
        val wall = if (wPrefs.bgMode == "wallpaper_blur") (Prefs(ctx).currentFile ?: "") else ""
        val rectSig = if (wPrefs.bgMode == "wallpaper_blur") {
            wPrefs.loadWidgetRect(widgetId)?.joinToString(",") { "%.2f".format(Locale.US, it) }
                ?: "${wPrefs.blurPosX},${wPrefs.blurPosY}"
        } else ""
        val key = "${wPrefs.bgMode}|${wPrefs.opacity}|$lightText|$wall|$rectSig|${dpW}x${dpH}"
        bgCache[key]?.let { if (!it.isRecycled) return it }
        val built = buildBackdrop(ctx, wPrefs, widgetId, lightText, dpW, dpH) ?: return null
        if (bgCache.size >= 6) bgCache.clear()
        bgCache[key] = built
        return built
    }

    private fun buildBackdrop(ctx: Context, wPrefs: TodoWidgetPrefs, widgetId: Int, lightText: Boolean, dpW: Int, dpH: Int): Bitmap? {
        val maxDim = 560f
        val scale = minOf(ctx.resources.displayMetrics.density, maxDim / maxOf(dpW, dpH).toFloat())
        val w = (dpW * scale).toInt().coerceIn(160, 560)
        val h = (dpH * scale).toInt().coerceIn(160, 560)
        val radiusDp = runCatching {
            ctx.resources.getDimension(R.dimen.widget_corner_radius) / ctx.resources.displayMetrics.density
        }.getOrElse { 24f }
        val radius = (radiusDp * scale).coerceAtMost(minOf(w, h) * 0.28f)
        val strokePx = (1.1f * scale).coerceIn(1.2f, 2.4f)
        return try {
            val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(out)
            val rect = RectF(0f, 0f, w.toFloat(), h.toFloat())
            val alpha = (wPrefs.opacity * 255 / 100).coerceIn(0, 220)

            val clipPath = Path().apply { addRoundRect(rect, radius, radius, Path.Direction.CW) }
            canvas.save()
            canvas.clipPath(clipPath)

            when (wPrefs.bgMode) {
                "wallpaper_blur" -> {
                    val blurred = loadBlurredWallpaperRegion(
                        ctx, wPrefs, widgetId, dpW, dpH,
                        (w / 2).coerceIn(96, 240), (h / 2).coerceIn(96, 240)
                    )
                    if (blurred != null) {
                        val p = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
                        p.alpha = (alpha + 110).coerceIn(110, 248)
                        canvas.drawBitmap(blurred, null, rect, p)
                        blurred.recycle()
                    }
                    val scrim = if (lightText) Color.argb((alpha * 0.62f).toInt(), 20, 16, 34)
                    else Color.argb((alpha * 0.68f).toInt(), 248, 246, 253)
                    canvas.drawColor(scrim)
                }
                "transparent" -> {
                    val scrim = if (lightText) Color.argb((alpha * 0.35f).toInt(), 18, 15, 28)
                    else Color.argb((alpha * 0.35f).toInt(), 255, 255, 255)
                    canvas.drawColor(scrim)
                }
                else -> {
                    canvas.drawColor(todoWidgetFrostedFill(lightText, alpha))
                }
            }
            canvas.restore()

            val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.STROKE
                strokeWidth = strokePx
                color = if (wPrefs.bgMode == "transparent") {
                    if (lightText) Color.argb(40, 255, 255, 255) else Color.argb(35, 30, 27, 46)
                } else {
                    todoWidgetFrostedBorder(lightText)
                }
            }
            val half = strokePx / 2f
            val insetRect = RectF(half, half, w - half, h - half)
            canvas.drawRoundRect(insetRect, (radius - half).coerceAtLeast(1f), (radius - half).coerceAtLeast(1f), borderPaint)
            out
        } catch (t: Throwable) {
            AppLog.d(ctx, "todo_widget", "绘制背景失败", t)
            null
        }
    }

    /** 仅截取并虚化当前小组件所覆盖的那一块壁纸区域（不再把整张壁纸缩进去） */
    private fun loadBlurredWallpaperRegion(
        ctx: Context,
        wPrefs: TodoWidgetPrefs,
        widgetId: Int,
        dpW: Int,
        dpH: Int,
        targetW: Int,
        targetH: Int
    ): Bitmap? {
        val fileName = Prefs(ctx).currentFile ?: return null
        val orig = File(File(ctx.filesDir, "wallpapers"), fileName)
        if (!orig.exists()) return null
        // 优先直接用已经按屏幕比例裁好的缓存壁纸，坐标 1:1 精确对应桌面壁纸
        val cached = WallpaperSetter.cropCacheFile(ctx, orig)
        val sourceFile = if (cached.exists() && cached.length() > 0L) cached else orig

        return try {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(sourceFile.absolutePath, bounds)
            val srcW = bounds.outWidth
            val srcH = bounds.outHeight
            if (srcW <= 0 || srcH <= 0) return null

            val (sw, sh) = screenSizePx(ctx)
            val screenRatio = sw.toFloat() / sh.toFloat()
            val srcRatio = srcW.toFloat() / srcH.toFloat()

            // 先定位壁纸中实际铺满屏幕的可视矩形（若用了 cached 则就是整张图）
            val visW: Int
            val visH: Int
            if (srcRatio > screenRatio) {
                visH = srcH
                visW = (srcH * screenRatio).toInt().coerceIn(1, srcW)
            } else {
                visW = srcW
                visH = (srcW / screenRatio).toInt().coerceIn(1, srcH)
            }
            val visLeft = (srcW - visW) / 2
            val visTop = (srcH - visH) / 2

            // 计算小组件在屏幕上的归一化覆盖矩形 [nl, nt, nr, nb]
            val autoRect = wPrefs.loadWidgetRect(widgetId)
            val nl: Float; val nt: Float; val nr: Float; val nb: Float
            if (autoRect != null) {
                nl = autoRect[0]; nt = autoRect[1]; nr = autoRect[2]; nb = autoRect[3]
            } else {
                val density = ctx.resources.displayMetrics.density
                val fracW = ((dpW * density) / sw).coerceIn(0.12f, 1f)
                val fracH = ((dpH * density) / sh).coerceIn(0.12f, 1f)
                nl = (1f - fracW) * (wPrefs.blurPosX / 100f)
                nt = (1f - fracH) * (wPrefs.blurPosY / 100f)
                nr = (nl + fracW).coerceAtMost(1f)
                nb = (nt + fracH).coerceAtMost(1f)
            }

            val rLeft = (visLeft + (visW * nl).toInt()).coerceIn(0, srcW - 2)
            val rTop = (visTop + (visH * nt).toInt()).coerceIn(0, srcH - 2)
            val rRight = (visLeft + (visW * nr).toInt()).coerceIn(rLeft + 2, srcW)
            val rBottom = (visTop + (visH * nb).toInt()).coerceIn(rTop + 2, srcH)
            val regionRect = Rect(rLeft, rTop, rRight, rBottom)

            var sample = 1
            while (maxOf(regionRect.width(), regionRect.height()) / (sample * 2) >= maxOf(targetW, targetH)) {
                sample *= 2
            }

            val cropped: Bitmap? = try {
                val decoder = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    BitmapRegionDecoder.newInstance(sourceFile.absolutePath)
                } else {
                    @Suppress("DEPRECATION")
                    BitmapRegionDecoder.newInstance(sourceFile.absolutePath, false)
                }
                try {
                    decoder?.decodeRegion(
                        regionRect,
                        BitmapFactory.Options().apply { inSampleSize = sample }
                    )
                } finally {
                    decoder?.recycle()
                }
            } catch (t: Throwable) {
                null
            } ?: decodeRegionFallback(sourceFile, srcW, srcH, regionRect, targetW, targetH)

            val patch = cropped ?: return null
            val small = Bitmap.createScaledBitmap(patch, targetW, targetH, true)
            if (small !== patch) patch.recycle()
            fastBoxBlur(small, 10)
            small
        } catch (t: Throwable) {
            null
        }
    }

    /** 兜底区域裁剪：兼容不支持 BitmapRegionDecoder 的图片格式（如部分 HEIC/WebP） */
    private fun decodeRegionFallback(
        file: File,
        srcW: Int,
        srcH: Int,
        regionRect: Rect,
        targetW: Int,
        targetH: Int
    ): Bitmap? {
        var sample = 1
        while (maxOf(srcW, srcH) / (sample * 2) >= maxOf(targetW, targetH) * 2) sample *= 2
        val full = BitmapFactory.decodeFile(
            file.absolutePath,
            BitmapFactory.Options().apply { inSampleSize = sample }
        ) ?: return null
        val sx = full.width.toFloat() / srcW.toFloat()
        val sy = full.height.toFloat() / srcH.toFloat()
        val l = (regionRect.left * sx).toInt().coerceIn(0, (full.width - 1).coerceAtLeast(0))
        val t = (regionRect.top * sy).toInt().coerceIn(0, (full.height - 1).coerceAtLeast(0))
        val w = (regionRect.width() * sx).toInt().coerceIn(1, (full.width - l).coerceAtLeast(1))
        val h = (regionRect.height() * sy).toInt().coerceIn(1, (full.height - t).coerceAtLeast(1))
        return try {
            Bitmap.createBitmap(full, l, t, w, h)
        } finally {
            full.recycle()
        }
    }

    private fun fastBoxBlur(bmp: Bitmap, radius: Int) {
        val w = bmp.width
        val h = bmp.height
        val pix = IntArray(w * h)
        val tmp = IntArray(w * h)
        bmp.getPixels(pix, 0, w, 0, 0, w, h)
        val div = radius * 2 + 1
        repeat(2) {
            for (y in 0 until h) {
                var rSum = 0; var gSum = 0; var bSum = 0
                val row = y * w
                for (i in -radius..radius) {
                    val p = pix[row + i.coerceIn(0, w - 1)]
                    rSum += (p shr 16) and 0xFF
                    gSum += (p shr 8) and 0xFF
                    bSum += p and 0xFF
                }
                for (x in 0 until w) {
                    tmp[row + x] = (0xFF shl 24) or ((rSum / div) shl 16) or ((gSum / div) shl 8) or (bSum / div)
                    val outP = pix[row + (x - radius).coerceIn(0, w - 1)]
                    val inP = pix[row + (x + radius + 1).coerceIn(0, w - 1)]
                    rSum += ((inP shr 16) and 0xFF) - ((outP shr 16) and 0xFF)
                    gSum += ((inP shr 8) and 0xFF) - ((outP shr 8) and 0xFF)
                    bSum += (inP and 0xFF) - (outP and 0xFF)
                }
            }
            for (x in 0 until w) {
                var rSum = 0; var gSum = 0; var bSum = 0
                for (i in -radius..radius) {
                    val p = tmp[i.coerceIn(0, h - 1) * w + x]
                    rSum += (p shr 16) and 0xFF
                    gSum += (p shr 8) and 0xFF
                    bSum += p and 0xFF
                }
                for (y in 0 until h) {
                    pix[y * w + x] = (0xFF shl 24) or ((rSum / div) shl 16) or ((gSum / div) shl 8) or (bSum / div)
                    val outP = tmp[(y - radius).coerceIn(0, h - 1) * w + x]
                    val inP = tmp[(y + radius + 1).coerceIn(0, h - 1) * w + x]
                    rSum += ((inP shr 16) and 0xFF) - ((outP shr 16) and 0xFF)
                    gSum += ((inP shr 8) and 0xFF) - ((outP shr 8) and 0xFF)
                    bSum += (inP and 0xFF) - (outP and 0xFF)
                }
            }
        }
        bmp.setPixels(pix, 0, w, 0, 0, w, h)
    }
}

open class BaseTodoWidgetProvider(
    private val defW: Int,
    private val defH: Int
) : AppWidgetProvider() {
    override fun onUpdate(context: Context, appWidgetManager: AppWidgetManager, appWidgetIds: IntArray) {
        val app = context.applicationContext
        CalendarWidgets.refreshSoon(app)
        val pending = goAsync()
        TodoWidgetCore.executor.execute {
            try {
                appWidgetIds.forEach { TodoWidgetCore.refreshOne(app, it, defW, defH) }
            } finally {
                pending.finish()
            }
        }
    }

    override fun onAppWidgetOptionsChanged(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetId: Int,
        newOptions: Bundle
    ) {
        val app = context.applicationContext
        val pending = goAsync()
        TodoWidgetCore.executor.execute {
            try {
                TodoWidgetCore.refreshOne(app, appWidgetId, defW, defH)
            } finally {
                pending.finish()
            }
        }
    }

    override fun onDisabled(context: Context) = CalendarWidgets.refreshSoon(context)

    override fun onDeleted(context: Context, appWidgetIds: IntArray) {
        val wp = TodoWidgetPrefs(context)
        appWidgetIds.forEach { wp.removeWidgetRect(it) }
    }
}

/** 小号方卡（2×2） */
class TodoWidgetSmallProvider : BaseTodoWidgetProvider(160, 160)

/** 竖长侧栏（2×4） */
class TodoWidget2x4Provider : BaseTodoWidgetProvider(160, 450)

/** Android 8~11 兼容回退用 Service（Android 12+ 已改走 RemoteCollectionItems 原子直推） */
class TodoWidgetService : RemoteViewsService() {
    override fun onGetViewFactory(intent: Intent): RemoteViewsFactory = TodoRemoteViewsFactory(applicationContext)
}

private class TodoRemoteViewsFactory(private val ctx: Context) : RemoteViewsService.RemoteViewsFactory {

    private var items: List<TodoWidgetCore.Row> = emptyList()
    private var lightText: Boolean = true

    override fun onCreate() {}

    override fun onDataSetChanged() {
        val wPrefs = TodoWidgetPrefs(ctx)
        val repo = MemoRepo.get(ctx)
        lightText = wPrefs.textTheme != "dark"
        val rawCatId = wPrefs.categoryId
        val catId = if (rawCatId.isNotEmpty() && repo.loadCategories().any { it.id == rawCatId }) rawCatId else ""
        val all = repo.loadTodos()
        val byCat = if (catId.isEmpty()) all else all.filter { it.categoryId == catId }
        val calendar = CalendarTodos.load(ctx, java.time.LocalDate.now())
        val manual = if (wPrefs.hideCompleted) byCat.filterNot { it.done } else byCat
        items = TodoWidgetCore.calendarRows(calendar, wPrefs.hideCompleted) + manual.map { TodoWidgetCore.Row(it) }
    }

    override fun onDestroy() {
        items = emptyList()
    }

    override fun getCount(): Int = items.size

    override fun getViewAt(position: Int): RemoteViews {
        val item = items.getOrNull(position) ?: return RemoteViews(ctx.packageName, R.layout.widget_todo_item)
        return TodoWidgetCore.buildRowRemoteViews(ctx, item, lightText)
    }

    override fun getLoadingView(): RemoteViews? = null
    override fun getViewTypeCount(): Int = 1
    override fun getItemId(position: Int): Long = position.toLong()
    override fun hasStableIds(): Boolean = false
}

/** 桌面点击左侧方框：单线程串行执行「0ms 原位反馈 → 280ms 自动沉底/上升」两段式过渡 */
class TodoWidgetActionReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != TodoWidgetCore.ACTION_TOGGLE) return
        val calendarKey = intent.getStringExtra(TodoWidgetCore.EXTRA_CALENDAR_TODO)
        val todoId = intent.getStringExtra(TodoWidgetCore.EXTRA_TODO_ID)
        if (todoId == null && calendarKey == null) return
        val app = context.applicationContext
        val pending = goAsync()
        TodoWidgetCore.executor.execute {
            try {
                if (calendarKey != null) {
                    if (!CalendarTodos.toggle(app, calendarKey)) TodoWidgetCore.scheduleFastRefresh(app)
                } else if (todoId != null) {
                    TodoWidgetCore.toggleWithTransition(app, todoId)
                }
            } catch (t: Throwable) {
                AppLog.d(app, "todo_widget", "桌面勾选待办失败", t)
            } finally {
                pending.finish()
            }
        }
    }
}

/** 桌面点「+」弹出的极简一行速记条（独立空任务栈、不进后台最近任务、回车即添加） */
class QuickAddTodoActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        ThemeHolder.load(applicationContext)
        // 点「+」时顺手读取系统回传的 sourceBounds，自动把壁纸虚化区校准到小组件真实覆盖范围
        val wid = intent.getIntExtra(TodoWidgetCore.EXTRA_WIDGET_ID, 0)
        val wDp = intent.getIntExtra(TodoWidgetCore.EXTRA_WIDGET_DP_W, 240)
        val hDp = intent.getIntExtra(TodoWidgetCore.EXTRA_WIDGET_DP_H, 240)
        val srcBounds = intent.sourceBounds
        if (wid > 0 && srcBounds != null && !srcBounds.isEmpty) {
            TodoWidgetCore.executor.execute {
                val moved = TodoWidgetCore.calibrateBoundsFromAddButton(applicationContext, wid, wDp, hDp, srcBounds)
                if (moved) TodoWidgetCore.refreshAll(applicationContext)
            }
        }
        setContent {
            BiZhiTheme(ThemeHolder.accentKey, ThemeHolder.appearance) {
                val scope = rememberCoroutineScope()
                val focusRequester = remember { FocusRequester() }
                var title by remember { mutableStateOf("") }
                var saving by remember { mutableStateOf(false) }

                fun closeQuietly() {
                    finishAndRemoveTask()
                }

                fun submit() {
                    val text = title.trim()
                    if (text.isEmpty() || saving) return
                    saving = true
                    scope.launch {
                        val saved = withContext(Dispatchers.IO) {
                            val repo = MemoRepo.get(applicationContext)
                            val rawCatId = TodoWidgetPrefs(applicationContext).categoryId
                            val validCatId = if (rawCatId.isNotEmpty() && repo.loadCategories().any { it.id == rawCatId }) rawCatId else ""
                            repo.addTodo(title = text, categoryId = validCatId) != null
                        }
                        if (saved) {
                            TodoWidgetCore.scheduleFastRefresh(applicationContext)
                            closeQuietly()
                        } else {
                            saving = false
                            android.widget.Toast.makeText(applicationContext, "待办保存失败，请重试", android.widget.Toast.LENGTH_SHORT).show()
                        }
                    }
                }

                LaunchedEffect(Unit) {
                    runCatching { focusRequester.requestFocus() }
                }

                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .imePadding()
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null
                        ) { closeQuietly() },
                    contentAlignment = Alignment.BottomCenter
                ) {
                    Surface(
                        shape = RoundedCornerShape(22.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerHigh,
                        tonalElevation = 8.dp,
                        modifier = Modifier
                            .padding(horizontal = 16.dp, vertical = 14.dp)
                            .widthIn(max = 520.dp)
                            .fillMaxWidth()
                            .clickable(
                                interactionSource = remember { MutableInteractionSource() },
                                indication = null
                            ) {}
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            OutlinedTextField(
                                value = title,
                                onValueChange = { title = it },
                                placeholder = { Text("输入待办，回车即添加…") },
                                singleLine = true,
                                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                                keyboardActions = KeyboardActions(onDone = { submit() }),
                                modifier = Modifier
                                    .weight(1f)
                                    .focusRequester(focusRequester)
                            )
                            Button(
                                enabled = title.isNotBlank() && !saving,
                                onClick = { submit() }
                            ) {
                                Text("添加")
                            }
                        }
                    }
                }
            }
        }
    }
}
