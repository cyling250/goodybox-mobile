package com.goodybox.mobile

import android.app.Application
import com.goodybox.mobile.data.db.AppDatabase
import com.goodybox.mobile.data.prefs.UserPrefs
import com.goodybox.mobile.data.remote.ApiService
import com.goodybox.mobile.data.remote.Network
import com.goodybox.mobile.data.repo.SyncEngine
import com.goodybox.mobile.data.repo.TaskRepository
import com.goodybox.mobile.remind.ReminderScheduler
import com.goodybox.mobile.widget.WidgetsUpdater
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull

sealed interface AuthEvent {
    data object LoginExpired : AuthEvent
    data object LoggedOut : AuthEvent
}

/**
 * 手动服务定位（个人应用规模，不引 DI 框架）。
 *
 * 启动时序（本轮回改）：`Application.onCreate` 里**不再同步读 DataStore**。
 * 会话 token 镜像与网络层构建都依赖 DataStore 首读（首读含磁盘 IO），原实现用
 * `runBlocking` 在主线程等这次首读，低端机 IO 抖动时有 ANR 风险（主线程被占满）。
 * 现在主线程只做无 IO 的对象装配，token 读取与网络构建放在 `appScope` 后台预热，
 * 并用两个闸门保证时序不变：
 *   - [tokenReady]：token 镜像已就绪 —— OkHttp 拦截器取 token 前等它（拦截器跑在后台线程）；
 *   - [networkReady]：网络层（真实 api 或安全占位）已装好 —— 首次取 api 前等它。
 * 两处等待都是**有界**的且只发生在后台线程/预热完成后的 UI 调用上，最坏情况与改前
 * 持平（等同一份 DataStore 首读），不会比原来更慢。
 */
object Graph {
    private lateinit var app: Application

    val prefs by lazy { UserPrefs(app) }
    val db by lazy { AppDatabase.build(app) }

    /** 进程内会话镜像，供 OkHttp 拦截器同步取用（避免每请求读 DataStore） */
    @Volatile
    var sessionToken: String? = null
        private set

    @Volatile
    private var apiInstance: ApiService? = null

    /** token 镜像就绪闸门（在装配网络之前完成，故预热自身不会等待它） */
    private val tokenReady = CompletableDeferred<Unit>()

    /** 网络层就绪闸门（真实 api 或安全占位装好之后完成） */
    private val networkReady = CompletableDeferred<Unit>()

    /** 闸门有界等待上限：正常仅毫秒级；超时退回现有镜像/占位，绝不无限阻塞调用线程 */
    private const val WARMUP_WAIT_MS = 5_000L

    val api: ApiService
        get() {
            if (!::engine.isInitialized) error("Graph 未初始化")
            awaitNetworkReady()
            // 超时兜底：预热未按时完成时给安全占位（请求以普通连接失败收场，不会被误判成 401）
            return apiInstance ?: placeholderApiOnDemand()
        }

    lateinit var engine: SyncEngine
        private set
    lateinit var repo: TaskRepository
        private set

    /** 登录失效/登出事件，UI 层统一收口导回登录页（桌面 401 链路同款思路） */
    val authEvents = MutableSharedFlow<AuthEvent>(extraBufferCapacity = 8, onBufferOverflow = BufferOverflow.DROP_OLDEST)

    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    fun init(application: Application) {
        if (::engine.isInitialized) return
        app = application
        // engine 先于 api 装配：apiProvider 是惰性 lambda（请求时才解引用），顺序无行为差异；
        // 且 api 回退需要先把 lastError 写进 engine（工单 M1）
        engine = SyncEngine(
            taskDao = db.taskDao(),
            mirrorDao = db.mirrorDao(),
            pendingDao = db.pendingDao(),
            prefs = prefs,
            apiProvider = { api },
            db = db, // 单条目写事务（Room withTransaction）
        ) {
            // 对账落库后：重排本地提醒闹钟 + 刷新桌面小组件
            ReminderScheduler.recomputeAll(app)
            WidgetsUpdater.refreshAll(app)
        }
        repo = TaskRepository(db, engine, app)

        // 后台预热：DataStore 首读（token）→ 装配网络（此时 DataStore 已热，serverUrl/caPem 走内存）
        appScope.launch {
            sessionToken = runCatching { prefs.token() }.getOrNull()
            tokenReady.complete(Unit)
            // installNetwork 内部自带 runCatching 兜底（工单 M1），这里再包一层只为确保闸门必开
            runCatching { installNetwork() }
            networkReady.complete(Unit)
        }

        // 401 桥：引擎的登录失效信号 → 全局事件（UI 统一收口清会话并导回登录页）。
        // 本 collect 跑在 Dispatchers.Default，clearSession() 本身就是 suspend——原实现套
        // runBlocking 只会白白阻塞一个后台线程，现已改为直接挂起调用（语义不变）
        appScope.launch {
            engine.loginExpired.collect {
                clearSession()
                prefs.clearSession()
                authEvents.tryEmit(AuthEvent.LoginExpired)
            }
        }
    }

    /** OkHttp 拦截器（后台线程）取 token：预热未完成时短暂等待，保证首个请求不丢 Authorization */
    private fun sessionTokenProvider(): String? {
        if (!tokenReady.isCompleted) {
            runBlocking { withTimeoutOrNull(WARMUP_WAIT_MS) { tokenReady.await() } }
        }
        return sessionToken
    }

    private fun awaitNetworkReady() {
        if (networkReady.isCompleted) return
        runBlocking { withTimeoutOrNull(WARMUP_WAIT_MS) { networkReady.await() } }
    }

    /** 预热超时/失败的兜底 api：本机回环基址，请求必然连接失败（工单 M1 同款安全占位） */
    private fun placeholderApiOnDemand(): ApiService =
        Network.placeholderApi(::sessionTokenProvider).also {
            synchronized(this) { if (apiInstance == null) apiInstance = it }
        }

    fun setSession(token: String) {
        sessionToken = token
    }

    fun clearSession() {
        sessionToken = null
    }

    /** 换服务器地址 / 导入 CA 后调用：重建 OkHttp+Retrofit（登录后调用，DataStore 已热） */
    fun rebuildNetwork() {
        installNetwork()
    }

    /** 工单 M1 启动防御：api 构建失败（坏地址/坏 CA）回退安全占位——App 照常启动，请求以普通失败收场 */
    @Synchronized
    private fun installNetwork() {
        apiInstance = runCatching { Network.createApi(prefs, ::sessionTokenProvider) }
            .getOrNull()
            ?: Network.placeholderApi(::sessionTokenProvider).also {
                engine.reportError(NETWORK_FALLBACK_MESSAGE)
            }
    }

    /** 网络回退时写进 lastError 的呈现文案（设置页「上次错误」等现有通道可见） */
    private const val NETWORK_FALLBACK_MESSAGE =
        "服务器地址或 CA 证书无效，已暂停请求；请退出登录后在登录页修正服务器地址"
}
