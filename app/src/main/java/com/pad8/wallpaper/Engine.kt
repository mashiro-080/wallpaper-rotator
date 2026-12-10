package com.pad8.wallpaper

import android.app.AlarmManager
import android.app.PendingIntent
import android.app.WallpaperManager
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.app.job.JobInfo
import android.app.job.JobScheduler
import android.graphics.BitmapRegionDecoder
import android.graphics.Rect
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.os.SystemClock
import android.provider.Settings
import android.view.WindowManager
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import java.io.File
import java.time.Instant
import java.time.LocalTime
import java.time.ZoneId
import java.util.concurrent.TimeUnit

/** 把图片裁成屏幕比例并设成桌面/锁屏壁纸 */
object WallpaperSetter {

    private const val JPEG_QUALITY = 92

    /** 裁剪结果会缓存成一张 JPEG，设壁纸时直接复用，省掉每次重解码 + 重新编码 */
    fun cropCacheFile(ctx: Context, file: File): File = cropCacheFile(ctx, file, targetSize(ctx))

    private fun cropCacheFile(ctx: Context, file: File, target: Pair<Int, Int>): File {
        val dir = File(ctx.cacheDir, "cropped").apply { if (!exists()) mkdirs() }
        // v3：缓存 key 带上比例方向，手机和平板不会互相串用
        val tag = if (target.first > target.second) "L" else "P"
        return File(dir, "v3$tag${file.nameWithoutExtension}_${file.length()}_${target.first}x${target.second}.jpg")
    }

    /** 提前把裁剪结果准备好（弹窗一打开就在后台跑），点确认时几乎瞬间完成 */
    fun warmUp(ctx: Context, file: File) {
        try {
            if (!file.exists()) return
            // 走带锁的 ensureCropped，避免和点击确认时的裁剪同时写同一个临时文件
            val target = targetSize(ctx)
            ensureCropped(ctx, file, cropCacheFile(ctx, file, target), target)
        } catch (t: Throwable) {
            AppLog.d(ctx, "set", "预热失败", t)
        }
    }

    private fun buildCropped(ctx: Context, file: File, out: File, target: Pair<Int, Int>): Boolean {
        val bmp = try {
            decodeAndCrop(file, target.first, target.second)
        } catch (t: Throwable) {
            AppLog.d(ctx, "set", "解码异常", t)
            null
        } ?: return false
        // 先写临时文件再改名，避免中途失败留下半张图
        val tmp = File(out.path + ".tmp")
        return try {
            val written = tmp.outputStream().use { bmp.compress(Bitmap.CompressFormat.JPEG, JPEG_QUALITY, it) }
            if (!written || tmp.length() <= 0L) return false
            // 组件也会读取这个文件，只发布完整的 JPEG。
            android.system.Os.rename(tmp.absolutePath, out.absolutePath)
            trimCache(out.parentFile)
            true
        } catch (t: Throwable) {
            AppLog.d(ctx, "set", "写裁剪缓存失败", t)
            false
        } finally {
            tmp.delete()
            bmp.recycle()
        }
    }

    /** 只保留最近的 24 张缓存，顺带清掉历史遗留的临时文件 */
    private fun trimCache(dir: File?) {
        try {
            if (dir == null) return
            val all = dir.listFiles()?.filter { it.isFile } ?: return
            all.filter { it.name.endsWith(".tmp") }.forEach { it.delete() }
            val files = all.filterNot { it.name.endsWith(".tmp") }.sortedByDescending { it.lastModified() }
            files.drop(24).forEach { it.delete() }
        } catch (t: Throwable) {
            // 清理失败不影响主流程
        }
    }

    /** 同一时刻只允许一个线程处理裁剪，避免弹窗预热和点击切换同时写同一张缓存 */
    @Synchronized
    private fun ensureCropped(ctx: Context, file: File, out: File, target: Pair<Int, Int>): Boolean {
        if (out.length() > 0L) {
            out.setLastModified(System.currentTimeMillis())
            return true
        }
        return buildCropped(ctx, file, out, target)
    }

    internal data class ApplyResult(val ok: Boolean, val message: String, val unreadable: Boolean = false)

    internal fun apply(ctx: Context, file: File, alsoLock: Boolean): ApplyResult {
        if (!file.exists()) {
            AppLog.d(ctx, "set", "壁纸文件不存在: ${file.name}")
            return ApplyResult(false, "壁纸文件不见了，请重新添加", unreadable = true)
        }
        val t0 = SystemClock.elapsedRealtime()
        val target = targetSize(ctx)
        val cropped = cropCacheFile(ctx, file, target)
        val cached = cropped.exists() && cropped.length() > 0L
        if (!ensureCropped(ctx, file, cropped, target)) {
            return ApplyResult(false, "图片读取失败", unreadable = true)
        }
        val t1 = SystemClock.elapsedRealtime()

        return try {
            val wm = WallpaperManager.getInstance(ctx)
            cropped.inputStream().use { wm.setStream(it, null, true, WallpaperManager.FLAG_SYSTEM) }
            var text = "桌面壁纸已切换"
            if (alsoLock) {
                // 两次写入之间留一点间隔，避免系统连续重建壁纸层造成闪屏
                try {
                    Thread.sleep(250)
                } catch (ignored: InterruptedException) {
                }
                text = try {
                    cropped.inputStream().use { wm.setStream(it, null, true, WallpaperManager.FLAG_LOCK) }
                    "桌面和锁屏壁纸已切换"
                } catch (t: Throwable) {
                    AppLog.d(ctx, "set", "锁屏设置被系统拒绝", t)
                    "桌面已切换（系统不允许改锁屏）"
                }
            }
            val t2 = SystemClock.elapsedRealtime()
            AppLog.d(
                ctx, "set",
                "成功 ${file.name} 缓存=$cached 准备=${t1 - t0}ms 设置=${t2 - t1}ms 锁屏=$alsoLock"
            )
            ApplyResult(true, text)
        } catch (t: Throwable) {
            // 缓存文件万一坏了，删掉重来一次；仍失败就走老的位图路径兜底
            AppLog.d(ctx, "set", "流式设置失败，尝试回退", t)
            cropped.delete()
            if (ensureCropped(ctx, file, cropped, target)) {
                try {
                    val wm = WallpaperManager.getInstance(ctx)
                    cropped.inputStream().use { wm.setStream(it, null, true, WallpaperManager.FLAG_SYSTEM) }
                    if (alsoLock) {
                        cropped.inputStream().use { wm.setStream(it, null, true, WallpaperManager.FLAG_LOCK) }
                    }
                    AppLog.d(ctx, "set", "重试成功 ${file.name} 锁屏=$alsoLock")
                    return ApplyResult(true, if (alsoLock) "桌面和锁屏壁纸已切换" else "桌面壁纸已切换")
                } catch (t2: Throwable) {
                    AppLog.d(ctx, "set", "重试仍失败，改用位图直设", t2)
                }
            }
            applyViaBitmap(ctx, file, alsoLock)
        }
    }

    /** 兜底路径：解码成位图直接 setBitmap（旧逻辑，胜在稳） */
    @Suppress("DEPRECATION")
    private fun applyViaBitmap(ctx: Context, file: File, alsoLock: Boolean): ApplyResult {
        val target = targetSize(ctx)
        val bmp = try {
            decodeAndCrop(file, target.first, target.second)
        } catch (t: Throwable) {
            AppLog.d(ctx, "set", "兜底解码失败", t)
            null
        } ?: return ApplyResult(false, "图片读取失败", unreadable = true)
        return try {
            val wm = WallpaperManager.getInstance(ctx)
            wm.setBitmap(bmp, null, true, WallpaperManager.FLAG_SYSTEM)
            var text = "桌面壁纸已切换"
            if (alsoLock) {
                text = try {
                    wm.setBitmap(bmp, null, true, WallpaperManager.FLAG_LOCK)
                    "桌面和锁屏壁纸已切换"
                } catch (t: Throwable) {
                    "桌面已切换（系统不允许改锁屏）"
                }
            }
            AppLog.d(ctx, "set", "兜底成功 ${file.name}")
            ApplyResult(true, text)
        } catch (t: Throwable) {
            AppLog.d(ctx, "set", "兜底也失败", t)
            ApplyResult(false, "切换失败：" + (t.message ?: t.javaClass.simpleName))
        } finally {
            bmp.recycle()
        }
    }

    /**
     * 壁纸目标尺寸。
     * - 平板：长边 × 短边（横图），家居桌面就是横屏，保持原行为
     * - 手机：短边 × 长边（竖图），否则系统会二次裁切掉主体
     */
    private fun targetSize(ctx: Context): Pair<Int, Int> {
        var w = 0
        var h = 0
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val wm = ctx.getSystemService(Context.WINDOW_SERVICE) as? WindowManager
            val bounds = wm?.maximumWindowMetrics?.bounds
            if (bounds != null) {
                w = bounds.width()
                h = bounds.height()
            }
        }
        if (w <= 0 || h <= 0) {
            val dm = ctx.resources.displayMetrics
            w = dm.widthPixels
            h = dm.heightPixels
        }
        if (w <= 0 || h <= 0) {
            w = 3200
            h = 2136
        }
        val tablet = DeviceProfile.detect(ctx) == FormFactor.TABLET
        return if (tablet) maxOf(w, h) to minOf(w, h) else minOf(w, h) to maxOf(w, h)
    }

    /**
     * 优先只解码「需要的那块区域」：峰值内存比整图解码少一半以上，
     * 避免切换瞬间把系统内存挤爆（SystemUI 被回收就会出现长时间黑屏）。
     */
    internal fun decodeAndCrop(file: File, targetW: Int, targetH: Int): Bitmap? {
        val region = try {
            decodeCropRegion(file, targetW, targetH)
        } catch (_: Exception) {
            null
        }
        return region ?: decodeCropLegacy(file, targetW, targetH)
    }

    private fun decodeCropRegion(file: File, targetW: Int, targetH: Int): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.absolutePath, bounds)
        val srcW = bounds.outWidth
        val srcH = bounds.outHeight
        if (srcW <= 0 || srcH <= 0) return null

        val dstRatio = targetW.toFloat() / targetH.toFloat()
        val srcRatio = srcW.toFloat() / srcH.toFloat()
        val regionW: Int
        val regionH: Int
        if (srcRatio > dstRatio) {
            regionH = srcH
            regionW = (srcH * dstRatio).toInt().coerceAtLeast(1)
        } else {
            regionW = srcW
            regionH = (srcW / dstRatio).toInt().coerceAtLeast(1)
        }
        val left = ((srcW - regionW) / 2).coerceAtLeast(0)
        val top = ((srcH - regionH) / 2).coerceAtLeast(0)

        var sample = 1
        while (maxOf(regionW, regionH) / (sample * 2) >= maxOf(targetW, targetH)) sample *= 2

        val decoder = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            BitmapRegionDecoder.newInstance(file.absolutePath)
        } else {
            @Suppress("DEPRECATION")
            BitmapRegionDecoder.newInstance(file.absolutePath, false)
        } ?: return null
        val region = try {
            decoder.decodeRegion(
                Rect(left, top, left + regionW, top + regionH),
                BitmapFactory.Options().apply {
                    inSampleSize = sample
                    inPreferredConfig = Bitmap.Config.ARGB_8888
                }
            )
        } finally {
            decoder.recycle()
        } ?: return null

        if (region.width == targetW && region.height == targetH) return region
        val scaled = Bitmap.createScaledBitmap(region, targetW, targetH, true)
        if (scaled !== region) region.recycle()
        return scaled
    }

    /** 兜底：整图解码再裁剪（老逻辑，任何异常都退回到这里） */
    private fun decodeCropLegacy(file: File, targetW: Int, targetH: Int): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.absolutePath, bounds)
        val srcW = bounds.outWidth
        val srcH = bounds.outHeight
        if (srcW <= 0 || srcH <= 0) return null

        var sample = 1
        while (maxOf(srcW, srcH) / (sample * 2) >= maxOf(targetW, targetH)) sample *= 2

        val opts = BitmapFactory.Options().apply {
            inSampleSize = sample
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        val src = BitmapFactory.decodeFile(file.absolutePath, opts) ?: return null

        val dstRatio = targetW.toFloat() / targetH.toFloat()
        val srcRatio = src.width.toFloat() / src.height.toFloat()
        val cropW: Int
        val cropH: Int
        if (srcRatio > dstRatio) {
            cropH = src.height
            cropW = (src.height * dstRatio).toInt().coerceAtLeast(1)
        } else {
            cropW = src.width
            cropH = (src.width / dstRatio).toInt().coerceAtLeast(1)
        }
        val x = ((src.width - cropW) / 2).coerceAtLeast(0)
        val y = ((src.height - cropH) / 2).coerceAtLeast(0)

        val cropped = if (cropW == src.width && cropH == src.height) {
            src
        } else {
            Bitmap.createBitmap(src, x, y, cropW, cropH).also { if (it !== src) src.recycle() }
        }
        if (cropped.width == targetW && cropped.height == targetH) return cropped
        val scaled = Bitmap.createScaledBitmap(cropped, targetW, targetH, true)
        if (scaled !== cropped) cropped.recycle()
        return scaled
    }
}

/** 挑下一张并落盘设置 */
object Rotator {

    internal data class RandomPick(val index: Int, val attempted: Set<String>)

    /** 在当前范围内不放回抽取。以文件名跟踪本轮，列表重排或增删后仍能续播。 */
    internal fun drawRandom(pool: List<WallpaperItem>, currentFile: String?, previous: Set<String>): RandomPick {
        val attempted = pool.mapTo(HashSet()) { it.fileName }
        attempted.retainAll(previous)
        val eligible = pool.indices.filter { pool[it].fileName != currentFile }.ifEmpty { listOf(0) }
        val remaining = eligible.filter { pool[it].fileName !in attempted }
        val index = if (remaining.isEmpty()) {
            attempted.clear()
            eligible.random()
        } else {
            remaining.random()
        }
        attempted.add(pool[index].fileName)
        return RandomPick(index, attempted)
    }

    internal fun nextSequentialIndex(pool: List<WallpaperItem>, current: String?, unreadable: String?): Int {
        val lastAttempt = pool.indexOfFirst { it.fileName == unreadable }
        val currentIndex = pool.indexOfFirst { it.fileName == current }
        return ((if (lastAttempt >= 0) lastAttempt else currentIndex) + 1) % pool.size
    }

    fun switchToNext(ctx: Context): Pair<Boolean, String> {
        val repo = WallpaperRepo.get(ctx)
        val prefs = Prefs(ctx)
        val all = repo.load()
        if (all.isEmpty()) return false to "壁纸库是空的，先添加几张壁纸"

        // 轮播范围：全部壁纸，或指定的一个分组
        var scopeName = "全部壁纸"
        var groupId: String? = null
        var pool = all
        if (prefs.scopeMode == "group") {
            val gid = prefs.scopeGroupId
            val group = repo.loadGroups().firstOrNull { it.id == gid }
            if (group != null) {
                val inGroup = all.filter { it.groupId == group.id }
                if (inGroup.isNotEmpty()) {
                    pool = inGroup
                    groupId = group.id
                    scopeName = "分组「${group.name}」"
                } else {
                    AppLog.d(ctx, "switch", "分组「${group.name}」是空的，回退到全部壁纸")
                }
            } else {
                AppLog.d(ctx, "switch", "设定的分组已不存在，回退到全部壁纸")
            }
        }

        val currentFile = prefs.currentFile
        val pick = if (prefs.mode == "rand") drawRandom(pool, currentFile, prefs.randomRound(groupId)) else null
        val index = pick?.index ?: nextSequentialIndex(pool, currentFile, prefs.sequentialUnreadableFile)
        val next = pool[index]

        val (ok, msg, unreadable) = WallpaperSetter.apply(ctx, repo.fileOf(next), prefs.lockEnabled)
        if (pick != null) {
            // 损坏图片本轮只尝试一次，下轮重试，避免剩下最后一张时卡住。
            prefs.finishRandomPick(groupId, pick.attempted, if (ok) next.fileName else null)
        } else if (unreadable) {
            prefs.sequentialUnreadableFile = next.fileName
        }
        if (ok) {
            if (pick == null) prefs.currentFile = next.fileName
            if (prefs.sequentialUnreadableFile != null) prefs.sequentialUnreadableFile = null
            return true to "$msg（$scopeName 第 ${index + 1} 张 / 共 ${pool.size} 张）"
        }
        return false to msg
    }
}

/**
 * 唯一的切换入口，闹钟、兜底任务、小组件、手动操作都走这里。
 * 带一个「还没到点就跳过」的闸门，避免多条路径同时触发时连换两张。
 */
object Switcher {

    /**
     * 所有切换串行执行：闹钟、兜底、补跑、小组件、手动可能同时到达，
     * 排队后第二个进来时 nextAt 已被前一个更新，闸门会正确跳过，不会连换两张。
     */
    private val lock = Any()

    /** 用户在主界面点名要某一张：直接设成壁纸，并重新计算下一次切换 */
    fun applyItem(ctx: Context, item: WallpaperItem, source: String = "手动选择"): Pair<Boolean, String> =
        synchronized(lock) { applyItemLocked(ctx, item, source) }

    fun run(ctx: Context, source: String, force: Boolean = false): Pair<Boolean, String> =
        synchronized(lock) { runLocked(ctx, source, force) }

    private fun applyItemLocked(ctx: Context, item: WallpaperItem, source: String): Pair<Boolean, String> {
        val repo = WallpaperRepo.get(ctx)
        val prefs = Prefs(ctx)
        AppLog.d(ctx, "switch", "指定壁纸：${item.fileName}（来源=$source）")
        val (ok, msg) = WallpaperSetter.apply(ctx, repo.fileOf(item), prefs.lockEnabled)
        if (ok) {
            prefs.currentFile = item.fileName
            prefs.sequentialUnreadableFile = null
            prefs.lastSwitchAt = System.currentTimeMillis()
            prefs.lastSource = source
            prefs.lastMessage = msg
        }
        AppLog.d(ctx, "switch", "结果：" + msg)
        if (ok) Scheduler.afterSwitch(ctx)
        WidgetCore.scheduleRefresh(ctx)
        if (ok) TodoWidgetCore.onWallpaperChanged(ctx)
        return ok to msg
    }

    private fun runLocked(ctx: Context, source: String, force: Boolean): Pair<Boolean, String> {
        val prefs = Prefs(ctx)
        val now = System.currentTimeMillis()

        if (!force) {
            // 自动切换关掉了：闹钟、兜底任务即便漏网也不许换
            if (!prefs.autoSwitch) {
                AppLog.d(ctx, "switch", "自动切换已暂停，忽略本次触发（来源=$source）")
                Scheduler.cancelAllPending(ctx)
                return false to "自动切换已暂停"
            }
            val nextAt = prefs.nextAt
            if (nextAt > now) {
                AppLog.d(ctx, "switch", "闸门跳过：来源=$source，距离预定还有 ${(nextAt - now) / 1000} 秒")
                return false to "还没到切换时间，跳过"
            }
            // 屏幕亮着时先不换，避免系统刷壁纸把用户正在看的画面闪黑
            if (prefs.onlyWhenScreenOff && Scheduler.isScreenOn(ctx)) {
                AppLog.d(ctx, "switch", "屏幕亮着，等锁屏后再切（来源=$source）")
                Scheduler.scheduleIdleSwitch(ctx)
                return false to "屏幕亮着，锁屏后切换"
            }
        }
        AppLog.d(ctx, "switch", "开始切换：来源=$source，强制=$force")
        val result = Rotator.switchToNext(ctx)
        if (result.first) {
            prefs.lastSwitchAt = now
            prefs.lastSource = source
        }
        prefs.lastMessage = result.second
        AppLog.d(ctx, "switch", "结果：" + result.second)
        if (result.first || !force) Scheduler.afterSwitch(ctx)
        WidgetCore.scheduleRefresh(ctx)
        if (result.first) TodoWidgetCore.onWallpaperChanged(ctx)
        return result
    }
}

/** 闹钟到点：系统拉起 App 执行切换（复用有界线程池，WakeLock 收紧至 15 秒防电损与 ANR） */
class AlarmReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        val ctx = context.applicationContext
        AppLog.d(ctx, "alarm", "闹钟触发，开始执行")
        val pending = goAsync()
        AppExecutors.bg.execute {
            var wakeLock: PowerManager.WakeLock? = null
            try {
                runCatching {
                    val pm = ctx.getSystemService(Context.POWER_SERVICE) as? PowerManager
                    wakeLock = pm?.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "bizhi:switch")
                    wakeLock?.acquire(15_000L)
                }.onFailure { AppLog.d(ctx, "alarm", "获取唤醒锁失败", it) }
                Switcher.run(ctx, "闹钟")
            } catch (t: Throwable) {
                AppLog.d(ctx, "alarm", "闹钟执行异常", t)
                // 失败也要把下一次排上，不然链条断掉
                Scheduler.afterSwitch(ctx)
            } finally {
                runCatching { wakeLock?.let { if (it.isHeld) it.release() } }
                pending.finish()
            }
        }
    }
}

/** 开机 / 应用更新后重新排下一次 */
class BootReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        val ctx = context.applicationContext
        AppLog.d(ctx, "boot", "收到 ${intent.action}，开始重排")
        val pending = goAsync()
        AppExecutors.bg.execute {
            try {
                runCatching { TodoReminder.rescheduleAll(ctx) }
                    .onFailure { AppLog.d(ctx, "boot", "待办提醒重排失败", it) }
                runCatching { CalendarReminders.reschedule(ctx) }
                    .onFailure { AppLog.d(ctx, "boot", "日历提醒重排失败", it) }
                runCatching { runBlocking { Scheduler.ensure(ctx, forceRearm = true) } }
                    .onFailure { AppLog.d(ctx, "boot", "壁纸轮换重排失败", it) }
                WidgetCore.refreshAll(ctx)
                runCatching { TodoWidgetCore.executor.submit { TodoWidgetCore.refreshAll(ctx) }.get() }
                    .onFailure { AppLog.d(ctx, "boot", "待办小组件刷新失败", it) }
            } catch (t: Throwable) {
                AppLog.d(ctx, "boot", "重排失败", t)
            } finally {
                pending.finish()
            }
        }
    }
}

/** 电池优化 / 精确闹钟 权限相关的辅助 */
object PowerHelper {

    fun isIgnoringBatteryOptimizations(ctx: Context): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.M) return true
        val pm = ctx.getSystemService(Context.POWER_SERVICE) as? PowerManager ?: return false
        return pm.isIgnoringBatteryOptimizations(ctx.packageName)
    }

    fun hasExactAlarmPermission(ctx: Context): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return true
        val am = ctx.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return false
        return am.canScheduleExactAlarms()
    }

    /** 申请「忽略电池优化」 */
    fun requestIgnoreBattery(ctx: Context): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.M) return false
        val intent = Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS)
            .setData(Uri.parse("package:" + ctx.packageName))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        return try {
            ctx.startActivity(intent)
            true
        } catch (t: Throwable) {
            try {
                ctx.startActivity(
                    Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                )
                true
            } catch (t2: Throwable) {
                false
            }
        }
    }

    /** 申请「闹钟和提醒」（精确闹钟）权限 */
    fun requestExactAlarm(ctx: Context): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return false
        val intent = Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM)
            .setData(Uri.parse("package:" + ctx.packageName))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        return try {
            ctx.startActivity(intent)
            true
        } catch (t: Throwable) {
            false
        }
    }

    /** 尝试打开小米的自启动管理页（不同机型可能打不开，失败返回 false） */
    fun openAutoStartSettings(ctx: Context): Boolean {
        val candidates = listOf(
            ComponentName("com.miui.securitycenter", "com.miui.permcenter.autostart.AutoStartManagementActivity"),
            ComponentName("com.miui.powerkeeper", "com.miui.powerkeeper.ui.HiddenAppsConfigActivity")
        )
        for (cn in candidates) {
            try {
                val intent = Intent().setComponent(cn).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                if (ctx.packageManager.resolveActivity(intent, 0) != null) {
                    ctx.startActivity(intent)
                    return true
                }
            } catch (t: Throwable) {
                // 试下一个
            }
        }
        return false
    }

    fun openAppDetails(ctx: Context) {
        try {
            ctx.startActivity(
                Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS)
                    .setData(Uri.parse("package:" + ctx.packageName))
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
        } catch (t: Throwable) {
            // 打不开就算了
        }
    }
}

/**
 * 调度核心（v1.3）：
 * - 主：AlarmManager 精确闹钟（setExactAndAllowWhileIdle），能穿透 Doze、唤醒 CPU，
 *   App 被划掉、进程被杀也能把 App 拉起来执行。
 * - 备：WorkManager 一次性任务晚 60 秒兜底，闹钟被系统压掉时补一刀。
 * - 两种排期方式：按间隔（interval）或每天固定时间（daily），互斥。
 */
object Scheduler {

    private const val TAG = "bizhi_backup_switch"
    /** 兜底任务用唯一名称排队：每次重排直接替换旧的，不会越堆越多 */
    private const val UNIQUE_BACKUP = "bizhi_backup_switch_unique"
    private const val ALARM_REQUEST = 1001

    private var lastArmedAt: Long = 0L
    private var legacyCleaned: Boolean = false

    fun intervalMs(prefs: Prefs): Long =
        prefs.intervalMinutes.coerceIn(1, 24 * 60 * 30) * 60_000L

    /** 算出下一次该切换的绝对时间 */
    fun nextDueAt(prefs: Prefs, from: Long = System.currentTimeMillis()): Long {
        if (prefs.scheduleMode == "daily") {
            val minute = prefs.dailyMinute.coerceIn(0, 24 * 60 - 1)
            return nextDailyDueAt(minute, from, ZoneId.systemDefault())
        }
        return from + intervalMs(prefs)
    }

    internal fun nextDailyDueAt(minute: Int, from: Long, zone: ZoneId): Long {
        val date = Instant.ofEpochMilli(from).atZone(zone).toLocalDate()
        val time = LocalTime.of(minute / 60, minute % 60)
        val today = date.atTime(time).atZone(zone).withLaterOffsetAtOverlap().toInstant().toEpochMilli()
        if (today > from) return today
        return date.plusDays(1).atTime(time).atZone(zone).withLaterOffsetAtOverlap().toInstant().toEpochMilli()
    }

    /** 排到指定时刻：主精确闹钟 + 省电兜底（具备精确闹钟权限时兜底延后 15 分钟，避免闹钟成功后 60 秒二次唤醒 CPU） */
    private fun armAt(ctx: Context, at: Long) {
        val delay = (at - System.currentTimeMillis()).coerceAtLeast(0L)
        val alarm = armAlarm(ctx, delay, at)
        val backupPadMs = if (alarm == AlarmMode.EXACT) 15 * 60_000L else 60_000L
        val backupQueued = enqueueBackup(ctx, delay + backupPadMs)
        lastArmedAt = if (alarm != AlarmMode.FAILED || backupQueued) at else 0L
    }

    private enum class AlarmMode { EXACT, INEXACT, FAILED }

    private fun armAlarm(ctx: Context, delayMs: Long, at: Long): AlarmMode {
        val am = ctx.getSystemService(AlarmManager::class.java) ?: return AlarmMode.FAILED
        return try {
            val exact = setIdleAlarmWithFallback(am, AlarmManager.RTC_WAKEUP, at, alarmIntent(ctx))
            val mode = if (exact) "精确" else "非精确"
            AppLog.d(ctx, "alarm", "排闹钟 ${AppLog.time(at)}（$mode，${delayMs / 1000} 秒后）")
            if (exact) AlarmMode.EXACT else AlarmMode.INEXACT
        } catch (e: RuntimeException) {
            AppLog.d(ctx, "alarm", "排闹钟失败，保留后台任务兜底", e)
            AlarmMode.FAILED
        }
    }

    private fun alarmIntent(ctx: Context): PendingIntent {
        val intent = Intent(ctx, AlarmReceiver::class.java).setAction("com.pad8.wallpaper.ACTION_SWITCH")
        return PendingIntent.getBroadcast(
            ctx,
            ALARM_REQUEST,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    private fun enqueueBackup(ctx: Context, delayMs: Long): Boolean {
        val request = OneTimeWorkRequestBuilder<SwitchWorker>()
            .setInitialDelay(delayMs.coerceAtLeast(0L), TimeUnit.MILLISECONDS)
            .addTag(TAG)
            .build()
        try {
            WorkManager.getInstance(ctx).enqueueUniqueWork(UNIQUE_BACKUP, ExistingWorkPolicy.REPLACE, request)
            return true
        } catch (t: Throwable) {
            AppLog.d(ctx, "sched", "排兜底任务失败", t)
            return false
        }
    }

    /** 换完一张：重新算下一次 */
    @Synchronized
    fun afterSwitch(ctx: Context) {
        val prefs = Prefs(ctx)
        if (!prefs.autoSwitch) {
            // 已暂停：换完就停在这里，不再排下一次
            cancelPending(ctx, prefs)
            return
        }
        cancelIdleSwitch(ctx)
        val due = nextDueAt(prefs)
        prefs.nextAt = due
        armAt(ctx, due)
    }

    /** 取消所有待执行的闹钟和兜底任务 */
    private fun cancelPending(ctx: Context, prefs: Prefs) {
        cancelIdleSwitch(ctx)
        try {
            WorkManager.getInstance(ctx).cancelAllWorkByTag(TAG)
        } catch (t: Throwable) {
            AppLog.d(ctx, "sched", "取消兜底任务失败", t)
        }
        try {
            val am = ctx.getSystemService(Context.ALARM_SERVICE) as? AlarmManager
            am?.cancel(alarmIntent(ctx))
        } catch (t: Throwable) {
            AppLog.d(ctx, "sched", "取消闹钟失败", t)
        }
        prefs.nextAt = 0L
        lastArmedAt = 0L
    }

    /** 屏幕是否亮着 */
    fun isScreenOn(ctx: Context): Boolean {
        val pm = ctx.getSystemService(Context.POWER_SERVICE) as? PowerManager ?: return false
        return pm.isInteractive
    }

    private const val IDLE_JOB_ID = 4201

    /**
     * 到点但屏幕亮着：挂一个「设备空闲才执行」的任务。
     * 用户锁屏后系统进入空闲，才真正写壁纸——不会在他用手机时黑屏。
     */
    @Synchronized
    fun scheduleIdleSwitch(ctx: Context) {
        val prefs = Prefs(ctx)
        if (!prefs.autoSwitch || !prefs.onlyWhenScreenOff || prefs.nextAt > System.currentTimeMillis()) return
        try {
            val js = ctx.getSystemService(Context.JOB_SCHEDULER_SERVICE) as? JobScheduler ?: return
            val comp = ComponentName(ctx, IdleSwitchJobService::class.java)
            val job = JobInfo.Builder(IDLE_JOB_ID, comp)
                .setRequiresDeviceIdle(true)
                .setPersisted(true)
                .setOverrideDeadline(6 * 3600_000L) // 最迟 6 小时后兜底执行一次
                .build()
            if (js.schedule(job) == JobScheduler.RESULT_SUCCESS) {
                AppLog.d(ctx, "idle", "已挂空闲任务：锁屏后补切换")
            } else {
                AppLog.d(ctx, "idle", "系统拒绝排空闲切换任务")
            }
        } catch (t: Throwable) {
            AppLog.d(ctx, "idle", "挂空闲任务失败", t)
        }
    }

    private fun cancelIdleSwitch(ctx: Context) {
        try {
            val js = ctx.getSystemService(Context.JOB_SCHEDULER_SERVICE) as? JobScheduler
            js?.cancel(IDLE_JOB_ID)
        } catch (t: Throwable) {
            // 取消失败不影响主流程
        }
    }

    /** 对外暴露：取消所有待执行的排期（暂停时用） */
    @Synchronized
    fun cancelAllPending(ctx: Context) {
        val prefs = Prefs(ctx)
        if (!prefs.autoSwitch) cancelPending(ctx, prefs)
    }

    /** 自动切换总开关 */
    @Synchronized
    fun setAuto(ctx: Context, enabled: Boolean) {
        val prefs = Prefs(ctx)
        prefs.autoSwitch = enabled
        if (enabled) {
            cancelIdleSwitch(ctx)
            val due = nextDueAt(prefs)
            prefs.nextAt = due
            armAt(ctx, due)
            AppLog.d(ctx, "sched", "恢复自动切换，下次 ${AppLog.time(due)}")
        } else {
            cancelPending(ctx, prefs)
            AppLog.d(ctx, "sched", "已暂停自动切换")
        }
    }

    /** 用户改了设置：取消旧兜底任务，重新算下一次 */
    @Synchronized
    fun reschedule(ctx: Context) {
        val prefs = Prefs(ctx)
        try {
            WorkManager.getInstance(ctx).cancelAllWorkByTag(TAG)
        } catch (t: Throwable) {
            AppLog.d(ctx, "sched", "取消兜底任务失败", t)
        }
        if (!prefs.autoSwitch) {
            cancelPending(ctx, prefs)
            return
        }
        cancelIdleSwitch(ctx)
        val due = nextDueAt(prefs)
        prefs.nextAt = due
        AppLog.d(ctx, "sched", "设置变更，重排到 ${AppLog.time(due)}")
        armAt(ctx, due)
    }

    /** App 启动 / 回到前台 / 开机时调用：该补的补，已排好的不重复写库省电 */
    suspend fun ensure(ctx: Context, forceRearm: Boolean = false) {
        if (ensureScheduled(ctx, forceRearm)) {
            withContext(Dispatchers.IO) { Switcher.run(ctx, "补跑") }
        }
    }

    /** 返回是否已到切换时间。释放调度锁后再交由 Switcher 执行。 */
    @Synchronized
    private fun ensureScheduled(ctx: Context, forceRearm: Boolean): Boolean {
        if (!legacyCleaned) {
            legacyCleaned = true
            runCatching { WorkManager.getInstance(ctx).cancelAllWorkByTag("bizhi_switch_chain") }
        }

        val prefs = Prefs(ctx)
        if (!prefs.autoSwitch) {
            if (prefs.nextAt > 0L || lastArmedAt > 0L) cancelPending(ctx, prefs)
            return false
        }
        val now = System.currentTimeMillis()
        val next = prefs.nextAt
        when {
            next <= 0L -> {
                val due = nextDueAt(prefs)
                prefs.nextAt = due
                armAt(ctx, due)
            }
            next <= now -> return true
            forceRearm || lastArmedAt != next -> armAt(ctx, next)
            else -> Unit // 已排好且未到点，跳过重复写 AlarmManager / WorkManager 省电
        }
        return false
    }

    /** 立刻排一个 N 秒后的闹钟，用来验证锁屏后能不能自己换 */
    @Synchronized
    fun testIn(ctx: Context, seconds: Int) {
        val prefs = Prefs(ctx)
        val ms = seconds * 1000L
        cancelIdleSwitch(ctx)
        prefs.nextAt = System.currentTimeMillis() + ms
        AppLog.d(ctx, "sched", "${seconds} 秒后测试一次")
        armAt(ctx, prefs.nextAt)
    }
}

/** WorkManager 兜底：闹钟没响时补一刀 */
class SwitchWorker(appContext: Context, params: WorkerParameters) : CoroutineWorker(appContext, params) {
    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        AppLog.d(applicationContext, "work", "兜底任务触发")
        try {
            Switcher.run(applicationContext, "兜底")
        } catch (t: Throwable) {
            AppLog.d(applicationContext, "work", "兜底任务异常", t)
            Scheduler.afterSwitch(applicationContext)
        }
        Result.success()
    }
}

// 返回实际排程模式，壁纸轮换据此决定后台兜底任务的延迟。
internal fun setIdleAlarmWithFallback(alarm: AlarmManager, type: Int, at: Long, pending: PendingIntent): Boolean {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S || alarm.canScheduleExactAlarms()) {
        try {
            alarm.setExactAndAllowWhileIdle(type, at, pending)
            return true
        } catch (_: RuntimeException) {
            // 精确闹钟权限可能在查询后撤回。
        }
    }
    alarm.setAndAllowWhileIdle(type, at, pending)
    return false
}
