package com.goodybox.mobile.remind

import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.LocalDateTime

/**
 * 提醒链纯逻辑 JVM 单测（不依赖 Android 运行时）：
 *  - BootReceiver 动作白名单：与 AndroidManifest intent-filter 注册的四个动作
 *    字符串一一对应，两个改时间常量字符串都判真（任务 1）；
 *  - 错过补弹 12h 宽限窗边界：对齐桌面 TodoScheduler kOverdueGraceSec
 *    （正好 12h 仍在窗内，桌面 at.secsTo(now) > grace 才跳过；任务 2）。
 */
class RemindLogicTest {

    // 类级声明，不用函数内局部 data class（稳妥优先，不赌编译器版本）
    private data class ActionCase(val label: String, val action: String?, val expected: Boolean)

    private data class GraceCase(val label: String, val trigger: LocalDateTime, val expected: Boolean)

    // ---------- 任务 1：BootReceiver 动作白名单 ----------

    @Test
    fun bootActionWhitelistMatchesManifestFilter() {
        // 清单里 <action android:name="..."> 的原文，一个不多一个不少
        assertEquals(
            setOf(
                "android.intent.action.BOOT_COMPLETED",
                "android.intent.action.TIME_SET",
                "android.intent.action.TIME_CHANGED",
                "android.intent.action.TIMEZONE_CHANGED",
            ),
            BootReceiver.RELEVANT_ACTIONS,
        )
    }

    @Test
    fun bootActionWhitelistTruthTable() {
        val cases = listOf(
            ActionCase("开机完成", "android.intent.action.BOOT_COMPLETED", true),
            ActionCase("系统改时间（API 21+ 主路径）", "android.intent.action.TIME_SET", true),
            ActionCase("旧字符串改时间（老版本/部分 ROM）", "android.intent.action.TIME_CHANGED", true),
            ActionCase("时区变化", "android.intent.action.TIMEZONE_CHANGED", true),
            ActionCase("null action（缺动作）", null, false),
            ActionCase("每分钟 tick（不受理）", "android.intent.action.TIME_TICK", false),
            ActionCase("应用自更新（不受理）", "android.intent.action.MY_PACKAGE_REPLACED", false),
            ActionCase("空串", "", false),
            ActionCase("自造动作", "com.goodybox.action.HOCUS_POCUS", false),
        )
        for (c in cases) {
            assertEquals("action=${c.label}", c.expected, BootReceiver.isRelevantAction(c.action))
        }
    }

    // ---------- 任务 2：错过补弹 12h 宽限窗（对齐桌面 kOverdueGraceSec） ----------

    @Test
    fun graceConstantMatchesDesktop() {
        // 桌面 TodoScheduler.h:36 kOverdueGraceSec = 12 * 3600 秒
        assertEquals(12 * 3600 * 1000L, ReminderScheduler.OVERDUE_GRACE_MS)
    }

    @Test
    fun overdueGraceWindowBoundaries() {
        val now = LocalDateTime.of(2026, 12, 28, 12, 0, 0)
        val cases = listOf(
            // 未来时点不算「错过」：走正常闹钟路径（now < trigger）
            GraceCase("未来 1 秒（未到点）", now.plusSeconds(1), false),
            GraceCase("正好到期（now == trigger，桌面 now >= at）", now, true),
            GraceCase("错过 1 秒", now.minusSeconds(1), true),
            GraceCase("错过 6 小时（窗中段）", now.minusHours(6), true),
            GraceCase("正好错过 12 小时（左边界闭，桌面 secsTo == grace 不跳过）", now.minusHours(12), true),
            GraceCase("错过 12 小时 + 1 秒（宽限外）", now.minusHours(12).minusSeconds(1), false),
            GraceCase("跨日错过 12 小时 7 分（宽限外）", now.minusHours(12).minusMinutes(7), false),
            GraceCase("错过 24 小时（陈年过期不补）", now.minusHours(24), false),
        )
        for (c in cases) {
            assertEquals(c.label, c.expected, ReminderScheduler.isWithinOverdueGrace(c.trigger, now))
        }
    }
}
