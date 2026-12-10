package com.pad8.wallpaper

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

internal data class CalendarTodo(val occurrence: CalendarOccurrence, val done: Boolean) {
    val key = "${occurrence.date.toEpochDay()}:${occurrence.item.id}"
    val title get() = occurrence.item.title
    val subtitle get() = "${occurrence.item.kind.label} · ${occurrence.item.minute?.let(::formatCalendarMinute) ?: "全天"}"

    fun asRow(): TodoItem = TodoItem(id = key, title = title, done = done, createdAt = 0)
}

internal object CalendarTodos {
    private val changed = MutableStateFlow(0L)
    val revision = changed.asStateFlow()
    private val longDate = DateTimeFormatter.ofPattern("M 月 d 日", Locale.CHINA)
    private val shortDate = DateTimeFormatter.ofPattern("M/d", Locale.CHINA)

    fun heading(day: LocalDate, compact: Boolean = false): String =
        "今日行程 · ${day.format(if (compact) shortDate else longDate)}"

    fun today(items: List<CalendarItem>, day: LocalDate, completed: Set<String>): List<CalendarTodo> =
        CalendarOccurrences.between(items, day, day).map {
            CalendarTodo(it, it.item.id in completed)
        }

    @Synchronized
    fun load(ctx: Context, day: LocalDate): List<CalendarTodo> {
        val prefs = ctx.applicationContext.getSharedPreferences("calendar_todo_completion", Context.MODE_PRIVATE)
        val completed = prefs.getStringSet(day.toEpochDay().toString(), emptySet()).orEmpty()
        return today(CalendarRepo.get(ctx).load().orEmpty(), day, completed)
    }

    @Synchronized
    fun toggle(ctx: Context, key: String): Boolean {
        val day = LocalDate.now()
        val target = load(ctx, day).firstOrNull { it.key == key } ?: return false
        val prefs = ctx.applicationContext.getSharedPreferences("calendar_todo_completion", Context.MODE_PRIVATE)
        val dateKey = day.toEpochDay().toString()
        val id = target.occurrence.item.id
        val completed = prefs.getStringSet(dateKey, emptySet()).orEmpty()
        val next = if (target.done) completed - id else completed + id
        val edit = prefs.edit().putStringSet(dateKey, next)
        val epoch = day.toEpochDay()
        prefs.all.keys.forEach { stored ->
            val saved = stored.toLongOrNull()
            if (saved != null && saved !in (epoch - 7)..(epoch + 7)) edit.remove(stored)
        }
        if (!edit.commit()) return false
        changed.value++
        TodoWidgetCore.scheduleFastRefresh(ctx)
        return true
    }
}
