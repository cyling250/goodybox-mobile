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
import com.goodybox.mobile.data.remote.SyncItem
import com.goodybox.mobile.data.remote.WaitResponse
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.test.runTest
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import retrofit2.Response

/**
 * 协议 v1.3 §5 合并语义的纯 JVM 单测：LWW、墓碑、无基线定性、applied:false 保持。
 * 假件全部内存实现，不出网络。
 * 补充覆盖（P0）：mirror 墓碑 + task 行崩溃残留的恢复分支；
 * pull/push 响应 serverTime 时钟域校正后的 LWW 判定与推送盖章。
 */
class SyncEngineTest {

    // ---------- 假件 ----------

    private class FakeTaskDao : TaskDao {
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

        override suspend fun countsBetween(start: String, end: String): List<DateCount> =
            map.values.filter { it.date >= start && it.date <= end }
                .groupBy { it.date }
                .map { (d, items) -> DateCount(d, items.size, items.count { it.done }) }

        override fun observeAll(): Flow<List<TaskEntity>> = state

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

    private class FakeMirrorDao : MirrorDao {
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

    private class FakePendingDao : PendingDao {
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

    private class FakePrefs : SyncPrefs {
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

    private class FakeApi : ApiService {
        var pullHandler: (suspend (cursor: Long, limit: Int) -> PullResponse)? = null
        var pushHandler: (suspend (PushRequest) -> PushResponse)? = null
        val pushCalls = mutableListOf<PushRequest>()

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

        override suspend fun wait(cursor: Long): Response<WaitResponse> = Response.success(WaitResponse(cursor))
        override suspend fun health(): Response<OkResponse> = Response.success(OkResponse(true))

        private fun unused(): Response<AuthResponse> =
            Response.error(500, "{}".toResponseBody("application/json".toMediaType()))
    }

    // ---------- 装配与构造器 ----------

    private fun item(
        uuid: String,
        date: String = "2026-12-11",
        title: String = "任务",
        done: Boolean = false,
        time: String = "14:30",
        remindMinutes: Int = 15,
        deleted: Boolean = false,
        updatedAt: Long,
        rev: Long? = null,
    ) = SyncItem(
        uuid = uuid, type = "todo", date = date, title = title, desc = "", text = title,
        done = done, time = time, remindMinutes = remindMinutes, deleted = deleted,
        updatedAt = updatedAt, rev = rev,
    )

    private fun localTask(
        uuid: String,
        title: String = "任务",
        done: Boolean = false,
    ) = TaskEntity(
        uuid = uuid, date = "2026-12-11", title = title, desc = "", text = title,
        done = done, time = "14:30", remindMinutes = 15,
    )

    private fun base(
        uuid: String,
        updatedAt: Long,
        title: String = "任务",
        deleted: Boolean = false,
    ) = MirrorEntity(
        uuid = uuid, date = "2026-12-11", title = title, desc = "", text = title,
        done = false, time = "14:30", remindMinutes = 15, deleted = deleted, updatedAt = updatedAt,
    )

    // ---------- 用例 ----------

    @Test
    fun `首登录全量拉取落库`() = runTest {
        val taskDao = FakeTaskDao()
        val prefs = FakePrefs()
        val api = FakeApi()
        api.pullHandler = { cursor, _ ->
            if (cursor == 0L) {
                PullResponse(
                    listOf(
                        item("aa11", title = "任务A", updatedAt = 1000, rev = 1),
                        item("bb22", title = "任务B", updatedAt = 2000, rev = 2),
                    ),
                    2,
                )
            } else {
                PullResponse(emptyList(), 2)
            }
        }
        val engine = SyncEngine(taskDao, FakeMirrorDao(), FakePendingDao(), prefs, { api })
        engine.reconcile()

        assertEquals(2, taskDao.all().size)
        assertEquals("任务A", taskDao.byUuid("aa11")!!.title)
        assertEquals(2, prefs.cursor)
        assertEquals(0, engine.state.value.pendingCount)
    }

    @Test
    fun `本地新增推送到服务端并落镜像`() = runTest {
        val taskDao = FakeTaskDao()
        val mirrorDao = FakeMirrorDao()
        val pendingDao = FakePendingDao()
        taskDao.upsert(localTask("new01", title = "本地新条目"))
        val api = FakeApi()
        api.pushHandler = { req -> PushResponse(req.items.map { true }, 5) }
        val engine = SyncEngine(taskDao, mirrorDao, pendingDao, FakePrefs(), { api })
        engine.reconcile()

        assertEquals(1, api.pushCalls.size)
        assertEquals("new01", api.pushCalls[0].items[0].uuid)
        assertTrue(api.pushCalls[0].items[0].updatedAt > 0)
        // applied:true → 落镜像、清 pending
        assertEquals("本地新条目", mirrorDao.byUuid("new01")!!.title)
        assertEquals(0, pendingDao.all().size)
        assertEquals(0, engine.state.value.pendingCount)
    }

    @Test
    fun `本地编辑晚于远端时本地胜出`() = runTest {
        val taskDao = FakeTaskDao()
        val mirrorDao = FakeMirrorDao()
        val pendingDao = FakePendingDao()
        taskDao.upsert(localTask("edit1", title = "本地改后"))
        mirrorDao.upsert(base("edit1", updatedAt = 1000, title = "原版"))
        pendingDao.upsert(PendingEntity("edit1", SyncEngine.KIND_EDIT, detectedAt = 5000))
        val api = FakeApi()
        api.pullHandler = { cursor, _ ->
            if (cursor == 0L) {
                PullResponse(listOf(item("edit1", title = "远端旧版", updatedAt = 1000, rev = 3)), 3)
            } else {
                PullResponse(emptyList(), 3)
            }
        }
        api.pushHandler = { req -> PushResponse(req.items.map { true }, 6) }
        val engine = SyncEngine(taskDao, mirrorDao, pendingDao, FakePrefs(), { api })
        engine.reconcile()

        // 远端旧版本不覆盖本地编辑；随后推送本地版本胜出
        assertEquals("本地改后", taskDao.byUuid("edit1")!!.title)
        assertEquals(1, api.pushCalls.size)
        assertEquals("本地改后", api.pushCalls[0].items[0].title)
        assertEquals(0, pendingDao.all().size)
        assertEquals("本地改后", mirrorDao.byUuid("edit1")!!.title)
    }

    @Test
    fun `远端版本更新时远端胜出`() = runTest {
        val taskDao = FakeTaskDao()
        val mirrorDao = FakeMirrorDao()
        val pendingDao = FakePendingDao()
        taskDao.upsert(localTask("conf1", title = "本地旧改"))
        mirrorDao.upsert(base("conf1", updatedAt = 1000, title = "原版"))
        pendingDao.upsert(PendingEntity("conf1", SyncEngine.KIND_EDIT, detectedAt = 2000))
        val api = FakeApi()
        api.pullHandler = { cursor, _ ->
            if (cursor == 0L) {
                PullResponse(listOf(item("conf1", title = "远端新版", updatedAt = 9000, rev = 4)), 4)
            } else {
                PullResponse(emptyList(), 4)
            }
        }
        val engine = SyncEngine(taskDao, mirrorDao, pendingDao, FakePrefs(), { api })
        engine.reconcile()

        // 服务端版本覆盖本地，pending 作废，且无推送
        assertEquals("远端新版", taskDao.byUuid("conf1")!!.title)
        assertEquals("远端新版", mirrorDao.byUuid("conf1")!!.title)
        assertEquals(0, pendingDao.all().size)
        assertTrue(api.pushCalls.isEmpty())
    }

    @Test
    fun `远端墓碑删除本地条目`() = runTest {
        val taskDao = FakeTaskDao()
        val mirrorDao = FakeMirrorDao()
        taskDao.upsert(localTask("kill1"))
        mirrorDao.upsert(base("kill1", updatedAt = 1000))
        val api = FakeApi()
        api.pullHandler = { cursor, _ ->
            if (cursor == 0L) {
                PullResponse(listOf(item("kill1", deleted = true, updatedAt = 3000, rev = 5)), 5)
            } else {
                PullResponse(emptyList(), 5)
            }
        }
        val engine = SyncEngine(taskDao, mirrorDao, FakePendingDao(), FakePrefs(), { api })
        engine.reconcile()

        assertNull(taskDao.byUuid("kill1"))
        assertTrue(mirrorDao.byUuid("kill1")!!.deleted)
        assertEquals(0, engine.state.value.pendingCount)
    }

    @Test
    fun `本地删除已上云条目推送墓碑`() = runTest {
        val taskDao = FakeTaskDao()
        val mirrorDao = FakeMirrorDao()
        taskDao.upsert(localTask("del1"))
        mirrorDao.upsert(base("del1", updatedAt = 1000))
        // 模拟用户本地删除（直删任务行，无 pending）
        taskDao.delete("del1")
        val api = FakeApi()
        api.pushHandler = { req -> PushResponse(req.items.map { true }, 7) }
        val engine = SyncEngine(taskDao, mirrorDao, FakePendingDao(), FakePrefs(), { api })
        engine.reconcile()

        assertEquals(1, api.pushCalls.size)
        assertTrue(api.pushCalls[0].items[0].deleted)
        assertTrue(mirrorDao.byUuid("del1")!!.deleted)
    }

    @Test
    fun `推送 applied false 时保留待推`() = runTest {
        val taskDao = FakeTaskDao()
        val mirrorDao = FakeMirrorDao()
        val pendingDao = FakePendingDao()
        taskDao.upsert(localTask("keep1"))
        val api = FakeApi()
        api.pushHandler = { req -> PushResponse(req.items.map { false }, 3) }
        val engine = SyncEngine(taskDao, mirrorDao, pendingDao, FakePrefs(), { api })
        engine.reconcile()

        // applied:false → pending 保留、镜像不落，等下轮对账先拉后解
        assertEquals(1, api.pushCalls.size)
        assertEquals(1, pendingDao.all().size)
        assertNull(mirrorDao.byUuid("keep1"))
        assertEquals(1, engine.state.value.pendingCount)
    }

    @Test
    fun `离线先增后删从未上云不推送`() = runTest {
        val taskDao = FakeTaskDao()
        // 先增后删，从未上云（无镜像、无 pending）
        taskDao.upsert(localTask("ghost1"))
        taskDao.delete("ghost1")
        val api = FakeApi()
        val engine = SyncEngine(taskDao, FakeMirrorDao(), FakePendingDao(), FakePrefs(), { api })
        engine.reconcile()

        assertTrue(api.pushCalls.isEmpty())
    }

    @Test
    fun `无基线本地条目遇服务端同 uuid 时服务端覆盖`() = runTest {
        val taskDao = FakeTaskDao()
        val mirrorDao = FakeMirrorDao()
        // 本地存在但从未见过服务端版本（无基线）
        taskDao.upsert(localTask("both1", title = "本地版本"))
        val api = FakeApi()
        api.pullHandler = { cursor, _ ->
            if (cursor == 0L) {
                PullResponse(listOf(item("both1", title = "服务端版本", updatedAt = 500, rev = 1)), 1)
            } else {
                PullResponse(emptyList(), 1)
            }
        }
        val engine = SyncEngine(taskDao, mirrorDao, FakePendingDao(), FakePrefs(), { api })
        engine.reconcile()

        // §5.3.b：无基线不判归属，服务端版本无条件落镜像并覆盖本地副本
        assertEquals("服务端版本", taskDao.byUuid("both1")!!.title)
        assertEquals("服务端版本", mirrorDao.byUuid("both1")!!.title)
        assertTrue(api.pushCalls.isEmpty())
    }

    // ---------- P0-2 崩溃恢复分支 ----------

    @Test
    fun `同uuid崩溃残留task行与镜像墓碑被恢复清理`() = runTest {
        val taskDao = FakeTaskDao()
        val mirrorDao = FakeMirrorDao()
        val pendingDao = FakePendingDao()
        // 崩溃残留组合：task 行仍在 + mirror.deleted=true + 无 pending；
        // 内容与墓碑完全一致（旧版 detectPending 内容相等即跳过 → 僵尸条目永久滞留）
        taskDao.upsert(localTask("zom1"))
        mirrorDao.upsert(base("zom1", updatedAt = 1000, deleted = true))
        val api = FakeApi()
        val engine = SyncEngine(taskDao, mirrorDao, pendingDao, FakePrefs(), { api })
        engine.reconcile()

        // 恢复语义：本地 task 行删除（与服务端删除同口径），mirror 墓碑原样保留，不推送
        assertNull(taskDao.byUuid("zom1"))
        val m = mirrorDao.byUuid("zom1")!!
        assertTrue(m.deleted)
        assertEquals(1000, m.updatedAt)
        assertTrue(api.pushCalls.isEmpty())
        assertEquals(0, pendingDao.all().size)
        assertEquals(0, engine.state.value.pendingCount)
    }

    @Test
    fun `僵尸恢复分支不吞并待推送的本地编辑`() = runTest {
        val taskDao = FakeTaskDao()
        val mirrorDao = FakeMirrorDao()
        val pendingDao = FakePendingDao()
        // 同为「task 行 + 镜像墓碑」组合，但 pending EDIT 已声明本地有未推送编辑：
        // 崩溃恢复分支必须让位，交给正常推送 / 服务端 LWW 定胜负
        taskDao.upsert(localTask("zom2", title = "本地新编辑"))
        mirrorDao.upsert(base("zom2", updatedAt = 1000, deleted = true))
        pendingDao.upsert(PendingEntity("zom2", SyncEngine.KIND_EDIT, detectedAt = 5000))
        val api = FakeApi()
        api.pushHandler = { req -> PushResponse(req.items.map { true }, 9) }
        val engine = SyncEngine(taskDao, mirrorDao, pendingDao, FakePrefs(), { api })
        engine.reconcile()

        assertEquals(1, api.pushCalls.size)
        assertTrue(!api.pushCalls[0].items[0].deleted)
        assertEquals("本地新编辑", taskDao.byUuid("zom2")!!.title)
        assertTrue(!mirrorDao.byUuid("zom2")!!.deleted)
        assertEquals(0, pendingDao.all().size)
    }

    // ---------- P0-3 serverTime 时钟域校正 ----------

    @Test
    fun `serverTime偏移学习后本地后编辑在服务端时钟域胜出`() = runTest {
        val taskDao = FakeTaskDao()
        val mirrorDao = FakeMirrorDao()
        val pendingDao = FakePendingDao()
        val api = FakeApi()
        // 服务端时钟比本机快 10 分钟；远端编辑真实发生时刻比本地编辑早 30 秒，
        // 但其服务端盖章换算到本机时钟域是「30 秒之后」——不校正时本端必败（P0 缺陷）。
        // 数值均相对测试起点 t0，断言窗口按最小偏移（600s − 解析耗时）留 25s 余量。
        val t0 = System.currentTimeMillis()
        val serverNow = t0 + 600_000
        val remoteUpdatedAt = t0 + 570_000 // 服务端域；真实时刻 ≈ t0 − 30s
        var pullCalls = 0
        api.pullHandler = { cursor, _ ->
            pullCalls++
            when {
                pullCalls == 1 -> PullResponse(emptyList(), cursor, serverNow) // 空页：仅学习偏移
                pullCalls == 2 -> PullResponse(
                    listOf(item("lww1", title = "远端早一步", updatedAt = remoteUpdatedAt, rev = 1)),
                    1,
                    serverNow,
                )
                else -> PullResponse(emptyList(), 1, serverNow)
            }
        }
        api.pushHandler = { req -> PushResponse(req.items.map { true }, 2, serverNow) }
        val engine = SyncEngine(taskDao, mirrorDao, pendingDao, FakePrefs(), { api })

        // 第一轮：无本地数据，仅从 pull 响应顶层 serverTime 学习偏移（≈ +10 分钟）
        engine.reconcile()
        // 第二轮前发生本地编辑（晚于远端编辑 30 秒）
        taskDao.upsert(localTask("lww1", title = "本地后编辑"))
        mirrorDao.upsert(base("lww1", updatedAt = 100))
        engine.reconcile()

        // detectedAt 已换算进服务端域：远端旧编辑不再覆盖本地后编辑
        assertEquals("本地后编辑", taskDao.byUuid("lww1")!!.title)
        // 推送盖章进入服务端时钟域：严格大于远端戳（服务端将判本端胜出）
        assertEquals(1, api.pushCalls.size)
        assertTrue(api.pushCalls[0].items[0].updatedAt > remoteUpdatedAt)
        assertEquals("本地后编辑", mirrorDao.byUuid("lww1")!!.title)
        assertEquals(0, pendingDao.all().size)
        assertEquals(0, engine.state.value.pendingCount)
    }
}
