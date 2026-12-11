package com.goodybox.mobile.ui.theme

import androidx.compose.ui.graphics.Color

/**
 * GoodyBox 配色方向表——逐字对齐桌面真源 `desktop/src/core/calendar/CalendarTheme.cpp`
 * （2026-12-10 四方向色卡；方向=色系，明暗=模式）。语义：
 *  - solarTerm 节气绿（语义固定绿系，随方向调明度）
 *  - accentWarm 节日/暖强调（paper 为朱砂印）
 *  - todoWaiting/Done/Over 代办三态（等待/完成/超时），随方向
 * 未知方向 id 回退 paper（与桌面 calendarThemeTokens 同语义）。
 */
data class GoodyTokens(
    val panelSolid: Color,      // 底板实底色
    val textPrimary: Color,     // 日期数字 / 标题
    val textSecondary: Color,   // 农历平字 / 次级
    val textWeekHeader: Color,  // 星期表头（周一~周五）
    val solarTerm: Color,       // 节气绿
    val accentWarm: Color,      // 节日 / 今日朱砂印 / 周末日期字
    val todoWaiting: Color,     // 代办「等待」
    val todoDone: Color,        // 代办「完成」
    val todoOver: Color,        // 代办「超时」
)

object GoodyPalette {
    val ids = listOf("paper", "pine", "gilt", "dusk")

    fun title(id: String): String = when (id) {
        "pine" -> "松烟青瓷"
        "gilt" -> "黛夜鎏金"
        "dusk" -> "暮山紫"
        else -> "宣纸墨朱"
    }

    fun tokens(id: String, dark: Boolean): GoodyTokens = when (id) {
        "pine" -> pine(dark)
        "gilt" -> gilt(dark)
        "dusk" -> dusk(dark)
        else -> paper(dark)
    }

    // 宣纸墨朱（默认方向）：纸墨为底、朱砂为印
    private fun paper(dark: Boolean) = if (dark) GoodyTokens(
        panelSolid = Color(0xFF1D1A15), textPrimary = Color(0xFFEDE6D8),
        textSecondary = Color(0xFF9A917E), textWeekHeader = Color(0xFFC4BAA6),
        solarTerm = Color(0xFF8FB07A), accentWarm = Color(0xFFD0764F),
        todoWaiting = Color(0xFFE4DCCC), todoDone = Color(0xFF7FB685), todoOver = Color(0xFFE07B68),
    ) else GoodyTokens(
        panelSolid = Color(0xFFF5F1E8), textPrimary = Color(0xFF26221B),
        textSecondary = Color(0xFF6E6759), textWeekHeader = Color(0xFF3F3A31),
        solarTerm = Color(0xFF54703F), accentWarm = Color(0xFFB0432C),
        todoWaiting = Color(0xFF3A352C), todoDone = Color(0xFF44753F), todoOver = Color(0xFFA63D2B),
    )

    // 松烟青瓷：松烟墨与青瓷釉
    private fun pine(dark: Boolean) = if (dark) GoodyTokens(
        panelSolid = Color(0xFF171D1A), textPrimary = Color(0xFFE6EDE8),
        textSecondary = Color(0xFF8FA096), textWeekHeader = Color(0xFFBECBC3),
        solarTerm = Color(0xFF6FAE8F), accentWarm = Color(0xFFC97A72),
        todoWaiting = Color(0xFFDCE4DF), todoDone = Color(0xFF6FBF9A), todoOver = Color(0xFFD97768),
    ) else GoodyTokens(
        panelSolid = Color(0xFFF2F5F3), textPrimary = Color(0xFF1E2622),
        textSecondary = Color(0xFF63736A), textWeekHeader = Color(0xFF3D4A43),
        solarTerm = Color(0xFF436E58), accentWarm = Color(0xFFA54D48),
        todoWaiting = Color(0xFF2A332E), todoDone = Color(0xFF2F7256), todoOver = Color(0xFFA54D48),
    )

    // 黛夜鎏金：黛蓝夜空、鎏金点睛
    private fun gilt(dark: Boolean) = if (dark) GoodyTokens(
        panelSolid = Color(0xFF0F141C), textPrimary = Color(0xFFE7ECF4),
        textSecondary = Color(0xFF8894A6), textWeekHeader = Color(0xFFB6C2D4),
        solarTerm = Color(0xFF6FA3B5), accentWarm = Color(0xFFD97A62),
        todoWaiting = Color(0xFFDCE3EC), todoDone = Color(0xFF63B8A5), todoOver = Color(0xFFE08268),
    ) else GoodyTokens(
        panelSolid = Color(0xFFF1F3F6), textPrimary = Color(0xFF1A2230),
        textSecondary = Color(0xFF64707F), textWeekHeader = Color(0xFF3B485A),
        solarTerm = Color(0xFF3D6B80), accentWarm = Color(0xFFA84A3C),
        todoWaiting = Color(0xFF232C3A), todoDone = Color(0xFF327A6C), todoOver = Color(0xFFA84A3C),
    )

    // 暮山紫：银灰纸底一点暮紫
    private fun dusk(dark: Boolean) = if (dark) GoodyTokens(
        panelSolid = Color(0xFF161320), textPrimary = Color(0xFFEAE7F0),
        textSecondary = Color(0xFF928DA1), textWeekHeader = Color(0xFFC0BACC),
        solarTerm = Color(0xFF86AC8F), accentWarm = Color(0xFFD3798B),
        todoWaiting = Color(0xFFDCDAE4), todoDone = Color(0xFF6FAF85), todoOver = Color(0xFFDD7E8E),
    ) else GoodyTokens(
        panelSolid = Color(0xFFF1F0F4), textPrimary = Color(0xFF211E28),
        textSecondary = Color(0xFF676474), textWeekHeader = Color(0xFF413E4D),
        solarTerm = Color(0xFF56745C), accentWarm = Color(0xFFA03A4E),
        todoWaiting = Color(0xFF2C2935), todoDone = Color(0xFF3E7351), todoOver = Color(0xFFA03A4E),
    )
}
