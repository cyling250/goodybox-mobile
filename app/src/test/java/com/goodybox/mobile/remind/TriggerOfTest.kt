package com.goodybox.mobile.remind

import com.goodybox.mobile.data.db.TaskEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalDateTime

/**
 * triggerOf 分支单测（工单 M2；private→internal 仅放开可见性，函数体零改动）：
 * remindMinutes=-1 走全局默认 / 0 不提醒 / 提前量≤0 拒排 / 时间空白=全天不排 /
 * date·time 非法 runCatching 兜 null / 正常时刻减提前量精确落点（含跨日）。
 * 纯函数不感知 now——「已错过时点不排」的过滤落在 recomputeAll（isAfter 判断），此处钉住纯度。
 */
class TriggerOfTest {

    private fun task(
        date: String = "2099-01-01",
        time: String = "08:00",
        remindMinutes: Int = -1,
    ) = TaskEntity(
        uuid = "t1", date = date, title = "标题", desc = "", text = "标题",
        done = false, time = time, remindMinutes = remindMinutes,
    )

    @Test
    fun `remindMinutes 为 -1 时走全局默认提前量`() {
        // 全局默认 10 分钟：08:00 − 10min = 07:50
        assertEquals(
            LocalDateTime.parse("2099-01-01T07:50"),
            ReminderScheduler.triggerOf(task(remindMinutes = -1), 10),
        )
    }

    @Test
    fun `remindMinutes 为 0 表示不提醒`() {
        assertNull(ReminderScheduler.triggerOf(task(remindMinutes = 0), 10))
    }

    @Test
    fun `提前量小于等于 0 拒排`() {
        // 非默认路径下的负提前量同样拒排
        assertNull(ReminderScheduler.triggerOf(task(remindMinutes = -5), 10))
        // 全局默认本身为 0 时，跟随默认（-1）也拒排
        assertNull(ReminderScheduler.triggerOf(task(remindMinutes = -1), 0))
    }

    @Test
    fun `时间空白视为全天不排`() {
        assertNull(ReminderScheduler.triggerOf(task(time = "  "), 10))
    }

    @Test
    fun `date 或 time 非法时 runCatching 兜 null`() {
        assertNull(ReminderScheduler.triggerOf(task(date = "2099-13-40"), 10))
        assertNull(ReminderScheduler.triggerOf(task(time = "25:99"), 10))
        assertNull(ReminderScheduler.triggerOf(task(time = "abc"), 10))
    }

    @Test
    fun `正常未来时刻排出精确闹钟时点`() {
        // 提前 30 分钟：08:00 → 07:30
        assertEquals(
            LocalDateTime.parse("2099-01-01T07:30"),
            ReminderScheduler.triggerOf(task(remindMinutes = 30), 10),
        )
        // 跨日情形：00:05 提前 10 分钟 → 前一日 23:55
        assertEquals(
            LocalDateTime.parse("2098-12-31T23:55"),
            ReminderScheduler.triggerOf(
                task(date = "2099-01-01", time = "00:05", remindMinutes = 10),
                10,
            ),
        )
    }

    @Test
    fun `纯函数不感知 now——过去时刻同样返回计算值`() {
        // triggerOf 对过去日期也按公式返回；是否补排由 recomputeAll 的 isAfter 判断，
        // 此断言钉住「计算与过滤分离」的结构，若有人在 triggerOf 里偷加 now 判断即红
        val past = ReminderScheduler.triggerOf(
            task(date = "2020-01-01", time = "08:00", remindMinutes = 30),
            10,
        )
        assertNotNull(past)
        assertEquals(LocalDateTime.parse("2020-01-01T07:30"), past)
    }
}
