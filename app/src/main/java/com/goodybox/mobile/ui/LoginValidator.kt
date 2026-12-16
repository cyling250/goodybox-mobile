package com.goodybox.mobile.ui

import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

/**
 * 登录/注册表单校验（工单 M2 自 LoginScreen 原地抽出，语义逐字保持）：
 * 非空 → 邀请码 ≥4（仅注册且非空时查）→ 地址 http/https 前缀 + 可解析。
 * 返回 null = 校验通过；否则返回应展示的错误文案。
 */
object LoginValidator {

    fun validate(
        serverUrl: String,
        username: String,
        password: String,
        isRegister: Boolean,
        invite: String,
    ): String? {
        if (username.isBlank() || password.isBlank()) {
            return "用户名和密码不能为空"
        }
        if (isRegister && invite.isNotBlank() && invite.trim().length < 4) {
            return "邀请码看起来不对，请核对后重试"
        }
        // 工单 M1：地址提交前就地校验（坏地址曾致 rebuildNetwork 崩溃并落盘成启动循环）。
        // 不合格直接走 error 文案通道：不落盘、不重建网络、不发请求
        val url = serverUrl.trim()
        val urlValid = (url.startsWith("http://") || url.startsWith("https://")) &&
            runCatching { url.toHttpUrlOrNull() }.getOrNull() != null
        if (!urlValid) {
            return "服务器地址无效，需以 http:// 或 https:// 开头且可解析"
        }
        return null
    }
}
