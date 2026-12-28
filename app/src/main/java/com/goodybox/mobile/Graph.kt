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
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking

sealed interface AuthEvent {
    data object LoginExpired : AuthEvent
    data object LoggedOut : AuthEvent
}

/**
 * 手动服务定位（个人应用规模，不引 DI 框架）。
 * init 里的三次 runBlocking 均为 DataStore 首读，毫秒级，只发生一次。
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

    val api: ApiService
        get() = apiInstance ?: error("Graph 未初始化")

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
        sessionToken = runBlocking { prefs.token() }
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
        installNetwork()
        // 401 桥：引擎的登录失效信号 → 全局事件（UI 统一收口清会话并导回登录页）
        appScope.launch {
            engine.loginExpired.collect {
                clearSession()
                runBlocking { prefs.clearSession() }
                authEvents.tryEmit(AuthEvent.LoginExpired)
            }
        }
    }

    private fun sessionTokenProvider(): String? = sessionToken

    fun setSession(token: String) {
        sessionToken = token
    }

    fun clearSession() {
        sessionToken = null
    }

    /** 换服务器地址 / 导入 CA 后调用：重建 OkHttp+Retrofit */
    fun rebuildNetwork() {
        installNetwork()
    }

    /** 工单 M1 启动防御：api 构建失败（坏地址/坏 CA）回退安全占位——App 照常启动，请求以普通失败收场 */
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
