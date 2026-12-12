package com.pad8.wallpaper

import android.app.Application
import android.content.ComponentCallbacks2
import android.content.res.Configuration
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger

/** 全局共享有界后台线程池，避免各广播与服务反复新建裸线程造成调度抖动或 OOM */
object AppExecutors {
    private val seq = AtomicInteger(1)
    val bg: ExecutorService = Executors.newFixedThreadPool(2) { r ->
        Thread(r, "vt-bg-${seq.getAndIncrement()}").apply {
            isDaemon = true
            priority = Thread.NORM_PRIORITY - 1
        }
    }
}

/**
 * 应用全局生命周期入口：
 * 退至后台或系统内存吃紧时主动释放图片内存缓存，大幅压低后台 RSS，
 * 降低小米澎湃 OS 内存回收查杀概率，提升自动记账监听与定时壁纸保活稳定性。
 */
class VioletApp : Application() {

    override fun onCreate() {
        super.onCreate()
        runCatching { recoverLan(this) }.onFailure { AppLog.d(this, "lan", "恢复同步写入失败", it) }
        runCatching { BillScreenshotObserver.syncRegistration(this) }
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        CalendarWidgets.refreshSoon(this)
    }

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        if (level >= ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN) {
            runCatching { ThumbCache.evictAll() }
            runCatching { MemoThumbCache.evictAll() }
        }
        if (level >= ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW) {
            runCatching { TodoWidgetCore.trimMemoryCache() }
        }
    }

    override fun onLowMemory() {
        super.onLowMemory()
        runCatching { ThumbCache.evictAll() }
        runCatching { MemoThumbCache.evictAll() }
        runCatching { TodoWidgetCore.trimMemoryCache() }
    }
}
