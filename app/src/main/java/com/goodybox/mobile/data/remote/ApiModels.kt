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
    val cipher: String = "",
    val deleted: Boolean = false,
    @SerialName("updated_at") val updatedAt: Long = 0,
    val rev: Long? = null,
)

@Serializable
data class PullResponse(val changes: List<SyncItem> = emptyList(), val cursor: Long = 0)

@Serializable
data class PushRequest(val items: List<SyncItem>)

@Serializable
data class PushResponse(val applied: List<Boolean> = emptyList(), val cursor: Long = 0)

@Serializable
data class OkResponse(val ok: Boolean = true)

@Serializable
data class WaitResponse(val cursor: Long = 0)

@Serializable
data class ErrorBody(val error: String = "")

@Serializable
data class UpdateManifest(
    val platform: String = "android",
    val version: String = "",
    val versionCode: Int = 0,
    val filename: String = "",
    val sha256: String = "",
    val size: Long = 0,
    val notes: String = "",
    val publishedAt: String = "",
    val downloadPath: String = "",
)

@Serializable
data class CreateRelayJobRequest(
    val id: String,
    val payload: String,
    val encrypted: Boolean = false,
)

@Serializable
data class RelayJobDto(
    val id: String,
    val status: String = "pending",
    val encrypted: Boolean = false,
    val commandPayload: String = "",
    val resultPayload: String = "",
    val errorMsg: String = "",
    val sourceDeviceId: Long = 0,
    val workerDeviceId: Long = 0,
    val createdAt: Long = 0,
    val updatedAt: Long = 0,
    val expiresAt: Long = 0,
)

@Serializable
data class RelayJobListResponse(
    val jobs: List<RelayJobDto> = emptyList(),
    val latestUpdatedAt: Long = 0,
)

@Serializable
data class RelayWaitResponse(
    val latestUpdatedAt: Long = 0,
    val pendingCount: Int = 0,
)
