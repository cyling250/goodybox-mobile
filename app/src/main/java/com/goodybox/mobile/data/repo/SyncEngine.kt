package com.goodybox.mobile.data.repo

import com.goodybox.mobile.data.crypto.E2eeCrypto
import com.goodybox.mobile.data.db.MirrorDao
import com.goodybox.mobile.data.db.MirrorEntity
import com.goodybox.mobile.data.db.PendingDao
import com.goodybox.mobile.data.db.PendingEntity
import com.goodybox.mobile.data.db.TaskDao
import com.goodybox.mobile.data.db.TaskEntity
import com.goodybox.mobile.data.prefs.SyncPrefs
import com.goodybox.mobile.data.remote.ApiException
import com.goodybox.mobile.data.remote.ApiService
import com.goodybox.mobile.data.remote.LoginExpiredException
import com.goodybox.mobile.data.remote.Network
import com.goodybox.mobile.data.remote.PushRequest
import com.goodybox.mobile.data.remote.SyncItem
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.IOException

data class SyncState(
    val syncing: Boolean = false,
    val lastSyncAt: Long = 0,
    val pendingCount: Int = 0,
    val lastError: String? = null,
)

/**
 * 同步引擎——协议唯一真源 `server/docs/protocol.md` v1.3 §5 的移动端实现（与桌面同语义）：
 * 镜像基线 + 账号级单调游标 + 条目级 LWW；本地变更两段式（有基线判归属记 pending，
 * 无基线不判时间戳、等拉取后定性）；对账次序 = 检测 → 分页拉取 → 定性 → 推送。
 */
class SyncEngine(
    private val taskDao: TaskDao,
    private val mirrorDao: MirrorDao,
    private val pendingDao: PendingDao,
    private val prefs: SyncPrefs,
    private val apiProvider: () -> ApiService,
    /** 对账成功后的钩子（生产装配 = 重排提醒闹钟；测试 = 空实现） */
    private val onSyncApplied: suspend () -> Unit = {},
) {
    companion object {
        const val KIND_EDIT = "EDIT"
        const val KIND_DELETE = "DELETE"
        private const val TAG = "goodybox-sync"
        private const val PUSH_BATCH = 100
        private const val DEBOUNCE_MS = 3_000L
        // 与桌面端唤醒通道对齐（5s→10s→20s→40s→60s），切网恢复秒级重连
        private const val BACKOFF_START_MS = 5_000L
        private const val BACKOFF_CAP_MS = 60_000L
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val mutex = Mutex()

    private val _state = MutableStateFlow(SyncState())
    val state: StateFlow<SyncState> = _state.asStateFlow()

    /** 工单 M1：外部收口写入（Graph 网络回退 / UI 兜底），复用 lastError 呈现通道 */
    fun reportError(message: String) {
        _state.update { it.copy(lastError = message) }
    }

    /** 登录失效信号（协议 §1：收到 401 即终止同步会话），UI 层导回登录页 */
    val loginExpired = MutableSharedFlow<Unit>(extraBufferCapacity = 1, onBufferOverflow = BufferOverflow.DROP_OLDEST)

    private val localChanges = MutableSharedFlow<Unit>(extraBufferCapacity = 1, onBufferOverflow = BufferOverflow.DROP_OLDEST)

    private var waitJob: Job? = null
    private var debounceJob: Job? = null

    init {
        scope.launch {
            localChanges.collect {
                debounceJob?.cancel()
                debounceJob = scope.launch {
                    delay(DEBOUNCE_MS)
                    reconcile()
                }
            }
        }
    }

    /** 本地变更后调用（3s 防抖对账） */
    fun requestSync() {
        localChanges.tryEmit(Unit)
    }

    /** 立即对账（登录后首拉、下拉刷新、立即同步按钮） */
    suspend fun requestSyncNow() {
        reconcile()
    }

    /** 登录成功后调用：游标归零全量拉起（首同步以服务端为准）+ 启动长轮询 */
    suspend fun onLoggedIn() {
        prefs.setSyncCursor(0)
        prefs.setLastSyncAt(0)
        reconcile()
        startWaitLoop()
    }

    fun startWaitLoop() {
        if (waitJob?.isActive == true) return
        waitJob = scope.launch { waitLoop() }
    }

    /** 登出/登录失效时停掉本进程内全部同步协程 */
    fun stopAll() {
        waitJob?.cancel()
        waitJob = null
        debounceJob?.cancel()
        debounceJob = null
    }

    /** 换账号/登出：清空本地三表与游标（wipe 后提醒闹钟一并撤销） */
    suspend fun wipeLocalData() {
        stopAll()
        mutex.withLock {
            taskDao.deleteAll()
            mirrorDao.deleteAll()
            pendingDao.deleteAll()
        }
        prefs.setSyncCursor(0)
        prefs.setLastSyncAt(0)
        _state.value = SyncState()
        onSyncApplied()
    }

    private suspend fun waitLoop() {
        var backoffMs = BACKOFF_START_MS
        while (scope.isActive) {
            if (prefs.token().isNullOrBlank()) return
            try {
                val cursor = prefs.syncCursor()
                val resp = Network.call { apiProvider().wait(cursor) }
                backoffMs = BACKOFF_START_MS
                if (resp.cursor > cursor) reconcile()
                // 相同 → 原地重挂（协议 §4.4）
            } catch (e: LoginExpiredException) {
                loginExpired.tryEmit(Unit)
                stopAll()
                return
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // T-147 修复：原只捕 IOException——服务端 5xx/重启走 ApiException
                // （RuntimeException 系）会把长轮询协程整个杀死，之后只剩 15 分钟
                // 兜底 Worker（「跨端同步有时十几分钟」的元凶）。现在任何异常都
                // 指数退避重挂，循环不死（协议 §4.4 / 设计 §2.5）
                delay(backoffMs)
                backoffMs = (backoffMs * 2).coerceAtMost(BACKOFF_CAP_MS)
            }
        }
    }

    suspend fun reconcile() {
        mutex.withLock {
            if (prefs.token().isNullOrBlank()) return
            _state.update { it.copy(syncing = true) }
            try {
                android.util.Log.i(TAG, "对账开始 cursor=${prefs.syncCursor()}")
                detectPending(System.currentTimeMillis())
                pullAll()
                qualifyOrphans()
                pushPending()
                val now = System.currentTimeMillis()
                prefs.setLastSyncAt(now)
                _state.update {
                    // pendingCount 按表实况：applied:false 保留的条目也要如实呈现
                    it.copy(lastError = null, lastSyncAt = now, pendingCount = pendingDao.all().size)
                }
                android.util.Log.i(TAG, "对账完成 cursor=${prefs.syncCursor()} 待推=${pendingDao.all().size}")
                // 远端变更落库后重排本地提醒（新待办、时间变更都可能带来新闹钟）
                onSyncApplied()
            } catch (e: LoginExpiredException) {
                stopAll()
                _state.update { it.copy(lastError = "登录已失效，请重新登录") }
                loginExpired.tryEmit(Unit)
            } catch (e: ApiException) {
                // T-147：服务端 4xx/5xx（重启/网关超时）按业务错误呈现，不外泄——
                // 原实现只捕 IOException，ApiException 外抛会杀死调用协程
                _state.update { it.copy(lastError = e.message ?: "服务器错误", pendingCount = pendingDao.all().size) }
            } catch (e: IOException) {
                _state.update { it.copy(lastError = e.message ?: "网络错误", pendingCount = pendingDao.all().size) }
            } catch (e: CancellationException) {
                throw e // 协程取消照常上抛，不被下面的兜底吞掉
            } catch (e: Exception) {
                // 工单 M1：未预期 RuntimeException（DAO/解码竞态等）不外泄击穿调用方
                // （MainActivity 的 LaunchedEffect 等），收进 lastError 呈现
                android.util.Log.e(TAG, "对账未预期异常", e)
                _state.update {
                    it.copy(lastError = "同步异常：${e.message ?: e.javaClass.simpleName}", pendingCount = pendingDao.all().size)
                }
            } finally {
                _state.update { it.copy(syncing = false) }
            }
        }
    }

    /**
     * §5.2 本地变更检测（两段式）：
     * 有基线且内容不一致（忽略 notified 本地态）→ EDIT；基线存活而本地消失 → DELETE。
     * detectedAt 只在首次检出时落一次（≈ 编辑时刻，LWW 依据）；无基线条目此处不动。
     */
    private suspend fun detectPending(now: Long) {
        val tasks = taskDao.all().associateBy { it.uuid }
        val mirror = mirrorDao.all().associateBy { it.uuid }
        val existing = pendingDao.all().associateBy { it.uuid }
        val fresh = mutableListOf<PendingEntity>()
        for ((uuid, t) in tasks) {
            val m = mirror[uuid] ?: continue
            if (existing[uuid] != null) continue
            if (!contentEquals(t, m)) fresh += PendingEntity(uuid, KIND_EDIT, now)
        }
        for ((uuid, m) in mirror) {
            if (!m.deleted && !tasks.containsKey(uuid) && existing[uuid] == null) {
                fresh += PendingEntity(uuid, KIND_DELETE, now)
            }
        }
        fresh.forEach { pendingDao.upsert(it) }
    }

    /** §4.1 增量拉取：循环拉取直到 changes 为空，每页应用后再拉下一页 */
    private suspend fun pullAll() {
        var cursor = prefs.syncCursor()
        val key = prefs.e2eeKey()
        while (true) {
            val resp = Network.call { apiProvider().pull(cursor) }
            if (resp.changes.isEmpty()) break
            for (raw in resp.changes) {
                val (decoded, ok) = E2eeCrypto.decryptSyncItem(raw, key)
                if (!ok) {
                    _state.update { it.copy(lastError = "存在端到端加密条目无法解密，请核对同步加密口令") }
                }
                applyRemote(decoded)
            }
            cursor = resp.cursor
            prefs.setSyncCursor(cursor)
        }
    }

    /** §5.3 合并语义的远端应用分支 */
    private suspend fun applyRemote(item: SyncItem) {
        val base = mirrorDao.byUuid(item.uuid)
        if (base != null) {
            // 远端条目 updated_at 大于镜像才考虑应用（LWW）
            if (item.updatedAt <= base.updatedAt) return
            val pending = pendingDao.byUuid(item.uuid)
            // 本地编辑晚于远端编辑 → 跳过应用，本地版本随后推送胜出
            if (pending != null && pending.detectedAt > item.updatedAt) return
        }
        if (item.deleted) {
            taskDao.delete(item.uuid)
        } else {
            val current = taskDao.byUuid(item.uuid)
            taskDao.upsert(item.toTask(notified = current?.notified ?: false, rev = item.rev))
        }
        mirrorDao.upsert(item.toMirror())
        // 服务端版本已落镜像，相关 pending 一并作废（含墓碑覆盖删除 pending 的情形）
        pendingDao.delete(item.uuid)
    }

    /** §5.3.b 后半：拉取完成后仍无基线、无 pending 的本地条目 → 服务端确无 → 本地真新条目 */
    private suspend fun qualifyOrphans() {
        val now = System.currentTimeMillis()
        val mirror = mirrorDao.all().associateBy { it.uuid }
        val pend = pendingDao.all().associateBy { it.uuid }
        for (t in taskDao.all()) {
            if (!mirror.containsKey(t.uuid) && !pend.containsKey(t.uuid)) {
                pendingDao.upsert(PendingEntity(t.uuid, KIND_EDIT, now))
            }
        }
    }

    /** §4.2 幂等批量推送：applied:true 落镜像清 pending；applied:false 保持，下轮对账解决 */
    private suspend fun pushPending() {
        while (true) {
            val pend = pendingDao.all()
            if (pend.isEmpty()) return
            val now = System.currentTimeMillis()

            data class Work(val pending: PendingEntity, val item: SyncItem)

            val work = mutableListOf<Work>()
            val dropped = mutableListOf<PendingEntity>() // 无痕放弃（从未上云的先增后删、无基线删除登记）
            for (p in pend.take(PUSH_BATCH)) {
                if (p.kind == KIND_DELETE) {
                    val m = mirrorDao.byUuid(p.uuid)
                    if (m == null) {
                        dropped += p
                        continue
                    }
                    work += Work(
                        p,
                        SyncItem(
                            uuid = p.uuid, date = m.date, title = m.title, desc = m.desc,
                            text = m.text, done = m.done, time = m.time,
                            remindMinutes = m.remindMinutes, deleted = true, updatedAt = now,
                        ),
                    )
                } else {
                    val t = taskDao.byUuid(p.uuid)
                    if (t != null) {
                        work += Work(
                            p,
                            SyncItem(
                                uuid = t.uuid, date = t.date, title = t.title, desc = t.desc,
                                text = t.text, done = t.done, time = t.time,
                                remindMinutes = t.remindMinutes, deleted = false, updatedAt = now,
                            ),
                        )
                    } else if (mirrorDao.byUuid(p.uuid) == null) {
                        // §5.3.c 离线「先增后删」且从未上云：不产生任何推送（服务端无痕）
                        dropped += p
                    } else {
                        // 基线在而本地已删、pending 仍是 EDIT（检出竞态）：按删除墓碑推送
                        val m = mirrorDao.byUuid(p.uuid)!!
                        work += Work(
                            p.copy(kind = KIND_DELETE),
                            SyncItem(
                                uuid = p.uuid, date = m.date, title = m.title, desc = m.desc,
                                text = m.text, done = m.done, time = m.time,
                                remindMinutes = m.remindMinutes, deleted = true, updatedAt = now,
                            ),
                        )
                    }
                }
            }
            dropped.forEach { pendingDao.delete(it.uuid) }
            if (work.isEmpty()) continue

            val cursorBefore = prefs.syncCursor()
            val key = prefs.e2eeKey()
            val wireItems = work.map { w ->
                if (key != null) E2eeCrypto.encryptSyncItem(w.item, key) else w.item
            }
            val resp = Network.call { apiProvider().push(PushRequest(wireItems)) }
            var appliedCount = 0
            work.forEachIndexed { idx, w ->
                val applied = resp.applied.getOrNull(idx) ?: false
                if (applied) {
                    appliedCount++
                    mirrorDao.upsert(w.item.toMirror())
                    if (w.item.deleted) taskDao.delete(w.item.uuid)
                    pendingDao.delete(w.pending.uuid)
                }
            }
            // 无损游标快进：仅当全批 applied=true 且服务端游标恰好等于 cursorBefore + appliedCount
            //（证明拉推之间没有其他设备提交并发 rev）时推进本地游标，消除自推回声拉取；
            // 否则保持旧游标并触发一次防抖补拉以尽快收敛并发变更
            if (appliedCount == work.size && resp.cursor == cursorBefore + appliedCount) {
                prefs.setSyncCursor(resp.cursor)
            } else if (appliedCount < work.size || resp.cursor > cursorBefore + appliedCount) {
                requestSync()
            }
            if (appliedCount == 0) {
                // 全部 applied:false → 服务端已有更新版本；终止本轮，下轮对账先拉后解（防死循环）
                _state.update { it.copy(pendingCount = pendingDao.all().size) }
                return
            }
        }
    }

    /** 启用/更换 E2EE 口令后：重置本地镜像并触发全量加密同步 */
    suspend fun reencryptAndSync() {
        mutex.withLock {
            mirrorDao.deleteAll()
            pendingDao.deleteAll()
        }
        prefs.setSyncCursor(0)
        reconcile()
    }

    private fun contentEquals(t: TaskEntity, m: MirrorEntity): Boolean =
        t.date == m.date && t.title == m.title && t.desc == m.desc && t.text == m.text &&
            t.done == m.done && t.time == m.time && t.remindMinutes == m.remindMinutes

    private fun SyncItem.toTask(notified: Boolean, rev: Long?) = TaskEntity(
        uuid = uuid, date = date, title = title, desc = desc, text = text,
        done = done, time = time, remindMinutes = remindMinutes, notified = notified, rev = rev,
    )

    private fun SyncItem.toMirror() = MirrorEntity(
        uuid = uuid, date = date, title = title, desc = desc, text = text,
        done = done, time = time, remindMinutes = remindMinutes, deleted = deleted, updatedAt = updatedAt,
    )
}
