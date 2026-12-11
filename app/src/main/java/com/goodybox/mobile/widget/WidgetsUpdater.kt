package com.goodybox.mobile.widget

import android.content.Context
import androidx.glance.appwidget.updateAll

/**
 * 小组件刷新协调：所有数据变更出口统一调 refreshAll。
 * 另有系统 updatePeriodMillis 半小时兜底刷新（跨天/漏刷自愈）。
 * （桌面日历组件已按用户 2026-12-12 裁定移除，日历显示回归 App 内。）
 */
object WidgetsUpdater {
    suspend fun refreshAll(context: Context) {
        runCatching {
            TodoListWidget().updateAll(context)
        }
    }
}
