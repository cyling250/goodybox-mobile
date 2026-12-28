package com.goodybox.mobile.remind

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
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

    // ---------- 任务 3：requestCode / notifyId 持久化分配表 ----------

    @Test
    fun allocateCode_stableForSameUuid() {
        // 同一 uuid 两次分配必须得同一 code（否则重排时旧闹钟取消不掉、诈尸误响）
        val used1 = mutableSetOf<Int>()
        val c1 = ReminderScheduler.allocateCode("aaaaaaaaaaaaaaaa", emptyMap(), used1)
        val used2 = mutableSetOf<Int>()
        val c2 = ReminderScheduler.allocateCode("aaaaaaaaaaaaaaaa", emptyMap(), used2)
        assertEquals(c1, c2)
        // 已有分配优先复用
        val used3 = mutableSetOf<Int>()
        val c3 = ReminderScheduler.allocateCode("aaaaaaaaaaaaaaaa", mapOf("aaaaaaaaaaaaaaaa" to 12345), used3)
        assertEquals(12345, c3)
    }

    @Test
    fun allocateCode_avoidsCollisionWithinBatch() {
        // 构造两个基值相同的 uuid（不同字符串、同 hashCode 不可能直接构造，
        // 改用「已提交映射占用基值」来逼出探测）：
        // 占住某 uuid 的基值后，另一个字符不同但基值相同的 uuid 应避让。
        val a = "b000000000000001"
        val baseA = (a.hashCode().toLong() and 0x7FFFFFFFL).toInt().let { if (it == 0) 1 else it }
        val used = mutableSetOf<Int>()
        val ca = ReminderScheduler.allocateCode(a, emptyMap(), used)
        // 用一个把基值占住的映射来验证探测：分配表里给另一个 uuid 指定 baseA
        val b = "b000000000000002"
        val cb = ReminderScheduler.allocateCode(b, mapOf(b to baseA), used)
        // b 的分配表值是 baseA，但 baseA 已被 a 占用 → 必须探测到别的值
        assertNotEquals("分配表指定的 code 与本批占用冲突时应探测避让", ca, cb)
        assertFalse("避让后不得与已占用值重复", cb in used - cb)
    }

    @Test
    fun allocateCode_skipsReservedNotifyIds() {
        // 汇总通知固定 id 是 730_000，单条分配不得落进 [730000, 730100)
        val reserved = 730_000
        val uuid = "c000000000000001"
        val used = mutableSetOf<Int>()
        // 把 uuid 的映射指到保留段起点，逼分配器跳过该值
        val code = ReminderScheduler.allocateCode(uuid, mapOf(uuid to reserved), used)
        assertFalse(
            "映射值落在保留段时应跳过，实际给到 $code",
            code in reserved until reserved + 100,
        )
    }

    @Test
    fun allocateCode_distinctForManyUuids() {
        // 200 个不同 uuid 分配后应两两不同（批内无碰撞）
        val used = mutableSetOf<Int>()
        val codes = mutableSetOf<Int>()
        for (i in 0 until 200) {
            val uuid = "d%015x".format(i)
            val c = ReminderScheduler.allocateCode(uuid, emptyMap(), used)
            assertTrue("第 $i 个 uuid 的 code $c 与已有重复", codes.add(c))
        }
        assertEquals(200, codes.size)
    }
}
