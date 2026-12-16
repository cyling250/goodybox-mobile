package com.goodybox.mobile.lunar

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * 农历边界单测（工单 M2）：压缩表首日/末日与越界两侧的硬期望值。
 * 期望值用同一份 LUNAR_INFO 压缩表以独立实现推算得出，并以真实锚点校验过
 * （2025-01-29 / 2026-02-17 春节、2025-10-06 中秋、2020-06-25 端午全对上）。
 * getLunar 支持域 = [1900-01-31, 2100-12-31]，越界返回 null；周数不受农历表域限制。
 */
class LunarBoundaryTest {

    @Test
    fun `表首日 1900-01-31 为 1900 年正月初一`() {
        val ld = Lunar.getLunar(1900, 1, 31)
        assertNotNull(ld)
        assertEquals(1900, ld!!.year)
        assertEquals(1, ld.month)
        assertEquals(1, ld.day)
        assertEquals(false, ld.isLeap)
        // dayLabel：正月初一 = 春节（节日优先于农历月/日标签）
        assertEquals("春节", Lunar.dayLabel(1900, 1, 31).text)
        assertEquals(Lunar.Kind.HOLIDAY, Lunar.dayLabel(1900, 1, 31).kind)
        assertEquals("正月", Lunar.lunarMonthName(1900, 1, 31))
        assertEquals("初一", Lunar.lunarDayName(1900, 1, 31))
        assertEquals(5, Lunar.weekNumber(1900, 1, 31))
    }

    @Test
    fun `表首日前一天 1900-01-30 越界返回 null`() {
        assertNull(Lunar.getLunar(1900, 1, 30))
        // 越界日：节气/节日拿不到（依赖农历值），标签为空
        assertEquals("", Lunar.dayLabel(1900, 1, 30).text)
        assertEquals(Lunar.Kind.LUNAR, Lunar.dayLabel(1900, 1, 30).kind)
    }

    @Test
    fun `1899-12-31 越界返回 null`() {
        assertNull(Lunar.getLunar(1899, 12, 31))
        assertEquals("", Lunar.dayLabel(1899, 12, 31).text)
        assertEquals(52, Lunar.weekNumber(1899, 12, 31)) // ISO 周数照常计算
    }

    @Test
    fun `2099-12-31 落 冬月二十`() {
        val ld = Lunar.getLunar(2099, 12, 31)
        assertNotNull(ld)
        assertEquals(2099, ld!!.year)
        assertEquals(11, ld.month)
        assertEquals(20, ld.day)
        assertEquals(false, ld.isLeap)
        assertEquals("二十", Lunar.dayLabel(2099, 12, 31).text)
        assertEquals(Lunar.Kind.LUNAR, Lunar.dayLabel(2099, 12, 31).kind)
        assertEquals(53, Lunar.weekNumber(2099, 12, 31)) // ISO 年 2099 的第 53 周
    }

    @Test
    fun `表内最后一天 2100-12-31 为 腊月初一`() {
        val ld = Lunar.getLunar(2100, 12, 31)
        assertNotNull(ld)
        assertEquals(2100, ld!!.year)
        assertEquals(12, ld.month)
        assertEquals(1, ld.day)
        assertEquals(false, ld.isLeap)
        assertEquals("农历腊月", Lunar.dayLabel(2100, 12, 31).text)
        assertEquals(Lunar.Kind.LUNAR_MONTH, Lunar.dayLabel(2100, 12, 31).kind)
        assertEquals(52, Lunar.weekNumber(2100, 12, 31))
    }

    @Test
    fun `2101-01-01 越界返回 null`() {
        assertNull(Lunar.getLunar(2101, 1, 1))
        assertEquals("", Lunar.dayLabel(2101, 1, 1).text)
    }
}
