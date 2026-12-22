package com.goodybox.mobile

import android.Manifest
import android.content.Intent
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import com.goodybox.mobile.sync.SyncForegroundService
import com.goodybox.mobile.sync.SyncWorker
import com.goodybox.mobile.ui.calendar.CalendarScreen
import com.goodybox.mobile.ui.day.AddTodoScreen
import com.goodybox.mobile.ui.day.DayScreen
import com.goodybox.mobile.ui.login.LoginScreen
import com.goodybox.mobile.ui.remote.RemoteButlerScreen
import com.goodybox.mobile.ui.settings.SettingsScreen
import com.goodybox.mobile.ui.theme.GoodyBoxTheme
import com.goodybox.mobile.ui.theme.GoodyMotion
import com.goodybox.mobile.ui.theme.rememberReducedMotion
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    companion object {
        const val EXTRA_OPEN_DATE = "open_date"

        /** 小组件跳转用的 Glance 参数键（Key.to 才能产出 ActionParameters.Pair） */
        val OPEN_DATE_KEY = androidx.glance.action.ActionParameters.Key<String>(EXTRA_OPEN_DATE)
    }

    /** 通知点击携带的跳转日期（yyyy-MM-dd） */
    private val pendingOpenDate = mutableStateOf<String?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        pendingOpenDate.value = intent?.getStringExtra(EXTRA_OPEN_DATE)
        setContent {
            // 配色方向随设置（与桌面 CalendarTheme 方向语义一致，默认 paper）
            val themeId by Graph.prefs.calendarThemeFlow.collectAsState(initial = "paper")
            GoodyBoxTheme(themeId = themeId) {
                AppRoot(openDate = pendingOpenDate.value)
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        pendingOpenDate.value = intent.getStringExtra(EXTRA_OPEN_DATE)
    }
}

@Composable
fun AppRoot(openDate: String?) {
    val nav = rememberNavController()
    val context = androidx.compose.ui.platform.LocalContext.current
    val snackbarHostState = remember { SnackbarHostState() }
    val token by Graph.prefs.tokenFlow.collectAsState(initial = null)
    val sessionLoaded by Graph.prefs.sessionLoadedFlow.collectAsState(initial = false)

    // 通知权限（API 33+ 运行时申请）
    val notifPermission = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) {}
    LaunchedEffect(token) {
        if (!token.isNullOrBlank() && Build.VERSION.SDK_INT >= 33) {
            notifPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }

    // 登录态启动项：周期对账任务 + 前台长轮询 + 常驻前台同步服务 + 一次立即对账
    LaunchedEffect(token) {
        if (!token.isNullOrBlank()) {
            SyncWorker.ensurePeriodic(context)
            Graph.engine.startWaitLoop()
            Graph.engine.requestSyncNow()
            // T-147 用户决议：后台 30 秒内跨端可见——前台服务持住进程不被冻结/清理
            SyncForegroundService.start(context)
        }
    }

    // T-147：回到前台即对账——进程被缓存冻结期间积压的远端变化，打开一秒内可见
    val resumeScope = rememberCoroutineScope()
    androidx.lifecycle.compose.LifecycleResumeEffect(token) {
        if (!token.isNullOrBlank()) {
            Graph.engine.startWaitLoop() // 幂等：冻结唤醒/回到前台时确保长轮询活着
            resumeScope.launch { Graph.engine.requestSyncNow() }
        }
        onPauseOrDispose { }
    }

    // 401/登出统一收口：清会话 → 导回登录页（桌面端 401 链路同款语义）
    LaunchedEffect(Unit) {
        Graph.authEvents.collect { ev ->
            Graph.clearSession()
            if (ev == AuthEvent.LoginExpired) {
                snackbarHostState.showSnackbar("登录已失效，请重新登录")
            }
            nav.navigate("login") {
                popUpTo(0) { inclusive = true }
            }
            // 登出/失效：停常驻同步服务（引擎协程由 stopAll 收口）
            SyncForegroundService.stop(context)
        }
    }

    // 通知点击直达日详情
    LaunchedEffect(openDate, token) {
        if (!openDate.isNullOrBlank() && !token.isNullOrBlank()) {
            nav.navigate("day/$openDate")
        }
    }

    val startDestination = when {
        !sessionLoaded -> null // DataStore 首读空档，先空屏一帧
        token.isNullOrBlank() -> "login"
        else -> "calendar"
    }
    if (startDestination == null) {
        Surface(modifier = Modifier.fillMaxSize()) {}
        return
    }

    Scaffold(snackbarHost = { SnackbarHost(snackbarHostState) }) { padding ->
        // Apple 转场（T-146）：推入=新页自右滑入（360ms 减速）+ 旧页淡出微沉；
        // 弹出反向。系统「移除动画」→ 直接终态（None），一切转场归零
        val reduced = rememberReducedMotion()
        NavHost(
            navController = nav,
            startDestination = startDestination,
            modifier = Modifier.fillMaxSize(),
            enterTransition = {
                if (reduced) EnterTransition.None
                else slideInHorizontally(tween(GoodyMotion.BASE, easing = GoodyMotion.Decel)) { it } +
                    fadeIn(tween(GoodyMotion.BASE, easing = GoodyMotion.Decel))
            },
            exitTransition = {
                if (reduced) ExitTransition.None
                else fadeOut(tween(GoodyMotion.FAST + 40, easing = GoodyMotion.Exit))
            },
            popEnterTransition = {
                if (reduced) EnterTransition.None
                else fadeIn(tween(GoodyMotion.BASE, easing = GoodyMotion.Decel))
            },
            popExitTransition = {
                if (reduced) ExitTransition.None
                else slideOutHorizontally(tween(GoodyMotion.BASE, easing = GoodyMotion.Standard)) { it } +
                    fadeOut(tween(GoodyMotion.FAST + 40, easing = GoodyMotion.Exit))
            },
        ) {
            composable("login") {
                LoginScreen(
                    onLoggedIn = {
                        nav.navigate("calendar") {
                            popUpTo("login") { inclusive = true }
                        }
                    },
                )
            }
            composable("calendar") {
                CalendarScreen(
                    onOpenDay = { date -> nav.navigate("day/$date") },
                    onOpenSettings = { nav.navigate("settings") },
                    onOpenRemote = { nav.navigate("remote") },
                    onAddTodo = { date -> nav.navigate("add/$date") }, // 工单 M3：FAB 直达新增
                )
            }
            composable("remote") {
                RemoteButlerScreen(
                    onBack = { nav.popBackStack() },
                )
            }
            composable("day/{date}") { entry ->
                DayScreen(
                    date = entry.arguments?.getString("date").orEmpty(),
                    onBack = { nav.popBackStack() },
                    onAddTodo = { date -> nav.navigate("add/$date") },
                )
            }
            composable("add/{date}") { entry ->
                AddTodoScreen(
                    date = entry.arguments?.getString("date").orEmpty(),
                    onDone = { nav.popBackStack() },
                )
            }
            composable("settings") {
                // 设置页成功反馈复用本层的 SnackbarHost 通道（工单 M4）
                SettingsScreen(
                    onBack = { nav.popBackStack() },
                    snackbarHostState = snackbarHostState,
                )
            }
        }
    }
}
