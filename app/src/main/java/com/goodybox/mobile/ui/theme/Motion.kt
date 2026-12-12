package com.goodybox.mobile.ui.theme

import android.content.Context
import android.provider.Settings
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext

/**
 * Apple 动效规范（T-146）：节奏与曲线 token，全 App 单一出处。
 * 常规转场 360–550ms，交互微动 180ms；曲线三件：平滑减速 Decel（Apple 惯用
 * cubic-bezier(0.16,1,0.3,1)）、轻阻尼弹簧 Spring（单次微过冲，禁多次弹跳）、
 * 标准 Standard（双向位移）+ 离场加速 Exit。系统「移除动画」（时长缩放=0）
 * 下所有转场直接呈现最终静态结果。
 */
object GoodyMotion {
    const val FAST = 180
    const val BASE = 360
    const val SLOW = 550

    /** 平滑减速：入场/落定的主曲线（Apple 惯用 cubic-bezier(0.16,1,0.3,1)） */
    val Decel = CubicBezierEasing(0.16f, 1f, 0.3f, 1f)

    /** 标准双向：位移类中间态 */
    val Standard = CubicBezierEasing(0.4f, 0f, 0.2f, 1f)

    /** 加速离场：退场/收起的曲线（入场减速、离场加速的 Apple 口径） */
    val Exit = CubicBezierEasing(0.4f, 0f, 1f, 1f)

    /** 轻阻尼弹簧：可交互元素的单次落定（dampingRatio 略欠阻尼=单次微过冲，无反复弹跳） */
    fun <T> spring(): androidx.compose.animation.core.SpringSpec<T> = spring(
        dampingRatio = 0.86f,
        stiffness = Spring.StiffnessMediumLow,
    )
}

/** 系统「移除动画」开启（ANIMATOR_DURATION_SCALE=0）→ 一切转场直接呈现最终静态结果 */
@Composable
fun rememberReducedMotion(context: Context = LocalContext.current): Boolean = remember(context) {
    Settings.Global.getFloat(
        context.contentResolver,
        Settings.Global.ANIMATOR_DURATION_SCALE, 1f,
    ) == 0f
}
