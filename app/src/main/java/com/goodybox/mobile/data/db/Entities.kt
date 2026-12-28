package com.goodybox.mobile.data.db

import androidx.room.Entity
import androidx.room.PrimaryKey

/** 本地任务（只存活条目；删除以移除行表达，墓碑保留在 mirror） */
@Entity(tableName = "tasks")
data class TaskEntity(
    @PrimaryKey val uuid: String,
    val date: String, // yyyy-MM-dd
    val title: String,
    val desc: String,
    val text: String, // 正文（兜底展示）
    val done: Boolean,
    val time: String, // HH:mm；空 = 全天、不参与提醒
    val remindMinutes: Int, // -1 跟随默认 / 0 不提醒 / 1..720
    val notified: Boolean = false, // 提醒已弹标记，设备本地态，不同步（协议 §3）
    val rev: Long? = null, // 最近一次同步到的账号级 rev（诊断用）
)

/** 上次同步完成的服务端条目副本（含墓碑），协议 v1.3 §5 的镜像基线 */
@Entity(tableName = "mirror")
data class MirrorEntity(
    @PrimaryKey val uuid: String,
    val date: String,
    val title: String,
    val desc: String,
    val text: String,
    val done: Boolean,
    val time: String,
    val remindMinutes: Int,
    val deleted: Boolean,
    val updatedAt: Long,
)

/** 待推送登记：EDIT=本地新增/编辑，DELETE=已上云条目的本地删除 */
@Entity(tableName = "pending")
data class PendingEntity(
    @PrimaryKey val uuid: String,
    val kind: String, // KIND_EDIT | KIND_DELETE
    val detectedAt: Long, // 首次检出时刻 ≈ 编辑时刻，LWW 依据（协议 §5.2）；服务端时钟域（SyncEngine 观测偏移校正；升级前旧数据为本地域，不迁移）
)
