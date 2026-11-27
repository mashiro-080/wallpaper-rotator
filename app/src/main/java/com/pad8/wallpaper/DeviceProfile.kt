package com.pad8.wallpaper

import android.content.Context
import android.content.res.Configuration

/** 设备形态：手机 / 平板 */
enum class FormFactor { PHONE, TABLET }

/**
 * 判定规则：
 * - 自动：smallestScreenWidthDp >= 600 视为平板（横竖屏都成立），否则手机
 * - 手动覆盖：设置里可以强制指定，防止小平板/折叠屏被误判
 */
object DeviceProfile {

    fun detect(ctx: Context, override: String): FormFactor = when (override) {
        "tablet" -> FormFactor.TABLET
        "phone" -> FormFactor.PHONE
        else -> {
            val sw = ctx.resources.configuration.smallestScreenWidthDp
            if (sw >= 600) FormFactor.TABLET else FormFactor.PHONE
        }
    }

    fun detect(ctx: Context): FormFactor = detect(ctx, Prefs(ctx).aspectOverride)

    /** 当前窗口宽度（dp），用于界面断点 */
    fun widthDp(ctx: Context): Int {
        val cfg: Configuration = ctx.resources.configuration
        return cfg.screenWidthDp
    }
}
