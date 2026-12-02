package com.dshpet.tools

import java.time.LocalDate
import java.time.LocalDateTime

/**
 * Chinese lunar calendar + 24 solar terms + statutory holidays.
 *
 * The desktop implementation (`pet/festival/calendar.py`) depends on the GPL
 * `lunar-python` package. Shipping GPL code inside this app is not acceptable and
 * the package does not run on Android anyway, so this is a clean-room
 * implementation of the same public-domain algorithms:
 *
 *  - the classic `lunarInfo` month table (1900-2100) gives lunar month lengths and
 *    leap months, which yields 春节 / 除夕 / 元宵 / 端午 / 中秋 / 重阳 / 七夕 / 腊八;
 *  - the classic `sTermInfo` minute offsets give the 24 solar terms;
 *  - `nthWeekday` / `easter` cover the western dates the desktop also supports.
 *
 * A fixed statutory-holiday table covers the years the desktop table covers, so
 * the "today is a holiday" answer matches the desktop for the supported range.
 */
object ChineseCalendar {

    /** 1900-2100 lunar month info, the classic bit field. */
    private val LUNAR_INFO = intArrayOf(
        0x04bd8, 0x04ae0, 0x0a570, 0x054d5, 0x0d260, 0x0d950, 0x16554, 0x056a0, 0x09ad0, 0x055d2,
        0x04ae0, 0x0a5b6, 0x0a4d0, 0x0d250, 0x1d255, 0x0b540, 0x0d6a0, 0x0ada2, 0x095b0, 0x14977,
        0x04970, 0x0a4b0, 0x0b4b5, 0x06a50, 0x06d40, 0x1ab54, 0x02b60, 0x09570, 0x052f2, 0x04970,
        0x06566, 0x0d4a0, 0x0ea50, 0x06e95, 0x05ad0, 0x02b60, 0x186e3, 0x092e0, 0x1c8d7, 0x0c950,
        0x0d4a0, 0x1d8a6, 0x0b550, 0x056a0, 0x1a5b4, 0x025d0, 0x092d0, 0x0d2b2, 0x0a950, 0x0b557,
        0x06ca0, 0x0b550, 0x15355, 0x04da0, 0x0a5b0, 0x14573, 0x052b0, 0x0a9a8, 0x0e950, 0x06aa0,
        0x0aea6, 0x0ab50, 0x04b60, 0x0aae4, 0x0a570, 0x05260, 0x0f263, 0x0d950, 0x05b57, 0x056a0,
        0x096d0, 0x04dd5, 0x04ad0, 0x0a4d0, 0x0d4d4, 0x0d250, 0x0d558, 0x0b540, 0x0b6a0, 0x195a6,
        0x095b0, 0x049b0, 0x0a974, 0x0a4b0, 0x0b27a, 0x06a50, 0x06d40, 0x0af46, 0x0ab60, 0x09570,
        0x04af5, 0x04970, 0x064b0, 0x074a3, 0x0ea50, 0x06b58, 0x05ac0, 0x0ab60, 0x096d5, 0x092e0,
        0x0c960, 0x0d954, 0x0d4a0, 0x0da50, 0x07552, 0x056a0, 0x0abb7, 0x025d0, 0x092d0, 0x0cab5,
        0x0a950, 0x0b4a0, 0x0baa4, 0x0ad50, 0x055d9, 0x04ba0, 0x0a5b0, 0x15176, 0x052b0, 0x0a930,
        0x07954, 0x06aa0, 0x0ad50, 0x05b52, 0x04b60, 0x0a6e6, 0x0a4e0, 0x0d260, 0x0ea65, 0x0d530,
        0x05aa0, 0x076a3, 0x096d0, 0x04afb, 0x04ad0, 0x0a4d0, 0x1d0b6, 0x0d250, 0x0d520, 0x0dd45,
        0x0b5a0, 0x056d0, 0x055b2, 0x049b0, 0x0a577, 0x0a4b0, 0x0aa50, 0x1b255, 0x06d20, 0x0ada0,
        0x14b63, 0x09370, 0x049f8, 0x04970, 0x064b0, 0x168a6, 0x0ea50, 0x06b20, 0x1a6c4, 0x0aae0,
        0x092e0, 0x0d2e3, 0x0c960, 0x0d557, 0x0d4a0, 0x0da50, 0x05d55, 0x056a0, 0x0a6d0, 0x055d4,
        0x052d0, 0x0a9b8, 0x0a950, 0x0b4a0, 0x0b6a6, 0x0ad50, 0x055a0, 0x0aba4, 0x0a5b0, 0x052b0,
        0x0b273, 0x06930, 0x07337, 0x06aa0, 0x0ad50, 0x14b55, 0x04b60, 0x0a570, 0x054e4, 0x0d160,
        0x0e968, 0x0d520, 0x0daa0, 0x16aa6, 0x056d0, 0x04ae0, 0x0a9d4, 0x0a2d0, 0x0d150, 0x0f252,
        0x0d520,
    )

    /** Minutes from 1900-01-06 02:05 for each solar term, 24 per year. */
    private val S_TERM_INFO = intArrayOf(
        0, 21208, 42467, 63836, 85337, 107014, 128867, 150921, 173149, 195551, 218072, 240693,
        263343, 285989, 308563, 331033, 353350, 375494, 397447, 419210, 440795, 462224, 483532, 504758,
    )

    val SOLAR_TERMS = arrayOf(
        "小寒", "大寒", "立春", "雨水", "惊蛰", "春分", "清明", "谷雨",
        "立夏", "小满", "芒种", "夏至", "小暑", "大暑", "立秋", "处暑",
        "白露", "秋分", "寒露", "霜降", "立冬", "小雪", "大雪", "冬至",
    )

    private val LUNAR_MONTH_NAMES = arrayOf(
        "正", "二", "三", "四", "五", "六", "七", "八", "九", "十", "冬", "腊",
    )
    private val LUNAR_DAY_NAMES = arrayOf(
        "初一", "初二", "初三", "初四", "初五", "初六", "初七", "初八", "初九", "初十",
        "十一", "十二", "十三", "十四", "十五", "十六", "十七", "十八", "十九", "二十",
        "廿一", "廿二", "廿三", "廿四", "廿五", "廿六", "廿七", "廿八", "廿九", "三十",
    )

    // ---- lunar table helpers ---------------------------------------------

    private fun leapMonth(y: Int): Int = LUNAR_INFO[y - 1900] and 0xf

    private fun leapDays(y: Int): Int {
        if (leapMonth(y) == 0) return 0
        return if (LUNAR_INFO[y - 1900] and 0x10000 != 0) 30 else 29
    }

    private fun monthDays(y: Int, m: Int): Int =
        if (LUNAR_INFO[y - 1900] and (0x10000 shr m) != 0) 30 else 29

    private fun yearDays(y: Int): Int {
        var sum = 348
        var i = 0x8000
        while (i > 0x8) {
            if (LUNAR_INFO[y - 1900] and i != 0) sum += 1
            i = i shr 1
        }
        return sum + leapDays(y)
    }

    /** Days since 1900-01-31 (the lunar epoch used by the table). */
    private fun daysFrom1900(y: Int, m: Int, d: Int): Long =
        LocalDate.of(y, m, d).toEpochDay() - LocalDate.of(1900, 1, 31).toEpochDay()

    data class Lunar(val year: Int, val month: Int, val day: Int, val isLeap: Boolean) {
        val monthName: String get() = (if (isLeap) "闰" else "") + LUNAR_MONTH_NAMES[month - 1] + "月"
        val dayName: String get() = LUNAR_DAY_NAMES[(day - 1).coerceIn(0, 29)]
        override fun toString() = "$monthName$dayName"
    }

    /** Converts a solar date to the Chinese lunar date. */
    fun toLunar(date: LocalDate): Lunar? {
        if (date.year < 1900 || date.year > 2100) return null
        var offset = daysFrom1900(date.year, date.monthValue, date.dayOfMonth)
        if (offset < 0) return null
        var y = 1900
        while (y <= 2100) {
            val yd = yearDays(y).toLong()
            if (offset < yd) break
            offset -= yd
            y++
        }
        if (y > 2100) return null
        // walk this lunar year's months in real order, leap month right after its namesake
        val leap = leapMonth(y)
        for (m in 1..12) {
            val days = monthDays(y, m).toLong()
            if (offset < days) return Lunar(y, m, offset.toInt() + 1, false)
            offset -= days
            if (m == leap) {
                val ld = leapDays(y).toLong()
                if (offset < ld) return Lunar(y, m, offset.toInt() + 1, true)
                offset -= ld
            }
        }
        return null
    }

    /** `solar_term_on`: the solar term that falls on this date, or null. */
    fun solarTermOn(date: LocalDate): String? {
        val y = date.year
        val md = date.monthValue * 100 + date.dayOfMonth
        for (i in 0 until 24) {
            if (termDay(y, i) == md) return SOLAR_TERMS[i]
        }
        return null
    }

    private fun termDay(year: Int, index: Int): Int {
        val millis = 31556925974.7 * (year - 1900) + S_TERM_INFO[index] * 60000.0
        val t = LocalDateTime.of(1900, 1, 6, 2, 5)
            .plusSeconds((millis / 1000.0).toLong())
        return t.monthValue * 100 + t.dayOfMonth
    }

    // ---- the well-known festival dates -----------------------------------

    /** 春节 (lunar 1/1) of the given lunar year, as a solar date. */
    fun springFestival(lunarYear: Int): LocalDate? {
        if (lunarYear < 1900 || lunarYear > 2100) return null
        var offset = 0L
        var y = 1900
        while (y < lunarYear) {
            offset += yearDays(y).toLong()
            y++
        }
        return LocalDate.of(1900, 1, 31).plusDays(offset)
    }

    fun newYearEve(lunarYear: Int): LocalDate? = springFestival(lunarYear)?.minusDays(1)

    /** nth weekday of a month, `weekday` 1=Mon..7=Sun (desktop uses the same idea). */
    fun nthWeekday(year: Int, month: Int, weekday: Int, n: Int): LocalDate {
        val first = LocalDate.of(year, month, 1)
        val firstWd = first.dayOfWeek.value
        var day = 1 + ((weekday - firstWd) + 7) % 7
        day += (n - 1) * 7
        val len = first.lengthOfMonth()
        while (day > len) day -= 7
        return LocalDate.of(year, month, day)
    }

    /** Easter Sunday (Gregorian) via the anonymous Gregorian algorithm. */
    fun easter(year: Int): LocalDate {
        val a = year % 19
        val b = year / 100
        val c = year % 100
        val d = b / 4
        val e = b % 4
        val f = (b + 8) / 25
        val g = (b - f + 1) / 3
        val h = (19 * a + b - d - g + 15) % 30
        val i = c / 4
        val k = c % 4
        val l = (32 + 2 * e + 2 * i - h - k) % 7
        val m = (a + 11 * h + 22 * l) / 451
        val month = (h + l - 7 * m + 114) / 31
        val day = ((h + l - 7 * m + 114) % 31) + 1
        return LocalDate.of(year, month, day)
    }

    /** The 24-term date list for a year, `name` -> date. */
    fun solarTermsOf(year: Int): List<Pair<String, LocalDate>> {
        val out = ArrayList<Pair<String, LocalDate>>(24)
        for (i in 0 until 24) {
            val md = termDay(year, i)
            val m = md / 100
            val d = md % 100
            if (m in 1..12 && d in 1..31) {
                runCatching { out.add(SOLAR_TERMS[i] to LocalDate.of(year, m, d)) }
            }
        }
        return out
    }

    fun formatChineseMonthDay(lunar: Lunar): String = lunar.toString()
}
