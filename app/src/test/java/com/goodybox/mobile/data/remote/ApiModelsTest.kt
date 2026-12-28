package com.goodybox.mobile.data.remote

import kotlinx.serialization.encodeToString
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * wire 层编解码单测（工单 M2）：全部走生产 Json 实例 Network.json（isLenient +
 * ignoreUnknownKeys + explicitNulls=false + encodeDefaults + coerceInputValues），
 * 钉住协议 v1.3 §3 的宽松解码口径。实现回退（如去掉 isLenient / ignoreUnknownKeys /
 * @SerialName）即红。
 */
class ApiModelsTest {

    // ---------- 数字型 deviceId 宽松读取（isLenient） ----------

    @Test
    fun `deviceId 为数字时按字符串读入`() {
        val resp = Network.json.decodeFromString<AuthResponse>(
            """{"token":"tk","deviceId":42}""",
        )
        assertEquals("tk", resp.token)
        assertEquals("42", resp.deviceId)
    }

    // ---------- @SerialName("updated_at") 映射 ----------

    @Test
    fun `wire 字段 updated_at 映射到 updatedAt`() {
        val item = Network.json.decodeFromString<SyncItem>(
            """{"uuid":"u1","date":"2026-01-01","updated_at":1699999999999}""",
        )
        assertEquals(1699999999999L, item.updatedAt)
    }

    @Test
    fun `编码时 updatedAt 以 updated_at 上 wire`() {
        val wire = Network.json.encodeToString(SyncItem(uuid = "u1", date = "2026-01-01", updatedAt = 123L))
        assertTrue("应含 updated_at 键：$wire", wire.contains("\"updated_at\":123"))
        assertFalse("kotlin 属性名不得上 wire：$wire", wire.contains("updatedAt"))
    }

    // ---------- 缺字段取默认 ----------

    @Test
    fun `SyncItem 缺省字段全部落到默认值`() {
        val item = Network.json.decodeFromString<SyncItem>(
            """{"uuid":"u1","date":"2026-01-01"}""",
        )
        assertEquals("todo", item.type)
        assertEquals("", item.title)
        assertEquals("", item.desc)
        assertEquals("", item.text)
        assertFalse(item.done)
        assertEquals("", item.time)
        assertEquals(-1, item.remindMinutes)
        assertFalse(item.deleted)
        assertEquals(0L, item.updatedAt)
        assertNull(item.rev)
    }

    @Test
    fun `pull 响应缺 changes 与 cursor 取默认`() {
        val resp = Network.json.decodeFromString<PullResponse>("{}")
        assertTrue(resp.changes.isEmpty())
        assertEquals(0L, resp.cursor)
    }

    // ---------- 未知字段忽略 ----------

    @Test
    fun `未知字段（含嵌套对象）忽略不报错`() {
        val item = Network.json.decodeFromString<SyncItem>(
            """{"uuid":"u1","date":"2026-01-01","ai":"x","notified":true,"extra":{"a":1}}""",
        )
        assertEquals("u1", item.uuid)
    }

    // ---------- coerce / lenient 行为边界 ----------

    @Test
    fun `非空字段给 null 时按 coerce 回落默认`() {
        // coerceInputValues=true：done=null 不炸，回落默认 false
        val item = Network.json.decodeFromString<SyncItem>(
            """{"uuid":"u1","date":"2026-01-01","done":null}""",
        )
        assertFalse(item.done)
    }

    @Test
    fun `带引号的数字字段按 lenient 读入`() {
        // isLenient=true：wire 上 remindMinutes 以字符串出现也能解
        val item = Network.json.decodeFromString<SyncItem>(
            """{"uuid":"u1","date":"2026-01-01","remindMinutes":"15"}""",
        )
        assertEquals(15, item.remindMinutes)
    }

    @Test
    fun `类型彻底不符仍抛序列化异常`() {
        // lenient 只放宽字面量书写形式，不救类型错位：对象冒充 Int 必须失败
        val thrown = runCatching {
            Network.json.decodeFromString<SyncItem>(
                """{"uuid":"u1","date":"2026-01-01","remindMinutes":{"x":1}}""",
            )
        }
        assertTrue("类型错位应抛异常", thrown.isFailure)
    }

    // ---------- explicitNulls=false：null 不上线 ----------

    @Test
    fun `invite 为 null 时编码不写出该键`() {
        val wire = Network.json.encodeToString(
            AuthRequest(username = "u", password = "p", deviceName = "d", invite = null),
        )
        assertFalse("invite=null 不上线：$wire", wire.contains("invite"))
    }
}
