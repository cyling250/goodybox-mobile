package com.goodybox.mobile.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp

/**
 * 配色主题：token 全部来自 GoodyPalette（桌面 CalendarTheme.cpp 逐字对齐）。
 * paper 朱砂做 primary（"朱砂为印"），节气绿做 tertiary，超时红做 error。
 * LocalGoodyTokens 供日历/日详情/小组件取语义色（三态/节气/节日），方向切换即时生效。
 */
val LocalGoodyTokens = staticCompositionLocalOf { GoodyPalette.tokens("paper", dark = false) }

/**
 * surfaceVariant 微差底色（工单 M4）：Material 组件拿它做 OutlinedTextField 底色、
 * Filled 卡片层次，原先与 background 同色（都是 panelSolid）拉不开层次。
 * 取底板向同方向 textSecondary 靠拢 6% 的「微差一档」——亮色更沉一档、暗色反向
 * 提亮一档，四方向×明暗共 8 组自动同族，不动 GoodyPalette 任何 token
 * （paper 亮：#F5F1E8 → 约 #EDE9DF；paper 暗：#1D1A15 → 约 #25211B）。
 */
private fun surfaceVariant(t: GoodyTokens): Color = lerp(t.panelSolid, t.textSecondary, 0.06f)

private fun lightScheme(t: GoodyTokens) = lightColorScheme(
    primary = t.accentWarm,
    onPrimary = t.panelSolid,
    primaryContainer = t.accentWarm,
    onPrimaryContainer = t.panelSolid,
    secondary = t.textWeekHeader,
    onSecondary = t.panelSolid,
    tertiary = t.solarTerm,
    onTertiary = t.panelSolid,
    error = t.todoOver,
    background = t.panelSolid,
    onBackground = t.textPrimary,
    surface = t.panelSolid,
    onSurface = t.textPrimary,
    surfaceVariant = surfaceVariant(t),
    onSurfaceVariant = t.textSecondary,
    outline = t.textSecondary,
)

private fun darkScheme(t: GoodyTokens) = darkColorScheme(
    primary = t.accentWarm,
    onPrimary = t.panelSolid,
    primaryContainer = t.accentWarm,
    onPrimaryContainer = t.panelSolid,
    secondary = t.textWeekHeader,
    onSecondary = t.panelSolid,
    tertiary = t.solarTerm,
    onTertiary = t.panelSolid,
    error = t.todoOver,
    background = t.panelSolid,
    onBackground = t.textPrimary,
    surface = t.panelSolid,
    onSurface = t.textPrimary,
    surfaceVariant = surfaceVariant(t),
    onSurfaceVariant = t.textSecondary,
    outline = t.textSecondary,
)

@Composable
fun GoodyBoxTheme(
    themeId: String = "paper",
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit,
) {
    val tokens = GoodyPalette.tokens(themeId, darkTheme)
    androidx.compose.runtime.CompositionLocalProvider(LocalGoodyTokens provides tokens) {
        MaterialTheme(
            colorScheme = if (darkTheme) darkScheme(tokens) else lightScheme(tokens),
            content = content,
        )
    }
}
