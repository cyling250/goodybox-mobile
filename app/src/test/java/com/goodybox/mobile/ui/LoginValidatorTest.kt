package com.goodybox.mobile.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * LoginValidator 分支单测（工单 M2 自 LoginScreen 抽出的纯函数，语义与原屏逐字一致）：
 * 非空校验 → 邀请码 ≥4（仅注册且非空才查）→ 地址 http/https 前缀 + 可解析。
 * 校验次序即错误文案优先级，一并钉住。
 */
class LoginValidatorTest {

    private fun validate(
        serverUrl: String = "https://box.example.com",
        username: String = "alice",
        password: String = "secret",
        isRegister: Boolean = false,
        invite: String = "",
    ): String? = LoginValidator.validate(serverUrl, username, password, isRegister, invite)

    // ---------- 非空校验 ----------

    @Test
    fun `用户名或密码为空报错`() {
        assertEquals("用户名和密码不能为空", validate(username = "  "))
        assertEquals("用户名和密码不能为空", validate(password = ""))
    }

    @Test
    fun `用户名前后空白裁剪后非空即通过`() {
        assertNull(validate(username = "  alice "))
    }

    @Test
    fun `空校验优先于其余检查`() {
        // 用户名为空 + 地址也坏：报非空错误（先查非空）
        assertEquals(
            "用户名和密码不能为空",
            validate(username = "", serverUrl = "坏地址"),
        )
    }

    // ---------- 邀请码 ----------

    @Test
    fun `注册且邀请码不足 4 位报错`() {
        assertEquals("邀请码看起来不对，请核对后重试", validate(isRegister = true, invite = "ab1"))
        assertEquals("邀请码看起来不对，请核对后重试", validate(isRegister = true, invite = " ab1 "))
    }

    @Test
    fun `注册邀请码恰好 4 位通过`() {
        assertNull(validate(isRegister = true, invite = "ab12"))
    }

    @Test
    fun `注册邀请码留空放行`() {
        // 邀请码是可选项：留空不拦
        assertNull(validate(isRegister = true, invite = ""))
        assertNull(validate(isRegister = true, invite = "   "))
    }

    @Test
    fun `登录模式不查邀请码`() {
        // 短邀请码在登录模式下不拦（字段仅注册时出现）
        assertNull(validate(isRegister = false, invite = "a"))
    }

    @Test
    fun `邀请码校验先于地址校验`() {
        assertEquals(
            "邀请码看起来不对，请核对后重试",
            validate(isRegister = true, invite = "ab", serverUrl = "坏地址"),
        )
    }

    // ---------- 服务器地址 ----------

    @Test
    fun `地址无协议前缀报错`() {
        assertEquals(
            "服务器地址无效，需以 http:// 或 https:// 开头且可解析",
            validate(serverUrl = "box.example.com"),
        )
        assertEquals(
            "服务器地址无效，需以 http:// 或 https:// 开头且可解析",
            validate(serverUrl = "ftp://box.example.com"),
        )
    }

    @Test
    fun `地址带前缀但解析失败报错`() {
        assertEquals(
            "服务器地址无效，需以 http:// 或 https:// 开头且可解析",
            validate(serverUrl = "http://"),
        )
    }

    @Test
    fun `合法地址（含前后空白）通过`() {
        assertNull(validate(serverUrl = "http://192.168.1.10:8080"))
        assertNull(validate(serverUrl = "  https://box.example.com/base  "))
    }
}
