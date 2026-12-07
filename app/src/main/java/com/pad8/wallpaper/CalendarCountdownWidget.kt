package com.pad8.wallpaper

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.text.SpannableString
import android.text.Spanned
import android.text.style.RelativeSizeSpan
import android.widget.RemoteViews
import androidx.compose.material3.ColorScheme
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.toArgb
import org.json.JSONObject
import java.time.LocalDate
import java.time.format.DateTimeFormatter

internal enum class CountdownBackground(val label: String) {
    GRADIENT("主题浅渐变"), FROSTED("半透明磨砂")
}

internal data class CountdownConfig(
    val eventId: String?,
    val title: String,
    val date: LocalDate,
    val background: CountdownBackground
) {
    fun resolve(items: List<CalendarItem>, today: LocalDate): CountdownTarget? {
        val id = eventId ?: return CountdownTarget(title, date)
        val item = items.firstOrNull { it.id == id } ?: return null
        val upcoming = if (item.annual) CalendarOccurrences.nextOnOrAfter(item, today) else null
        return CountdownTarget(item.title, upcoming ?: item.date)
    }
}

internal data class CountdownTarget(val title: String, val date: LocalDate) {
    fun daysFrom(today: LocalDate): Long = date.toEpochDay() - today.toEpochDay()
}

internal class CountdownPrefs(ctx: Context) {
    private val prefs = ctx.applicationContext.getSharedPreferences("calendar_countdown_widgets", Context.MODE_PRIVATE)

    fun load(id: Int): CountdownConfig? = prefs.getString(id.toString(), null)?.let { raw ->
        runCatching {
            val obj = JSONObject(raw)
            val day = LocalDate.ofEpochDay(obj.getLong("date"))
            if (day.year !in CalendarDates.supportedYears) return@runCatching null
            CountdownConfig(obj.optString("event").takeIf { it.isNotEmpty() }, obj.getString("title"), day,
                CountdownBackground.entries.firstOrNull { it.name == obj.optString("background") } ?: CountdownBackground.GRADIENT)
        }.getOrNull()
    }

    fun save(id: Int, config: CountdownConfig): Boolean {
        val obj = JSONObject().put("event", config.eventId.orEmpty()).put("title", config.title)
            .put("date", config.date.toEpochDay()).put("background", config.background.name)
        return prefs.edit().putString(id.toString(), obj.toString()).commit()
    }

    fun delete(ids: IntArray) {
        val edit = prefs.edit()
        ids.forEach { edit.remove(it.toString()) }
        edit.apply()
    }

    fun restore(old: IntArray, new: IntArray) {
        val saved = old.zip(new).mapNotNull { (previous, next) ->
            prefs.getString(previous.toString(), null)?.let { next to it }
        }
        val edit = prefs.edit()
        old.forEach { edit.remove(it.toString()) }
        saved.forEach { (id, raw) -> edit.putString(id.toString(), raw) }
        edit.apply()
    }
}

internal object CalendarCountdownWidget {
    private val dateFormat = DateTimeFormatter.ofPattern("yyyy 年 M 月 d 日")

    fun update(
        ctx: Context,
        manager: AppWidgetManager,
        ids: IntArray,
        items: List<CalendarItem>,
        today: LocalDate,
        colors: ColorScheme,
        dark: Boolean
    ) {
        val prefs = CountdownPrefs(ctx)
        val backgrounds = mutableMapOf<CountdownBackground, Bitmap>()
        try {
            ids.forEach { id ->
                val config = prefs.load(id)
                val target = config?.resolve(items, today)
                val theme = config?.background ?: CountdownBackground.GRADIENT
                val backdrop = backgrounds.getOrPut(theme) { paint(ctx, theme, colors, dark) }
                val views = RemoteViews(ctx.packageName, R.layout.calendar_widget_countdown)
                views.setImageViewBitmap(R.id.countdown_backdrop, backdrop)
                views.setTextColor(R.id.countdown_title, colors.onSurface.toArgb())
                views.setTextColor(R.id.countdown_days, colors.onPrimaryContainer.toArgb())
                views.setTextColor(R.id.countdown_date, colors.onSurfaceVariant.toArgb())

                val configure = PendingIntent.getActivity(
                    ctx, id, Intent(ctx, CountdownConfigActivity::class.java)
                        .setAction(AppWidgetManager.ACTION_APPWIDGET_CONFIGURE)
                        .putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                )
                if (target == null) {
                    views.setTextViewText(R.id.countdown_title, if (config == null) "设置倒计时" else "日历事项不可用")
                    views.setTextViewText(R.id.countdown_days, "")
                    views.setTextViewText(R.id.countdown_date, "点此选择日期")
                    views.setOnClickPendingIntent(R.id.countdown_card, configure)
                } else {
                    val remaining = target.daysFrom(today)
                    views.setTextViewText(R.id.countdown_title, target.title)
                    views.setTextViewText(R.id.countdown_days, countdownText(remaining))
                    views.setTextViewText(R.id.countdown_date, target.date.format(dateFormat))
                    views.setContentDescription(R.id.countdown_card, "${target.title}，${countdownText(remaining)}，${target.date.format(dateFormat)}")
                    views.setOnClickPendingIntent(R.id.countdown_card, CalendarLinks.pending(ctx, target.date))
                }
                views.setOnClickPendingIntent(R.id.countdown_date, configure)
                views.setContentDescription(R.id.countdown_date, "更改倒计时")
                manager.updateAppWidget(id, views)
            }
        } finally {
            backgrounds.values.forEach { it.recycle() }
        }
    }

    private fun countdownText(days: Long): CharSequence {
        if (days == 0L) return SpannableString("就是今天").apply {
            setSpan(RelativeSizeSpan(0.62f), 0, length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        }
        val label = if (days > 0) "还剩" else "已过"
        return SpannableString("$label\n${kotlin.math.abs(days)} 天").apply {
            setSpan(RelativeSizeSpan(0.39f), 0, label.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            setSpan(RelativeSizeSpan(0.42f), length - 1, length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        }
    }

    private fun paint(ctx: Context, style: CountdownBackground, colors: ColorScheme, dark: Boolean): Bitmap {
        val size = 224
        val radiusDp = ctx.resources.getDimension(R.dimen.widget_corner_radius) / ctx.resources.displayMetrics.density
        val radius = (radiusDp * size / 136f).coerceAtMost(size * 0.22f)
        val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        val rect = RectF(1f, 1f, size - 1f, size - 1f)
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        if (style == CountdownBackground.GRADIENT) {
            val tint = lerp(colors.surface, colors.primaryContainer, if (dark) 0.45f else 0.82f)
            p.shader = LinearGradient(0f, 0f, 0f, size.toFloat(),
                colors.surface.toArgb(), tint.toArgb(), Shader.TileMode.CLAMP)
        } else {
            p.color = todoWidgetFrostedFill(lightText = dark, alpha = if (dark) 198 else 185)
        }
        canvas.drawRoundRect(rect, radius, radius, p)
        p.shader = null
        p.style = Paint.Style.STROKE
        p.strokeWidth = 1.6f
        p.color = if (style == CountdownBackground.FROSTED) todoWidgetFrostedBorder(lightText = dark)
            else colors.outlineVariant.toArgb()
        canvas.drawRoundRect(rect, radius, radius, p)
        return bmp
    }
}

class CalendarCountdownProvider : CalendarWidgetProvider() {
    override fun onDeleted(context: Context, appWidgetIds: IntArray) {
        CountdownPrefs(context).delete(appWidgetIds)
        CalendarWidgets.refreshSoon(context)
    }

    override fun onRestored(context: Context, oldWidgetIds: IntArray, newWidgetIds: IntArray) {
        CountdownPrefs(context).restore(oldWidgetIds, newWidgetIds)
    }
}
