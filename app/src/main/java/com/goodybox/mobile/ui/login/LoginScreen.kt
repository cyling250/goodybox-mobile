package com.goodybox.mobile.ui.login

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.goodybox.mobile.Graph
import com.goodybox.mobile.data.prefs.UserPrefs
import com.goodybox.mobile.data.remote.ApiException
import com.goodybox.mobile.data.remote.AuthRequest
import com.goodybox.mobile.data.remote.LoginExpiredException
import com.goodybox.mobile.data.remote.Network
import com.goodybox.mobile.ui.theme.GoodyMotion
import kotlinx.coroutines.launch
import java.io.IOException

/**
 * 登录/注册（PRD §7.2.1）：服务器地址（默认预填）、用户名、密码、
 * 邀请码（仅注册）、设备名（自动生成可改）。
 */
@Composable
fun LoginScreen(onLoggedIn: () -> Unit) {
    val scope = rememberCoroutineScope()
    val prefs = Graph.prefs

    var serverUrl by remember { mutableStateOf(UserPrefs.DEFAULT_SERVER_URL) }
    var username by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var invite by remember { mutableStateOf("") }
    var deviceName by remember { mutableStateOf("") }
    var isRegister by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(Unit) {
        serverUrl = prefs.serverUrl()
        deviceName = prefs.deviceName()
    }

    fun submit() {
        val name = username.trim()
        val pass = password
        if (name.isBlank() || pass.isBlank()) {
            error = "用户名和密码不能为空"
            return
        }
        if (isRegister && invite.isNotBlank() && invite.trim().length < 4) {
            error = "邀请码看起来不对，请核对后重试"
            return
        }
        scope.launch {
            busy = true
            error = null
            try {
                val device = deviceName.trim().ifBlank { prefs.defaultDeviceName() }
                val request = AuthRequest(
                    username = name,
                    password = pass,
                    deviceName = device,
                    invite = invite.trim().takeIf { isRegister && it.isNotBlank() },
                )
                val resp = if (isRegister) {
                    Network.call { Graph.api.register(request) }
                } else {
                    Network.call { Graph.api.login(request) }
                }
                prefs.saveSession(serverUrl.trim(), resp.token, resp.deviceId, name)
                prefs.setDeviceName(device)
                Graph.setSession(resp.token)
                Graph.rebuildNetwork() // baseUrl 可能已改，重建网络层
                Graph.engine.onLoggedIn()
                onLoggedIn()
            } catch (e: LoginExpiredException) {
                // 登录失败的 401 文案是「用户名或密码错误」，直接展示
                error = e.message
            } catch (e: ApiException) {
                error = e.message
            } catch (e: IOException) {
                error = "网络错误：${e.message ?: "无法连接服务器"}"
            } finally {
                busy = false
            }
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 28.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Spacer(Modifier.height(72.dp))
        Text(
            text = if (isRegister) "注册新账号" else "登录 GoodyBox",
            style = MaterialTheme.typography.headlineMedium,
            fontWeight = FontWeight.Bold,
        )
        Text(
            text = "与桌面端、云端同步待办",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(16.dp))
        OutlinedTextField(
            value = serverUrl,
            onValueChange = { serverUrl = it },
            label = { Text("服务器地址") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        OutlinedTextField(
            value = username,
            onValueChange = { username = it },
            label = { Text("用户名") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        OutlinedTextField(
            value = password,
            onValueChange = { password = it },
            label = { Text("密码") },
            singleLine = true,
            visualTransformation = PasswordVisualTransformation(),
            modifier = Modifier.fillMaxWidth(),
        )
        // 邀请码字段出入场走 token 曲线（T-146）：展开 360ms 减速、收起 180ms 加速
        AnimatedVisibility(
            visible = isRegister,
            enter = expandVertically(
                animationSpec = tween(GoodyMotion.BASE, easing = GoodyMotion.Decel),
            ) + fadeIn(tween(GoodyMotion.BASE, easing = GoodyMotion.Decel)),
            exit = shrinkVertically(
                tween(GoodyMotion.FAST, easing = GoodyMotion.Exit),
            ) + fadeOut(tween(GoodyMotion.FAST, easing = GoodyMotion.Exit)),
        ) {
            OutlinedTextField(
                value = invite,
                onValueChange = { invite = it },
                label = { Text("邀请码（仅注册需要）") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
        }
        OutlinedTextField(
            value = deviceName,
            onValueChange = { deviceName = it },
            label = { Text("设备名") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        Button(
            onClick = { submit() },
            enabled = !busy,
            shape = RoundedCornerShape(14.dp),
            modifier = Modifier.fillMaxWidth().height(52.dp),
        ) {
            if (busy) {
                CircularProgressIndicator(modifier = Modifier.height(20.dp), strokeWidth = 2.dp)
            } else {
                Text(if (isRegister) "注册并登录" else "登录")
            }
        }
        TextButton(
            onClick = {
                isRegister = !isRegister
                error = null
            },
        ) {
            Text(if (isRegister) "已有账号？去登录" else "没有账号？去注册")
        }
        error?.let {
            Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium)
        }
    }
}
