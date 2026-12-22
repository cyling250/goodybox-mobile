package com.goodybox.mobile.data.repo

import com.goodybox.mobile.data.db.DateCount
import com.goodybox.mobile.data.db.MirrorDao
import com.goodybox.mobile.data.db.MirrorEntity
import com.goodybox.mobile.data.db.PendingDao
import com.goodybox.mobile.data.db.PendingEntity
import com.goodybox.mobile.data.db.TaskDao
import com.goodybox.mobile.data.db.TaskEntity
import com.goodybox.mobile.data.prefs.SyncPrefs
import com.goodybox.mobile.data.remote.ApiService
import com.goodybox.mobile.data.remote.AuthRequest
import com.goodybox.mobile.data.remote.AuthResponse
import com.goodybox.mobile.data.remote.DevicesResponse
import com.goodybox.mobile.data.remote.EmptyBody
import com.goodybox.mobile.data.remote.OkResponse
import com.goodybox.mobile.data.remote.PasswordRequest
import com.goodybox.mobile.data.remote.PullResponse
import com.goodybox.mobile.data.remote.PushRequest
import com.goodybox.mobile.data.remote.PushResponse
import com.goodybox.mobile.data.remote.UpdateManifest
import com.goodybox.mobile.data.remote.WaitResponse
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.ResponseBody.Companion.toResponseBody
import retrofit2.Response

/**
 * 同步引擎单测共用的内存假件（工单 M2 自 SyncEngineTest 原样抽出，三 DAO + Prefs + API）。
 * 假件全部内存实现，不出网络；FakeApi 默认行为与抽出前逐字一致。
 */
internal class FakeTaskDao : TaskDao {
    val map = LinkedHashMap<String, TaskEntity>()
    private val state = MutableStateFlow<List<TaskEntity>>(emptyList())

    private fun refresh() {
        state.value = map.values.toList()
    }

    override fun observeOnDate(date: String): Flow<List<TaskEntity>> =
        state.map { list -> list.filter { it.date == date } }

    override fun observeCounts(start: String, end: String): Flow<List<DateCount>> =
        state.map { list ->
            list.groupBy { it.date }.map { (d, items) ->
                DateCount(d, items.size, items.count { it.done })
            }
        }

    override suspend fun all(): List<TaskEntity> = map.values.toList()
    override suspend fun byUuid(uuid: String): TaskEntity? = map[uuid]
    override suspend fun upsert(task: TaskEntity) {
        map[task.uuid] = task
        refresh()
    }

    override suspend fun delete(uuid: String) {
        map.remove(uuid)
        refresh()
    }

    override suspend fun deleteAll() {
        map.clear()
        refresh()
    }

    override suspend fun markNotified(uuid: String) {
        map[uuid]?.let { map[uuid] = it.copy(notified = true) }
        refresh()
    }
}

internal class FakeMirrorDao : MirrorDao {
    val map = LinkedHashMap<String, MirrorEntity>()
    override suspend fun all(): List<MirrorEntity> = map.values.toList()
    override suspend fun byUuid(uuid: String): MirrorEntity? = map[uuid]
    override suspend fun upsert(entity: MirrorEntity) {
        map[entity.uuid] = entity
    }

    override suspend fun delete(uuid: String) {
        map.remove(uuid)
    }

    override suspend fun deleteAll() = map.clear()
}

internal class FakePendingDao : PendingDao {
    val map = LinkedHashMap<String, PendingEntity>()
    override suspend fun all(): List<PendingEntity> = map.values.toList()
    override suspend fun byUuid(uuid: String): PendingEntity? = map[uuid]
    override suspend fun upsert(entity: PendingEntity) {
        map[entity.uuid] = entity
    }

    override suspend fun delete(uuid: String) {
        map.remove(uuid)
    }

    override suspend fun deleteAll() = map.clear()
}

internal class FakePrefs : SyncPrefs {
    var tok: String? = "test-token"
    var cursor = 0L
    var last = 0L
    override suspend fun token(): String? = tok
    override suspend fun syncCursor(): Long = cursor
    override suspend fun setSyncCursor(v: Long) {
        cursor = v
    }

    override suspend fun lastSyncAt(): Long = last
    override suspend fun setLastSyncAt(v: Long) {
        last = v
    }
}

internal class FakeApi : ApiService {
    var pullHandler: (suspend (cursor: Long, limit: Int) -> PullResponse)? = null
    var pushHandler: (suspend (PushRequest) -> PushResponse)? = null
    val pushCalls = mutableListOf<PushRequest>()

    // 工单 M2 新增（waitLoop 测试用）；不设置时默认行为与抽出前一致
    var waitHandler: (suspend (cursor: Long) -> WaitResponse)? = null
    val waitCalls = mutableListOf<Long>()

    override suspend fun register(body: AuthRequest): Response<AuthResponse> = unused()
    override suspend fun login(body: AuthRequest): Response<AuthResponse> = unused()
    override suspend fun logout(body: EmptyBody): Response<OkResponse> = Response.success(OkResponse(true))
    override suspend fun changePassword(body: PasswordRequest): Response<AuthResponse> = unused()
    override suspend fun devices(): Response<DevicesResponse> = Response.success(DevicesResponse())
    override suspend fun revokeDevice(id: String): Response<OkResponse> = Response.success(OkResponse(true))

    override suspend fun pull(cursor: Long, limit: Int): Response<PullResponse> =
        Response.success(pullHandler?.invoke(cursor, limit) ?: PullResponse(emptyList(), cursor))

    override suspend fun push(body: PushRequest): Response<PushResponse> {
        pushCalls += body
        return Response.success(pushHandler?.invoke(body) ?: PushResponse(body.items.map { true }, 0))
    }

    override suspend fun wait(cursor: Long): Response<WaitResponse> {
        waitCalls += cursor
        val handled = waitHandler?.invoke(cursor)
        return Response.success(handled ?: WaitResponse(cursor))
    }

    override suspend fun health(): Response<OkResponse> = Response.success(OkResponse(true))

    override suspend fun latestUpdate(platform: String): Response<UpdateManifest> =
        Response.error(404, """{"error":"暂无可用更新"}""".toResponseBody("application/json".toMediaType()))

    override suspend fun createRelayJob(
        body: com.goodybox.mobile.data.remote.CreateRelayJobRequest,
    ): Response<com.goodybox.mobile.data.remote.RelayJobDto> =
        Response.success(com.goodybox.mobile.data.remote.RelayJobDto(id = body.id, commandPayload = body.payload, encrypted = body.encrypted))

    override suspend fun listRelayJobs(
        limit: Int,
    ): Response<com.goodybox.mobile.data.remote.RelayJobListResponse> =
        Response.success(com.goodybox.mobile.data.remote.RelayJobListResponse())

    override suspend fun waitRelay(
        since: Long,
        role: String,
    ): Response<com.goodybox.mobile.data.remote.RelayWaitResponse> =
        Response.success(com.goodybox.mobile.data.remote.RelayWaitResponse(since, 0))

    private fun unused(): Response<AuthResponse> =
        Response.error(500, "{}".toResponseBody("application/json".toMediaType()))
}
