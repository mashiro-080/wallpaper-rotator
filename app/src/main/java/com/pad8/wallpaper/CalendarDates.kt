package com.pad8.wallpaper

import android.icu.util.Calendar
import android.icu.util.ChineseCalendar
import android.icu.util.TimeZone
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId

internal data class LunarDay(val year: Int, val month: Int, val day: Int, val leap: Boolean) {
    fun monthLabel(): String = (if (leap) "闰" else "") + MONTHS[month - 1] + "月"
    fun dayLabel(): String = DAYS[day - 1]
    fun label(): String = monthLabel() + dayLabel()

    companion object {
        private val MONTHS = listOf("正","二","三","四","五","六","七","八","九","十","冬","腊")
        private val DAYS = "初一 初二 初三 初四 初五 初六 初七 初八 初九 初十 十一 十二 十三 十四 十五 十六 十七 十八 十九 二十 廿一 廿二 廿三 廿四 廿五 廿六 廿七 廿八 廿九 三十".split(" ")
    }
}

internal data class CalendarDayLabels(val lunar: LunarDay?, val holiday: CalendarHoliday?) {
    val badge: String
        get() = when {
            holiday?.work == true -> "班"
            holiday?.rest == true -> "休"
            else -> ""
        }

    val holidayCaption: String?
        get() = listOfNotNull(holiday?.name, badge.takeIf { it.isNotEmpty() })
            .joinToString(" ").takeIf { it.isNotEmpty() }

    val cellCaption: String?
        get() = holiday?.name ?: lunar?.let { if (it.day == 1) it.monthLabel() else it.dayLabel() }

    fun detail(): String = listOfNotNull(
        lunar?.label(),
        holiday?.name,
        "调休上班".takeIf { holiday?.work == true },
        "休息".takeIf { holiday?.rest == true }
    ).joinToString(" · ")
}

internal object CalendarDates {
    fun labels(date: LocalDate, showLunar: Boolean, showHolidays: Boolean): CalendarDayLabels {
        val lunar = if (showLunar || showHolidays) lunar(date) else null
        return CalendarDayLabels(
            lunar?.takeIf { showLunar },
            lunar?.takeIf { showHolidays }?.let { CalendarHolidays.on(date, it) }
        )
    }

    val supportedYears = 1901..2100
    private val lunarZone = ZoneId.of("Asia/Shanghai")
    private val chinese = ThreadLocal.withInitial { ChineseCalendar(TimeZone.getTimeZone(lunarZone.id)) }
    private val monthsByYear = buildMap {
        lunarMonthStarts.forEachIndexed { index, code -> put(lunarYear(code) * 100 + code % 100, index) }
    }

    private fun dateKey(date: LocalDate): Int = date.year * 1_000_000 + date.monthValue * 10_000 + date.dayOfMonth * 100
    private fun solar(code: Int): LocalDate = LocalDate.of(code / 1_000_000, code / 10_000 % 100, code / 100 % 100)
    private fun lunarYear(code: Int): Int = code / 1_000_000 -
        if (code / 10_000 % 100 <= 2 && code % 100 % 20 >= 10) 1 else 0

    private fun monthIndex(date: LocalDate): Int {
        val found = lunarMonthStarts.binarySearch(dateKey(date) + 99)
        return if (found >= 0) found else -found - 2
    }

    fun lunar(date: LocalDate): LunarDay {
        if (date.year > supportedYears.last) return systemLunar(date)
        val index = monthIndex(date)
        if (index < 0) return systemLunar(date)
        val code = lunarMonthStarts[index]
        return LunarDay(lunarYear(code), code % 100 % 20, (date.toEpochDay() - solar(code).toEpochDay()).toInt() + 1, code % 100 >= 20)
    }

    // 月历周格会跨到支持范围外的相邻几天，届时用系统换算显示。
    private fun systemLunar(date: LocalDate): LunarDay = with(checkNotNull(chinese.get())) {
        timeInMillis = date.atTime(12, 0).atZone(lunarZone).toInstant().toEpochMilli()
        LunarDay(get(Calendar.EXTENDED_YEAR) - 2637, get(Calendar.MONTH) + 1, get(Calendar.DAY_OF_MONTH), get(Calendar.IS_LEAP_MONTH) == 1)
    }

    fun lunarMonthStart(date: LocalDate): LocalDate = date.minusDays((lunar(date).day - 1).toLong())

    fun nextLunarMonth(start: LocalDate): LocalDate {
        val next = lunarMonthStarts.getOrNull(monthIndex(start) + 1)
        if (next != null && solar(next) > start) return solar(next)
        val day30 = start.plusDays(29)
        return if (systemLunar(day30).day == 1) day30 else day30.plusDays(1)
    }

    fun anniversary(year: Int, anchor: LocalDate, lunarAnchor: LunarDay?): LocalDate {
        if (lunarAnchor == null) {
            val month = YearMonth.of(year, anchor.month)
            return month.atDay(anchor.dayOfMonth.coerceAtMost(month.lengthOfMonth()))
        }
        val key = year * 100 + lunarAnchor.month
        val regular = monthsByYear.getValue(key)
        val index = if (lunarAnchor.leap) monthsByYear[key + 20] ?: regular else regular
        val start = solar(lunarMonthStarts[index])
        val length = nextLunarMonth(start).toEpochDay() - start.toEpochDay()
        return start.plusDays(minOf(lunarAnchor.day.toLong(), length) - 1)
    }

    fun weekStart(date: LocalDate): LocalDate = date.minusDays((date.dayOfWeek.value - 1).toLong())
    fun monthGrid(month: YearMonth): List<LocalDate> {
        val first = weekStart(month.atDay(1))
        val count = ((month.atEndOfMonth().toEpochDay() - first.toEpochDay()) / 7 + 1).toInt() * 7
        return List(count) { first.plusDays(it.toLong()) }
    }
}

internal data class CalendarHoliday(val name: String?, val rest: Boolean = false, val work: Boolean = false)

internal object CalendarHolidays {
    // 国办发明电〔2024〕12号、〔2025〕7号、〔2026〕10号。年份未收录时只显示节日名称。
    private val official = buildMap {
        fun rest(year: Int, startMonth: Int, startDay: Int, days: Int, title: String) {
            val start = LocalDate.of(year, startMonth, startDay)
            repeat(days) { put(start.plusDays(it.toLong()), CalendarHoliday(title, rest = true)) }
        }
        fun work(year: Int, vararg dates: Pair<Int, Int>) {
            dates.forEach { (month, day) -> put(LocalDate.of(year, month, day), CalendarHoliday(null, work = true)) }
        }
        rest(2025,1,1,1,"元旦"); rest(2025,1,28,8,"春节"); rest(2025,4,4,3,"清明")
        rest(2025,5,1,5,"劳动节"); rest(2025,5,31,3,"端午"); rest(2025,10,1,8,"国庆")
        work(2025,1 to 26,2 to 8,4 to 27,9 to 28,10 to 11)
        rest(2026,1,1,3,"元旦"); rest(2026,2,15,9,"春节"); rest(2026,4,4,3,"清明")
        rest(2026,5,1,5,"劳动节"); rest(2026,6,19,3,"端午"); rest(2026,9,25,3,"中秋")
        rest(2026,10,1,7,"国庆"); work(2026,1 to 4,2 to 14,2 to 28,5 to 9,9 to 20,10 to 10)
        rest(2027,1,1,3,"元旦"); rest(2027,2,5,9,"春节"); rest(2027,4,3,3,"清明")
        rest(2027,5,1,5,"劳动节"); rest(2027,6,9,1,"端午"); rest(2027,9,15,1,"中秋")
        rest(2027,10,1,7,"国庆"); work(2027,1 to 31,2 to 14,5 to 8,9 to 26,10 to 9)
    }
    private val firstHolidayDays = official.filter { (date, info) ->
        info.rest && official[date.minusDays(1)]?.name != info.name
    }.keys

    fun on(date: LocalDate, lunar: LunarDay): CalendarHoliday? {
        val fixed = when (date.monthValue to date.dayOfMonth) {
            1 to 1 -> "元旦"
            5 to 1 -> "劳动节"
            10 to 1 -> "国庆"
            else -> if (date.year in 2001..2099 && date.monthValue == 4 && date.dayOfMonth ==
                ((date.year % 100) * 0.2422 + 4.81).toInt() - (date.year % 100) / 4) "清明" else null
        }
        val traditional = if (!lunar.leap) when (lunar.month to lunar.day) {
            1 to 1 -> "春节"
            1 to 15 -> "元宵"
            5 to 5 -> "端午"
            7 to 7 -> "七夕"
            8 to 15 -> "中秋"
            9 to 9 -> "重阳"
            12 to 8 -> "腊八"
            else -> if (lunar.month == 12 && lunar.day >= 29 && CalendarDates.lunar(date.plusDays(1)).month == 1) "除夕" else null
        } else null
        val entry = official[date]
        val name = fixed ?: traditional ?: entry?.name?.takeIf { date in firstHolidayDays }
        return entry?.copy(name = name) ?: name?.let { CalendarHoliday(it) }
    }
}
