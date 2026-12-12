package com.pad8.wallpaper

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.content.Context
import android.content.Intent
import android.text.SpannableString
import android.text.Spanned
import android.text.style.RelativeSizeSpan
import android.widget.RemoteViews
import androidx.compose.material3.ColorScheme
import androidx.compose.ui.graphics.toArgb
import org.json.JSONObject
import java.time.LocalDate
import java.time.format.DateTimeFormatter

internal data class CountdownConfig(
    val eventId: String?,
    val title: String,
    val date: LocalDate
) {
    fun resolve(items: List<CalendarItem>, today: LocalDate): CountdownTarget? {
        val id = eventId ?: return CountdownTarget(title, date)
        val item = items.firstOrNull { it.id == id } ?: return null
        val upcoming = if (item.annual) CalendarOccurrences.nextOnOrAfter(item, today) else null
        return CountdownTarget(item.title, upcoming ?: item.date, item.kind)
    }
}

internal data class CountdownTarget(val title: String, val date: LocalDate, val kind: CalendarKind = CalendarKind.EVENT) {
    fun daysFrom(today: LocalDate): Long = date.toEpochDay() - today.toEpochDay()
    fun displayTitle(showSpecial: Boolean, showDates: Boolean): String = when (kind) {
        CalendarKind.SPECIAL_EVENT -> if (showSpecial) "${kind.label} · $title" else title
        CalendarKind.SPECIAL_DATE -> if (showDates) "${kind.label} · $title" else title
        CalendarKind.EVENT -> title
    }
}

internal class CountdownPrefs(ctx: Context) {
    private val prefs = ctx.applicationContext.getSharedPreferences("calendar_countdown_widgets", Context.MODE_PRIVATE)

    fun load(id: Int): CountdownConfig? = prefs.getString(id.toString(), null)?.let { raw ->
        runCatching {
            val obj = JSONObject(raw)
            val day = LocalDate.ofEpochDay(obj.getLong("date"))
            if (day.year !in CalendarDates.supportedYears) return@runCatching null
            CountdownConfig(obj.optString("event").takeIf { it.isNotEmpty() }, obj.getString("title"), day)
        }.getOrNull()
    }

    fun save(id: Int, config: CountdownConfig): Boolean {
        val obj = JSONObject().put("event", config.eventId.orEmpty()).put("title", config.title)
            .put("date", config.date.toEpochDay())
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
        background: Int,
        action: CalendarWidgetTapAction,
        type: CalendarWidgetType,
        dayLabels: (LocalDate) -> CalendarDayLabels,
        showSpecial: Boolean,
        showDates: Boolean
    ) {
        val prefs = CountdownPrefs(ctx)
        ids.forEach { id ->
            val config = prefs.load(id)
            val target = config?.resolve(items, today)
            val views = RemoteViews(ctx.packageName, type.layout)
            views.calendarBackground(background)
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
                views.setOnClickPendingIntent(R.id.countdown_date, configure)
                views.setContentDescription(R.id.countdown_date, "设置倒计时")
            } else {
                val daysText = countdownText(target.daysFrom(today))
                val labels = dayLabels(target.date)
                val caption = listOfNotNull(labels.lunar?.label(), labels.holidayCaption).joinToString(" · ")
                val dateText = target.date.format(dateFormat)
                val tap = CalendarLinks.widgetTap(ctx, target.date, action)
                val title = target.displayTitle(showSpecial, showDates)
                views.setTextViewText(R.id.countdown_title, title)
                views.setTextViewText(R.id.countdown_days, daysText)
                views.setTextViewText(R.id.countdown_date, if (caption.isEmpty()) dateText else "$dateText\n$caption")
                views.setContentDescription(R.id.countdown_date,
                    listOf(dateText, labels.detail()).filter { it.isNotEmpty() }.joinToString(" · "))
                views.setContentDescription(R.id.countdown_days, daysText)
                views.setContentDescription(R.id.countdown_title, "$title，更改倒计时")
                views.setOnClickPendingIntent(R.id.countdown_title, configure)
                views.setOnClickPendingIntent(R.id.countdown_date, tap)
                views.setOnClickPendingIntent(R.id.countdown_card, tap)
            }
            manager.updateAppWidget(id, views)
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
}
