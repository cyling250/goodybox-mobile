package com.goodybox.mobile.data.repo

import android.content.Context
import com.goodybox.mobile.data.db.AppDatabase
import com.goodybox.mobile.data.db.DateCount
import com.goodybox.mobile.data.db.TaskEntity
import com.goodybox.mobile.remind.ReminderScheduler
import com.goodybox.mobile.widget.WidgetsUpdater
import kotlinx.coroutines.flow.Flow
import java.security.SecureRandom

/** 任务读写门面：落库 → 重排提醒 → 触发同步（3s 防抖），单一出口保证三件事不漏 */
class TaskRepository(
    private val db: AppDatabase,
    private val engine: SyncEngine,
    private val appContext: Context,
) {
    fun observeDate(date: String): Flow<List<TaskEntity>> = db.taskDao().observeOnDate(date)

    fun observeCounts(start: String, end: String): Flow<List<DateCount>> = db.taskDao().observeCounts(start, end)

    suspend fun save(
        date: String,
        uuid: String?,
        title: String,
        desc: String,
        done: Boolean,
        time: String,
        remindMinutes: Int,
    ) {
        val entity = TaskEntity(
            uuid = uuid ?: newUuid(),
            date = date,
            title = title,
            desc = desc,
            // 协议 §3：text 为正文兜底展示口径——空标题取简介，全空取日期占位
            text = listOf(title, desc).firstOrNull { it.isNotBlank() } ?: "",
            done = done,
            time = time,
            remindMinutes = remindMinutes,
        )
        db.taskDao().upsert(entity)
        afterChange()
    }

    suspend fun toggleDone(uuid: String) {
        val t = db.taskDao().byUuid(uuid) ?: return
        val next = if (t.done) {
            // 对齐桌面：取消完成不重置 notified（防过期补弹，桌面 CalendarTodoPanel.cpp
            // toggleDone 同款注释）。边角：提醒时刻已过的条目取消完成后不会再提醒
            // （notified 保持 true，补弹/闹钟均被挡）——与桌面行为一致，不另设口径。
            t.copy(done = false)
        } else {
            t.copy(done = true)
        }
        android.util.Log.i(TAG, "toggleDone uuid=$uuid: ${t.done} → ${next.done}")
        db.taskDao().upsert(next)
        afterChange()
    }

    suspend fun delete(uuid: String) {
        android.util.Log.i(TAG, "delete uuid=$uuid")
        db.taskDao().delete(uuid)
        afterChange()
    }

    private suspend fun afterChange() {
        ReminderScheduler.recomputeAll(appContext)
        WidgetsUpdater.refreshAll(appContext)
        engine.requestSync()
    }

    /** 与桌面同口径：8 位 hex 条目 id（协议 §3 uuid 命名空间） */
    private fun newUuid(): String {
        val bytes = ByteArray(4)
        SECURE_RANDOM.nextBytes(bytes)
        return bytes.joinToString("") { "%02x".format(it) }
    }

    private companion object {
        const val TAG = "goodybox-repo"

        /** SecureRandom 单例（线程安全复用），避免每次生成 id 都新建 */
        val SECURE_RANDOM = SecureRandom()
    }
}
