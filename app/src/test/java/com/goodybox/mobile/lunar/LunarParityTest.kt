package com.goodybox.mobile.lunar

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.fail
import org.junit.Test
import java.io.InputStreamReader
import java.time.LocalDate

// 对拍单测：基准来自 C++ 探针（直接编译桌面原始
// desktop/src/core/calendar/ChineseCalendar.cpp，见 temp_scripts/lunar_probe/），
// 覆盖 2025-01-01 ~ 2027-12-31 共 1095 天，逐行断言 getLunar 三元组+isLeap、
// dayLabel 的 text 与 kind、weekNumber 全等。基准文件在 app/src/test/resources。
class LunarParityTest {

    private data class Row(
        val date: LocalDate,
        val lunarYear: Int,
        val lunarMonth: Int,
        val lunarDay: Int,
        val isLeap: Boolean,
        val labelText: String,
        val labelKind: Lunar.Kind,
        val week: Int,
        val lineNo: Int,
    )

    private fun loadExpectations(): List<Row> {
        // requireNotNull 消除 ClassLoader 可空警告（工单 M3），失败信息沿用原 assertNotNull 文案
        val stream = requireNotNull(
            javaClass.classLoader?.getResourceAsStream("lunar_expectations.csv"),
        ) { "classpath 上找不到 lunar_expectations.csv（应位于 app/src/test/resources）" }
        val rows = mutableListOf<Row>()
        InputStreamReader(stream, Charsets.UTF_8).useLines { lines ->
            lines.forEachIndexed { idx, raw ->
                val lineNo = idx + 1
                if (idx == 0) {
                    assertEquals(
                        "基准文件表头不符（第 1 行）",
                        "date,lunarYear,lunarMonth,lunarDay,isLeap,dayLabelText,dayLabelKind,weekNumber",
                        raw.trimEnd('\r'),
                    )
                    return@forEachIndexed
                }
                if (raw.isBlank()) return@forEachIndexed
                val f = raw.trimEnd('\r').split(",")
                if (f.size != 8) fail("基准第 $lineNo 行字段数 ${f.size} != 8：[$raw]")
                val row: Row
                try {
                    val kind = when (f[6]) {
                        "Lunar" -> Lunar.Kind.LUNAR
                        "LunarMonth" -> Lunar.Kind.LUNAR_MONTH
                        "SolarTerm" -> Lunar.Kind.SOLAR_TERM
                        "Holiday" -> Lunar.Kind.HOLIDAY
                        else -> throw IllegalArgumentException("kind 值无法解析：${f[6]}")
                    }
                    row = Row(
                        date = LocalDate.parse(f[0]),
                        lunarYear = f[1].toInt(),
                        lunarMonth = f[2].toInt(),
                        lunarDay = f[3].toInt(),
                        isLeap = f[4] == "1",
                        labelText = f[5],
                        labelKind = kind,
                        week = f[7].toInt(),
                        lineNo = lineNo,
                    )
                } catch (e: Exception) {
                    fail("基准第 $lineNo 行解析失败：[$raw]（$e）")
                    return@forEachIndexed
                }
                rows.add(row)
            }
        }
        assertEquals("基准行数不符（探针为 2025-01-01 ~ 2027-12-31 全量）", 1095, rows.size)
        return rows
    }

    @Test
    fun parityWithDesktopProbe() {
        for (r in loadExpectations()) {
            val y = r.date.year
            val m = r.date.monthValue
            val d = r.date.dayOfMonth
            val where = "基准第 ${r.lineNo} 行 ${r.date}（期望 [${r.labelText}/${r.labelKind}]）"
            val ld = Lunar.getLunar(y, m, d)
            assertNotNull("$where getLunar 返回 null", ld)
            ld?.let {
                assertEquals("$where lunarYear", r.lunarYear, it.year)
                assertEquals("$where lunarMonth", r.lunarMonth, it.month)
                assertEquals("$where lunarDay", r.lunarDay, it.day)
                assertEquals("$where isLeap", r.isLeap, it.isLeap)
            }
            val label = Lunar.dayLabel(y, m, d)
            assertEquals("$where dayLabel.text", r.labelText, label.text)
            assertEquals("$where dayLabel.kind", r.labelKind, label.kind)
            assertEquals("$where weekNumber", r.week, Lunar.weekNumber(y, m, d))
        }
    }
}
