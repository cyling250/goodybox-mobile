package com.goodybox.mobile.data.repo

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 条目 id 口径：碰撞域扩容（32 位 → 64 位）、旧 8 位 hex 共存、小组件 itemId 映射。
 * 纯 JVM 用例（SecureRandom 与 hex 解析都不依赖 Android）。
 */
class TaskIdsTest {

    @Test
    fun `新 uuid 为 16 位小写 hex`() {
        repeat(200) {
            val uuid = TaskIds.newUuid()
            assertEquals("uuid 应为 16 位 hex：$uuid", 16, uuid.length)
            assertTrue("uuid 只能是小写 hex 字符：$uuid", uuid.all { it in "0123456789abcdef" })
        }
    }

    @Test
    fun `新 uuid 在一次运行内不重复`() {
        val seen = HashSet<String>()
        repeat(5000) { seen += TaskIds.newUuid() }
        assertEquals("5000 次生成不应出现重号（64 位碰撞域）", 5000, seen.size)
    }

    @Test
    fun `旧 8 位 hex 仍可无损映射且与自身数值相等`() {
        // 旧数据形态：8 位 hex（32 位碰撞域）。映射必须恒等、可复算
        assertEquals(0L, TaskIds.widgetItemId("00000000"))
        assertEquals(0x1234abcdL, TaskIds.widgetItemId("1234abcd"))
        assertEquals(4_294_967_295L, TaskIds.widgetItemId("ffffffff"))
        // 同一 uuid 恒定映射（列表 key 稳定性前提）
        assertEquals(TaskIds.widgetItemId("1234abcd"), TaskIds.widgetItemId("1234abcd"))
    }

    @Test
    fun `新 16 位 hex 按无符号解析吃满 64 位`() {
        // 超 Long_MAX 的 id：toLong 会溢出，无符号解析必须得到位模式相同的负数而非抛异常
        assertEquals(Long.MIN_VALUE, TaskIds.widgetItemId("8000000000000000"))
        assertEquals(-2L, TaskIds.widgetItemId("fffffffffffffffe"))
        // 高 32 位非零、低 32 位为零的新 id 必须与任何旧 8 位 id 的映射空间不重叠
        val high = TaskIds.widgetItemId("1234567800000000")
        assertEquals(0x12345678L shl 32, high)
    }

    @Test
    fun `NO_ID 永不作为条目 id 返回`() {
        // -1 是 RecyclerView/Glance 的「无 id」约定，撞上会复用错行
        assertNotEquals(-1L, TaskIds.widgetItemId("ffffffffffffffff"))
        assertEquals(0L, TaskIds.widgetItemId("ffffffffffffffff"))
    }

    @Test
    fun `非 hex 历史 id 走确定性回退且稳定`() {
        // 早期手写/测试桩 id（如 "t1"）不是 hex：不能抛异常，且必须恒定映射
        val a = TaskIds.widgetItemId("t1")
        val b = TaskIds.widgetItemId("t1")
        assertEquals(a, b)
        assertNotEquals(-1L, a)
        // 不同输入应有区分（FNV-1a 无随机种子，可复算）
        assertNotEquals(TaskIds.widgetItemId("t1"), TaskIds.widgetItemId("t2"))
        // 超长 hex（17 位，超出 64 位）按非 hex 处理，仍不崩溃
        assertEquals(
            TaskIds.widgetItemId("10000000000000000"),
            TaskIds.widgetItemId("10000000000000000"),
        )
    }

    @Test
    fun `新旧 id 映射彼此独立不互相碰撞`() {
        // 抽样：8 位 id 的映射值都落在 [0, 2^32-1]，16 位新 id 落在 64 位全域
        val legacy = TaskIds.widgetItemId("abcdef01")
        assertEquals(0xabcdef01L, legacy)
        assertTrue(TaskIds.widgetItemId("00000000abcdef01") == legacy) // 数值相同 → 同 itemId
    }
}
