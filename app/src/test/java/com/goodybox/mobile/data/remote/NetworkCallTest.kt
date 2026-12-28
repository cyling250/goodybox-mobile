package com.goodybox.mobile.data.remote

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.test.runTest
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import retrofit2.Response
import java.io.IOException

/**
 * Network.call 响应收口单测（工单 M2）：401→LoginExpiredException、其余非 2xx→
 * ApiException(code)、2xx 透传 body、空体兜底、坏响应体/解码异常→ApiException(0)、
 * IOException 与取消原样上抛。retrofit2.Response 全部内存构造，不出网络。
 */
class NetworkCallTest {

    private fun errBody(json: String) = json.toResponseBody("application/json".toMediaType())

    @Test
    fun `2xx 成功响应透传 body`() = runTest {
        assertEquals("ok", Network.call { Response.success("ok") })
    }

    @Test
    fun `401 抛 LoginExpiredException 且透传服务端文案`() = runTest {
        val e = runCatching {
            Network.call { Response.error<OkResponse>(401, errBody("""{"error":"token 已失效"}""")) }
        }.exceptionOrNull()
        assertTrue("应抛 LoginExpiredException，实际 $e", e is LoginExpiredException)
        assertEquals("token 已失效", e!!.message)
    }

    @Test
    fun `401 无错误文案时用默认提示`() = runTest {
        val e = runCatching {
            Network.call { Response.error<OkResponse>(401, errBody("")) }
        }.exceptionOrNull()
        assertTrue(e is LoginExpiredException)
        assertEquals("登录已失效，请重新登录", e!!.message)
    }

    @Test
    fun `404 抛 ApiException 且 code 与文案正确`() = runTest {
        val e = runCatching {
            Network.call { Response.error<OkResponse>(404, errBody("""{"error":"not found"}""")) }
        }.exceptionOrNull()
        assertTrue("应抛 ApiException，实际 $e", e is ApiException)
        assertEquals(404, (e as ApiException).code)
        assertEquals("not found", e.message)
    }

    @Test
    fun `429 且错误体坏 JSON 时用兜底文案`() = runTest {
        val e = runCatching {
            Network.call { Response.error<OkResponse>(429, errBody("<html>busy</html>")) }
        }.exceptionOrNull()
        assertTrue(e is ApiException)
        assertEquals(429, (e as ApiException).code)
        assertEquals("请求失败（HTTP 429）", (e as ApiException).message)
    }

    @Test
    fun `2xx 空体按业务错误兜底`() = runTest {
        val e = runCatching {
            Network.call { Response.success<OkResponse?>(null) }
        }.exceptionOrNull()
        assertTrue(e is ApiException)
        assertEquals(200, (e as ApiException).code) // 以实际实现为准：成功态 code 原样携带
        assertEquals("响应为空（HTTP 200）", (e as ApiException).message)
    }

    @Test
    fun `响应体坏 JSON（解码异常）收进 ApiException_0 兜底`() = runTest {
        val e = runCatching {
            // 模拟转换器解码失败：块内抛协议契约外异常（如 SerializationException）
            Network.call<String> { throw IllegalStateException("Expected START_OBJECT but was STRING") }
        }.exceptionOrNull()
        assertTrue(e is ApiException)
        assertEquals(0, (e as ApiException).code)
        assertEquals("响应格式异常：Expected START_OBJECT but was STRING", (e as ApiException).message)
    }

    @Test
    fun `IOException 原样透传不做包装`() = runTest {
        val io = IOException("连接被重置")
        val e = runCatching {
            Network.call<String> { throw io }
        }.exceptionOrNull()
        assertSame(io, e)
    }

    @Test
    fun `取消异常原样上抛不被吞`() = runTest {
        val ce = CancellationException("scope 已取消")
        val e = runCatching {
            Network.call<String> { throw ce }
        }.exceptionOrNull()
        assertSame(ce, e)
    }
}
