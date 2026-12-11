package com.goodybox.mobile.lunar

import java.time.DateTimeException
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.temporal.ChronoUnit
import kotlin.math.floor

// ============================================================
// 农历 / 节气 / 节日 / ISO 周数（照搬桌面端 core/calendar/ChineseCalendar.h/.cpp；
// 1900-2100 压缩表 + 迭代换算，行为逐字对齐，基准见 LunarParityTest）。
// ============================================================
object Lunar {

    enum class Kind
    {
        LUNAR,      // 农历日（初X/廿X）
        LUNAR_MONTH, // 农历月初一（"农历X月"）
        SOLAR_TERM,  // 节气（绿）
        HOLIDAY     // 节日（橙）
    }

    // 公历 → 农历（年/月/日 + 闰月标记；null = 超出 1900-2100 或日期非法）
    data class LunarDate(val year: Int, val month: Int, val day: Int, val isLeap: Boolean)

    // 日历格标签（text 为空串 = 不显示文字）
    data class DayLabel(val text: String, val kind: Kind)

    // 1900-2100 农历压缩表（bit12~1 = 十二个月大小 30/29，bit16 = 闰月大小，
    // 低 4 位 = 闰月月份；与权威实现逐项一致，2020-2030 逐日真值校验通过）
    private val LUNAR_INFO = intArrayOf(
        0x04bd8, 0x04ae0, 0x0a570, 0x054d5, 0x0d260, 0x0d950, 0x16554, 0x056a0, 0x09ad0, 0x055d2, //1900-1909
        0x04ae0, 0x0a5b6, 0x0a4d0, 0x0d250, 0x1d255, 0x0b540, 0x0d6a0, 0x0ada2, 0x095b0, 0x14977, //1910-1919
        0x04970, 0x0a4b0, 0x0b4b5, 0x06a50, 0x06d40, 0x1ab54, 0x02b60, 0x09570, 0x052f2, 0x04970, //1920-1929
        0x06566, 0x0d4a0, 0x0ea50, 0x06e95, 0x05ad0, 0x02b60, 0x186e3, 0x092e0, 0x1c8d7, 0x0c950, //1930-1939
        0x0d4a0, 0x1d8a6, 0x0b550, 0x056a0, 0x1a5b4, 0x025d0, 0x092d0, 0x0d2b2, 0x0a950, 0x0b557, //1940-1949
        0x06ca0, 0x0b550, 0x15355, 0x04da0, 0x0a5b0, 0x14573, 0x052b0, 0x0a9a8, 0x0e950, 0x06aa0, //1950-1959
        0x0aea6, 0x0ab50, 0x04b60, 0x0aae4, 0x0a570, 0x05260, 0x0f263, 0x0d950, 0x05b57, 0x056a0, //1960-1969
        0x096d0, 0x04dd5, 0x04ad0, 0x0a4d0, 0x0d4d4, 0x0d250, 0x0d558, 0x0b540, 0x0b6a0, 0x195a6, //1970-1979
        0x095b0, 0x049b0, 0x0a974, 0x0a4b0, 0x0b27a, 0x06a50, 0x06d40, 0x0af46, 0x0ab60, 0x09570, //1980-1989
        0x04af5, 0x04970, 0x064b0, 0x074a3, 0x0ea50, 0x06b58, 0x05ac0, 0x0ab60, 0x096d5, 0x092e0, //1990-1999
        0x0c960, 0x0d954, 0x0d4a0, 0x0da50, 0x07552, 0x056a0, 0x0abb7, 0x025d0, 0x092d0, 0x0cab5, //2000-2009
        0x0a950, 0x0b4a0, 0x0baa4, 0x0ad50, 0x055d9, 0x04ba0, 0x0a5b0, 0x15176, 0x052b0, 0x0a930, //2010-2019
        0x07954, 0x06aa0, 0x0ad50, 0x05b52, 0x04b60, 0x0a6e6, 0x0a4e0, 0x0d260, 0x0ea65, 0x0d530, //2020-2029
        0x05aa0, 0x076a3, 0x096d0, 0x04afb, 0x04ad0, 0x0a4d0, 0x1d0b6, 0x0d250, 0x0d520, 0x0dd45, //2030-2039
        0x0b5a0, 0x056d0, 0x055b2, 0x049b0, 0x0a577, 0x0a4b0, 0x0aa50, 0x1b255, 0x06d20, 0x0ada0, //2040-2049
        0x14b63, 0x09370, 0x049f8, 0x04970, 0x064b0, 0x168a6, 0x0ea50, 0x06b20, 0x1a6c4, 0x0aae0, //2050-2059
        0x092e0, 0x0d2e3, 0x0c960, 0x0d557, 0x0d4a0, 0x0da50, 0x05d55, 0x056a0, 0x0a6d0, 0x055d4, //2060-2069
        0x052d0, 0x0a9b8, 0x0a950, 0x0b4a0, 0x0b6a6, 0x0ad50, 0x055a0, 0x0aba4, 0x0a5b0, 0x052b0, //2070-2079
        0x0b273, 0x06930, 0x07337, 0x06aa0, 0x0ad50, 0x14b55, 0x04b60, 0x0a570, 0x054e4, 0x0d160, //2080-2089
        0x0e968, 0x0d520, 0x0daa0, 0x16aa6, 0x056d0, 0x04ae0, 0x0a9d4, 0x0a4d0, 0x0d150, 0x0f252, //2090-2099
        0x0d520 //2100-2100
    )

    private val DAY_NAMES = arrayOf(
        "初一", "初二", "初三", "初四", "初五", "初六", "初七", "初八", "初九", "初十",
        "十一", "十二", "十三", "十四", "十五", "十六", "十七", "十八", "十九", "二十",
        "廿一", "廿二", "廿三", "廿四", "廿五", "廿六", "廿七", "廿八", "廿九", "三十"
    )
    private val MONTH_NAMES = arrayOf(
        "正月", "二月", "三月", "四月", "五月", "六月", "七月", "八月", "九月", "十月", "冬月", "腊月"
    )
    private val SOLAR_TERM_NAMES = arrayOf(
        "小寒", "大寒", "立春", "雨水", "惊蛰", "春分", "清明", "谷雨", "立夏", "小满", "芒种", "夏至",
        "小暑", "大暑", "立秋", "处暑", "白露", "秋分", "寒露", "霜降", "立冬", "小雪", "大雪", "冬至"
    )
    // 节气分钟数（与桌面逐项相同：1900-01-06 02:05 起算的近似公式）
    private val SOLAR_TERM_INFO = intArrayOf(
        0, 21208, 42467, 63836, 85337, 107014, 128867, 150921, 173149, 195551, 218072,
        240693, 263343, 285989, 308563, 331033, 353350, 375494, 397447, 419210, 440795,
        462224, 483532, 504758
    )

    // (y,m,d) → LocalDate；非法组合（如 2 月 30 日）返回 null，对应桌面 QDate::isValid 为假
    private fun toDate(y: Int, m: Int, d: Int): LocalDate? = try {
        LocalDate.of(y, m, d)
    } catch (_: DateTimeException) {
        null
    }

    // y 年闰月月份（1-12），0 = 无闰月；y 须在表范围内（1900-2100），越界保护由
    // getLunar 入口的年份检查承担（表内无闰十二月）
    private fun leapMonth(y: Int): Int = LUNAR_INFO[y - 1900] and 0xf

    // 闰月天数（bit16=大小位），无闰月返回 0
    private fun leapDaysRaw(y: Int): Int =
        if (leapMonth(y) == 0) 0
        else if (LUNAR_INFO[y - 1900] and 0x10000 != 0) 30 else 29

    private fun lunarYearDays(y: Int): Int {
        val info = LUNAR_INFO[y - 1900]
        var sum = 348
        // bit 从 0x8000 走到 0x10（含）共 12 位——十二个月大小位一个都不能漏
        var bit = 0x8000
        while (bit > 0x8) {
            if (info and bit != 0) ++sum
            bit = bit shr 1
        }
        return sum + leapDaysRaw(y)
    }

    // 标准 m 月（1-12，不含闰月位）天数 30/29
    private fun monthDays(y: Int, m: Int): Int =
        if (LUNAR_INFO[y - 1900] and (0x10000 shr m) != 0) 30 else 29

    // 公历 → 农历；null = 超出 1900-2100 支持范围（非法日期同样 null）
    // isLeap 沿用桌面 isLeapLunarMonth 的口径：lunarLeapMonth(y) == m
    fun getLunar(y: Int, m: Int, d: Int): LunarDate? {
        val date = toDate(y, m, d) ?: return null
        val base = LocalDate.of(1900, 1, 31) // 农历 1900 年正月初一
        if (date.isBefore(base) || date.year > 2100) return null
        var offset = ChronoUnit.DAYS.between(base, date).toInt()
        var year = 1900
        var temp = 0
        while (year < 2101 && offset > 0) {
            temp = lunarYearDays(year)
            offset -= temp
            ++year
        }
        if (offset < 0) {
            offset += temp
            --year
        }
        val leap = leapMonth(year)
        var isLeap = false
        var month = 1
        temp = 0
        while (month < 13 && offset > 0) {
            if (leap > 0 && month == leap + 1 && !isLeap) {
                --month
                isLeap = true
                temp = leapDaysRaw(year)
            } else {
                temp = monthDays(year, month)
            }
            if (isLeap && month == leap + 1) isLeap = false
            offset -= temp
            ++month
        }
        if (offset == 0 && leap > 0 && month == leap + 1) {
            if (isLeap) {
                isLeap = false
            } else {
                isLeap = true
                --month
            }
        }
        if (offset < 0) {
            offset += temp
            --month
        }
        return LunarDate(year, month, offset + 1, leapMonth(year) == month)
    }

    fun lunarMonthName(y: Int, m: Int, d: Int): String {
        val ld = getLunar(y, m, d) ?: return ""
        val leap = leapMonth(ld.year) == ld.month
        var normal = ld.month
        if (leap) {
            // 闰月本身：按月序取名字（闰X月）
        } else {
            val leapM = leapMonth(ld.year)
            if (leapM > 0 && ld.month > leapM) --normal // 闰月之后的标准月序减一
        }
        normal = normal.coerceIn(1, 12)
        return (if (leap) "闰" else "") + MONTH_NAMES[normal - 1]
    }

    fun lunarDayName(y: Int, m: Int, d: Int): String {
        val ld = getLunar(y, m, d) ?: return ""
        return if (ld.day in 1..30) DAY_NAMES[ld.day - 1] else ""
    }

    // 节气（与桌面同一分钟级近似公式；非节气日返回空串）。
    // 推进用 LocalDateTime 纯墙钟：与 Qt/Windows 固定偏移时区上的 addMSecs 逐位一致
    // （桌面端亦按本地时间口径，1986-1991 夏令时切日的 ±1 天理论偏差一并保留）。
    fun solarTerm(y: Int, m: Int, d: Int): String {
        val date = toDate(y, m, d) ?: return ""
        val idxBase = (date.monthValue - 1) * 2
        for (k in 0..1) {
            val idx = idxBase + k
            if (idx < 0 || idx >= 24) continue
            // 与桌面相同：1900-01-06 02:05 + 每年 365.2422 天的分钟级近似
            val ms = 31556925974.7 * (date.year - 1900) + SOLAR_TERM_INFO[idx] * 60000.0
            val term = LocalDateTime.of(1900, 1, 6, 2, 5, 0)
                .plus(floor(ms + 0.5).toLong(), ChronoUnit.MILLIS) // 对应 qRound64
            val td = term.toLocalDate()
            if (td.monthValue == date.monthValue && td.dayOfMonth == date.dayOfMonth) {
                return SOLAR_TERM_NAMES[idx]
            }
        }
        return ""
    }

    // y 年 m 月第 n 个星期 dow（1=周一 … 7=周日）；不存在（越出月尾）返回 null
    private fun nthWeekdayOfMonth(year: Int, month: Int, dow: Int, n: Int): LocalDate? {
        val first = LocalDate.of(year, month, 1)
        val offset = (dow - first.dayOfWeek.value + 7) % 7
        val date = first.plusDays((offset + (n - 1) * 7).toLong())
        return if (date.monthValue == month) date else null
    }

    // 节日（农历节日跳过闰月；感恩节 = 11 月第 4 个周四）
    fun festival(y: Int, m: Int, d: Int): String {
        val date = toDate(y, m, d) ?: return ""
        val ld = getLunar(y, m, d) ?: return ""
        val leap = leapMonth(ld.year) == ld.month

        if (!leap && ld.month == 1 && ld.day == 1) return "春节"
        if (!leap && ld.month == 1 && ld.day == 15) return "元宵节"
        if (!leap && ld.month == 5 && ld.day == 5) return "端午节"
        if (!leap && ld.month == 8 && ld.day == 15) return "中秋节"
        if (!leap && ld.month == 9 && ld.day == 9) return "重阳节"
        if (!leap && ld.month == 12 && ld.day == 8) return "腊八节"
        if (ld.month == 12 && ld.day >= 29 && !leap) {
            // 除夕：次日为农历正月初一
            val next = getLunar(date.plusDays(1).year, date.plusDays(1).monthValue, date.plusDays(1).dayOfMonth)
            if (next != null && next.month == 1 && next.day == 1) return "除夕"
        }
        if (date.monthValue == 1 && date.dayOfMonth == 1) return "元旦"
        if (date.monthValue == 2 && date.dayOfMonth == 14) return "情人节"
        if (date.monthValue == 3 && date.dayOfMonth == 8) return "妇女节"
        if (date.monthValue == 4 && date.dayOfMonth == 1) return "愚人节"
        if (date.monthValue == 5 && date.dayOfMonth == 1) return "劳动节"
        if (date.monthValue == 6 && date.dayOfMonth == 1) return "儿童节"
        if (date.monthValue == 9 && date.dayOfMonth == 10) return "教师节"
        if (date.monthValue == 10 && date.dayOfMonth == 1) return "国庆节"
        if (date.monthValue == 10 && date.dayOfMonth == 31) return "万圣节"
        if (date.monthValue == 12 && date.dayOfMonth == 24) return "平安夜"
        if (date.monthValue == 12 && date.dayOfMonth == 25) return "圣诞节"
        if (date.monthValue == 11) {
            val thanksgiving = nthWeekdayOfMonth(date.year, 11, 4, 4) // 周四 = dayOfWeek 4
            if (thanksgiving != null && thanksgiving.dayOfMonth == date.dayOfMonth) return "感恩节"
        }
        return ""
    }

    // 日历格标签：节气 > 节日 > 农历（语义照桌面 dayLabel(d, showLunar=true)）
    fun dayLabel(y: Int, m: Int, d: Int): DayLabel {
        val date = toDate(y, m, d) ?: return DayLabel("", Kind.LUNAR)
        val term = solarTerm(y, m, d)
        if (term.isNotEmpty()) return DayLabel(term, Kind.SOLAR_TERM)
        val fest = festival(y, m, d)
        if (fest.isNotEmpty()) return DayLabel(fest, Kind.HOLIDAY)
        val ld = getLunar(y, m, d) ?: return DayLabel("", Kind.LUNAR)
        if (ld.day == 1) return DayLabel("农历" + lunarMonthName(y, m, d), Kind.LUNAR_MONTH)
        return DayLabel(lunarDayName(y, m, d), Kind.LUNAR)
    }

    // ISO 8601 周数：含 1 月 4 日的一周为第 1 周；周四所在年 = ISO 年
    fun weekNumber(y: Int, m: Int, d: Int): Int {
        val date = toDate(y, m, d) ?: return 0
        val thursday = date.plusDays((4 - date.dayOfWeek.value).toLong()) // 周四 = dayOfWeek 4
        val weekYear = thursday.year
        var firstThursday = LocalDate.of(weekYear, 1, 4)
        firstThursday = firstThursday.plusDays((4 - firstThursday.dayOfWeek.value).toLong())
        return (thursday.dayOfYear - firstThursday.dayOfYear) / 7 + 1
    }
}
