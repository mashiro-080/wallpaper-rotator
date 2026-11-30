package com.pad8.wallpaper

import android.app.job.JobParameters
import android.app.job.JobService
import android.os.SystemClock

/**
 * 设备空闲（屏幕熄灭 + 静止）时才执行切换的任务。
 * 用途：定时到点但用户正在用手机时，不硬写壁纸，而是挂这个任务，
 * 等他锁屏、设备进入空闲后立刻换掉——既不打扰使用，也不用等到第二天。
 */
class IdleSwitchJobService : JobService() {

    override fun onStartJob(params: JobParameters): Boolean {
        val app = applicationContext
        AppLog.d(app, "idle", "设备进入空闲，开始补切换")
        AppExecutors.bg.execute {
            try {
                Switcher.run(app, "空闲任务")
            } catch (t: Throwable) {
                AppLog.d(app, "idle", "空闲切换失败", t)
            } finally {
                jobFinished(params, false)
            }
        }
        return true
    }

    override fun onStopJob(params: JobParameters): Boolean {
        AppLog.d(applicationContext, "idle", "空闲任务被中断")
        return false
    }
}
