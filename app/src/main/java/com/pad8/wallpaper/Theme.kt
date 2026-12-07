package com.pad8.wallpaper

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.core.graphics.ColorUtils
import android.content.Context

/** 一套主题色：key 存在设置里，name 显示在界面上 */
data class Accent(val key: String, val name: String, val seed: Color)

val ACCENTS = listOf(
    Accent("violet", "紫罗兰", Color(0xFF8B5CF6)),
    Accent("blue", "天蓝", Color(0xFF3B82F6)),
    Accent("teal", "湖青", Color(0xFF0EA5A4)),
    Accent("mint", "薄荷", Color(0xFF10B981)),
    Accent("lime", "青柠", Color(0xFF84CC16)),
    Accent("amber", "蜜黄", Color(0xFFF59E0B)),
    Accent("coral", "珊瑚", Color(0xFFF97316)),
    Accent("sakura", "樱花", Color(0xFFEC4899)),
    Accent("berry", "莓红", Color(0xFFEF4444)),
    Accent("slate", "石墨", Color(0xFF64748B))
)

fun accentOf(key: String?): Accent = ACCENTS.firstOrNull { it.key == key } ?: ACCENTS[0]

/** 外观：auto = 跟随系统，light = 浅色（白），dark = 深色（黑）；黑白两套参考 DSH 的配色 */
val APPEARANCES = listOf(
    "auto" to "跟随系统",
    "light" to "浅色",
    "dark" to "深色"
)

private fun Color.hsl(): Triple<Float, Float, Float> {
    val out = FloatArray(3)
    ColorUtils.colorToHSL(toArgb(), out)
    return Triple(out[0], out[1], out[2])
}

private fun tone(hue: Float, sat: Float, light: Float): Color {
    val argb = ColorUtils.HSLToColor(
        floatArrayOf(
            hue.coerceIn(0f, 360f),
            sat.coerceIn(0f, 1f),
            light.coerceIn(0f, 1f)
        )
    )
    return Color(argb)
}

private fun luminance(c: Color): Float =
    0.2126f * c.red + 0.7152f * c.green + 0.0722f * c.blue

/** 按「主题色 + 明暗」生成整套配色。黑白主题只是把中性色换成纯黑/纯白，强调色照旧生效。 */
fun buildScheme(accent: Accent, dark: Boolean, pure: Boolean): ColorScheme {
    val (hue, sat, _) = accent.seed.hsl()
    val onAccent = if (luminance(accent.seed) > 0.55f) Color(0xFF1B1B1F) else Color.White

    return if (!dark) {
        // 浅色：参考 DSH light 配色（底 #FFFFFF，层叠 #F9FAFB / #F5F6F7，描边 #E5E5E5）
        val bg = if (pure) Color(0xFFFFFFFF) else Color(0xFFFDFCFE)
        val surface = Color(0xFFFFFFFF)
        val cont = if (pure) Color(0xFFF5F6F7) else Color(0xFFF3F1F7)
        val contHigh = if (pure) Color(0xFFEBEEF2) else Color(0xFFECEAF2)
        val contLow = if (pure) Color(0xFFFAFAFB) else Color(0xFFF8F6FB)
        lightColorScheme(
            primary = accent.seed,
            onPrimary = onAccent,
            primaryContainer = tone(hue, (sat * 0.62f).coerceAtLeast(0.14f), 0.92f),
            onPrimaryContainer = tone(hue, sat * 0.8f, 0.22f),
            secondary = tone(hue, sat * 0.35f, 0.42f),
            onSecondary = Color.White,
            secondaryContainer = tone(hue, (sat * 0.45f).coerceAtLeast(0.12f), 0.90f),
            onSecondaryContainer = tone(hue, sat * 0.7f, 0.20f),
            background = bg,
            onBackground = if (pure) Color(0xFF0F1115) else Color(0xFF1B1B1F),
            surface = surface,
            onSurface = if (pure) Color(0xFF0F1115) else Color(0xFF1B1B1F),
            surfaceVariant = contHigh,
            onSurfaceVariant = if (pure) Color(0xFF61666B) else Color(0xFF47464F),
            surfaceContainerLowest = Color.White,
            surfaceContainerLow = contLow,
            surfaceContainer = cont,
            surfaceContainerHigh = contHigh,
            surfaceContainerHighest = if (pure) Color(0xFFE9ECF2) else tone(hue, 0.06f, 0.92f),
            outline = if (pure) Color(0xFFA2A4A6) else Color(0xFF77767F),
            outlineVariant = if (pure) Color(0xFFE5E5E5) else Color(0xFFCAC9D2),
            error = Color(0xFFB3261E),
            onError = Color.White
        )
    } else {
        // 深色：参考 DSH dark 配色（底 #151517，层叠 #1B1B1C / #232324，文字 #F5F5F5）
        val bg = if (pure) Color(0xFF151517) else Color(0xFF141218)
        val surface = if (pure) Color(0xFF151517) else Color(0xFF17151B)
        val cont = if (pure) Color(0xFF232324) else Color(0xFF211F26)
        val contHigh = if (pure) Color(0xFF2C2C2E) else Color(0xFF2B2930)
        val contLow = if (pure) Color(0xFF1B1B1C) else Color(0xFF1B191F)
        darkColorScheme(
            primary = tone(hue, (sat * 0.78f).coerceAtLeast(0.2f), 0.76f),
            onPrimary = tone(hue, sat * 0.5f, 0.14f),
            primaryContainer = tone(hue, sat * 0.45f, if (pure) 0.20f else 0.30f),
            onPrimaryContainer = tone(hue, sat * 0.5f, 0.92f),
            secondary = tone(hue, sat * 0.45f, 0.72f),
            onSecondary = tone(hue, sat * 0.4f, 0.16f),
            secondaryContainer = tone(hue, sat * 0.35f, if (pure) 0.18f else 0.28f),
            onSecondaryContainer = tone(hue, sat * 0.4f, 0.90f),
            background = bg,
            onBackground = if (pure) Color(0xFFF5F5F5) else Color(0xFFF2F1F5),
            surface = surface,
            onSurface = if (pure) Color(0xFFF5F5F5) else Color(0xFFF2F1F5),
            surfaceVariant = contHigh,
            onSurfaceVariant = if (pure) Color(0xFFA2A4A6) else Color(0xFFC7C5CE),
            surfaceContainerLowest = if (pure) Color(0xFF0F1115) else Color(0xFF0F0E12),
            surfaceContainerLow = contLow,
            surfaceContainer = cont,
            surfaceContainerHigh = contHigh,
            surfaceContainerHighest = if (pure) Color(0xFF353638) else tone(hue, 0.05f, 0.32f),
            outline = if (pure) Color(0xFF61666B) else Color(0xFF928F99),
            outlineVariant = if (pure) Color(0xFF2C2C2E) else Color(0xFF47454E),
            error = Color(0xFFF2B8B5),
            onError = Color(0xFF601410)
        )
    }
}

@Composable
fun BiZhiTheme(
    accentKey: String,
    appearance: String,
    content: @Composable () -> Unit
) {
    val systemDark = isSystemInDarkTheme()
    val dark = when (appearance) {
        "light" -> false
        "dark" -> true
        else -> systemDark
    }
    val pure = appearance == "light" || appearance == "dark"
    MaterialTheme(
        colorScheme = buildScheme(accentOf(accentKey), dark, pure),
        content = content
    )
}

/** 主题状态放在这里，改一下就整棵树重组；同时写回设置 */
object ThemeHolder {
    var accentKey by mutableStateOf("violet")
    var appearance by mutableStateOf("auto")

    fun load(ctx: Context) {
        val p = Prefs(ctx)
        accentKey = p.themeAccent
        appearance = p.themeAppearance
        // 首次进入时，把当前颜色登记成「跟随系统」模式的颜色
        if (appearance == "auto") p.autoAccent = p.themeAccent
    }

    /** 用户手动选色；只有当前是「跟随系统」时才记成该模式的颜色 */
    fun setAccent(ctx: Context, key: String, remember: Boolean = true) {
        accentKey = key
        val p = Prefs(ctx)
        p.themeAccent = key
        if (remember && appearance == "auto") p.autoAccent = key
        CalendarWidgets.refreshSoon(ctx)
    }

    /**
     * 切外观：
     * - 浅色 / 深色 → 强制用石墨色，但不覆盖「跟随系统」记住的颜色
     * - 跟随系统   → 恢复那个模式下上次用的强调色
     */
    fun setAppearance(ctx: Context, value: String) {
        val p = Prefs(ctx)
        p.themeAppearance = value
        appearance = value
        when (value) {
            "auto" -> setAccent(ctx, p.autoAccent, remember = false)
            else -> setAccent(ctx, "slate", remember = false)
        }
    }
}
