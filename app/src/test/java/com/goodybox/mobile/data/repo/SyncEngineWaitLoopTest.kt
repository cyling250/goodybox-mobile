package com.goodybox.mobile.data.repo

import com.goodybox.mobile.data.db.TaskEntity
import com.goodybox.mobile.data.remote.PullResponse
import com.goodybox.mobile.data.remote.PushResponse
import com.goodybox.mobile.data.remote.SyncItem
import com.goodybox.mobile.data.remote.WaitResponse
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Test
import java.io.IOException
import kotlin.coroutines.Continuation
import kotlin.coroutines.intrinsics.suspendCoroutineUninterceptedOrReturn

/**
 * waitLoop / pushPending 循环语义单测（工单 M2）：复用自 SyncEngineTest 抽出的共享 Fake。
 * waitLoop 是 SyncEngine 私有挂起函数、跑在引擎自建 Dispatchers.IO scope 里——反射直调
 * 使其运行在 TestScope 上下文，函数体内的 delay 因此走虚拟时钟：30s/60s 退避不产生真实睡眠。
 */
@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
class SyncEngineWaitLoopTest {

    /** 反射直调私有 suspend waitLoop()：与常规挂起互调等价（传当前 continuation），delay 落到调用方虚拟时钟 */
    private suspend fun SyncEngine.invokeWaitLoop(): Unit =
        suspendCoroutineUninterceptedOrReturn { cont ->
            val m = SyncEngine::class.java.getDeclaredMethod("waitLoop", Continuation::class.java)
            m.isAccessible = true
            m.invoke(this, cont)
        }

    private fun localTask(uuid: String) = TaskEntity(
        uuid = uuid, date = "2026-12-11", title = "任务", desc = "", text = "任务",
        done = false, time = "14:30", remindMinutes = 15,
    )

    private fun remoteItem(uuid: String, updatedAt: Long) = SyncItem(
        uuid = uuid, type = "todo", date = "2026-12-11", title = "远端条目", desc = "",
        text = "远端条目", done = false, time = "14:30", remindMinutes = 15,
        deleted = false, updatedAt = updatedAt, rev = 1,
    )

    @Test
    fun `waitLoop 遇 IOException 按既有退避重试并最终成功`() = runTest {
        val prefs = FakePrefs()
        val api = FakeApi()
        var reconcileCount = 0
        val taskDao = FakeTaskDao()
        val engine = SyncEngine(taskDao, FakeMirrorDao(), FakePendingDao(), prefs, { api }) {
            reconcileCount++ // 对账成功钩子：waitLoop 触发的 reconcile 每完成一次 +1
        }
        // 第 1、2 次调用挂掉（服务端重启），第 3 次成功且游标前进 5，之后继续失败走退避
        api.waitHandler = {
            when (api.waitCalls.size) {
                3 -> WaitResponse(prefs.syncCursor() + 5)
                else -> throw IOException("服务端重启连接被重置")
            }
        }
        // 对账拉取：首页带 1 条变更并把游标推到 5，次页空即收
        api.pullHandler = { cursor, _ ->
            if (cursor == 0L) PullResponse(listOf(remoteItem("r1", updatedAt = 900)), 5)
            else PullResponse(emptyList(), 5)
        }

        val job = launch { engine.invokeWaitLoop() }
        runCurrent()          // 启动 waitLoop：第 1 次调用抛 IOException → 挂在 30s 退避
        advanceTimeBy(30_000) // 虚拟时钟走到 30s 退避终点
        runCurrent()          // 执行边界时点任务：第 2 次调用再抛 → 挂在 60s 退避（30s×2）
        advanceTimeBy(60_000) // 虚拟时钟走到 90s 退避终点
        runCurrent()          // 执行边界时点任务：第 3 次成功 → reconcile → 第 4 次再抛 → 挂 30s 退避
        job.cancelAndJoin()   // 全程零真实睡眠，测试瞬时完成

        assertEquals(4, api.waitCalls.size)       // 2 次失败 + 1 次成功 + 1 次成功后重挂
        assertEquals(1, reconcileCount)           // 游标前进触发且只触发一次对账
        assertEquals(5L, prefs.cursor)            // 对账把游标推到 5
        assertNotNull(taskDao.byUuid("r1"))       // 对账确实落库（拉到的远端条目在本地）
        assertEquals(90_000L, currentTime)        // 虚拟时钟恰走两段退避（30s + 60s）
    }

    @Test
    fun `pushPending 全 applied false 恰好一轮即返不死亡循环`() = runTest {
        val taskDao = FakeTaskDao()
        val pendingDao = FakePendingDao()
        taskDao.upsert(localTask("keep1"))
        val api = FakeApi()
        api.pushHandler = { req -> PushResponse(req.items.map { false }, 3) }
        val engine = SyncEngine(taskDao, FakeMirrorDao(), pendingDao, FakePrefs(), { api })

        engine.reconcile() // 若 pushPending 不终止，此处会无限调用 push，测试挂死即红

        assertEquals(1, api.pushCalls.size)    // 恰好推送一轮
        assertEquals(1, pendingDao.all().size) // applied:false → pending 保留，等下轮对账先拉后解
        assertEquals(1, engine.state.value.pendingCount)
    }
}
