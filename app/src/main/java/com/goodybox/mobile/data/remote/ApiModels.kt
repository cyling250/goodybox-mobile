package com.goodybox.mobile.data.remote

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
data class AuthRequest(
    val username: String,
    val password: String,
    val deviceName: String,
    val invite: String? = null, // 仅注册携带；explicitNulls=false 时不上线
)

@Serializable
data class AuthResponse(val token: String, val deviceId: String)

/** logout 必须发 `{}` 体（服务端对无 body POST 误判 413，桌面端同款教训） */
@Serializable
data object EmptyBody

@Serializable
data class PasswordRequest(val oldPassword: String, val newPassword: String)

@Serializable
data class DeviceInfo(val id: String, val name: String, val lastSeen: Long)

@Serializable
data class DevicesResponse(val devices: List<DeviceInfo> = emptyList())

/**
 * 同步条目（协议 v1.3 §3）。wire 字段 updated_at；rev 仅 pull 返回，推送时忽略。
 * 桌面不同步的 ai/notified 字段两端都不得搬上协议。
 */
@Serializable
data class SyncItem(
    val uuid: String,
    val type: String = "todo",
    val date: String,
    val title: String = "",
    val desc: String = "",
    val text: String = "",
    val done: Boolean = false,
    val time: String = "",
    val remindMinutes: Int = -1,
    val deleted: Boolean = false,
    @SerialName("updated_at") val updatedAt: Long = 0,
    val rev: Long? = null,
)

/** v1.3 加法式扩展：pull/push 响应顶层新增 serverTime（epoch 毫秒，服务端当前时间）；
 *  旧服务端无此字段 → 反序列化为 null，客户端保持旧行为 */
@Serializable
data class PullResponse(
    val changes: List<SyncItem> = emptyList(),
    val cursor: Long = 0,
    val serverTime: Long? = null,
)

@Serializable
data class PushRequest(val items: List<SyncItem>)

@Serializable
data class PushResponse(
    val applied: List<Boolean> = emptyList(),
    val cursor: Long = 0,
    val serverTime: Long? = null,
)

@Serializable
data class OkResponse(val ok: Boolean = true)

@Serializable
data class WaitResponse(val cursor: Long = 0)

@Serializable
data class ErrorBody(val error: String = "")
