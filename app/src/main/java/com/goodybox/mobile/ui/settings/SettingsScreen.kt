package com.goodybox.mobile.ui.settings

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.goodybox.mobile.AuthEvent
import com.goodybox.mobile.Graph
import com.goodybox.mobile.data.remote.ApiException
import com.goodybox.mobile.data.remote.AppUpdater
import com.goodybox.mobile.data.remote.EmptyBody
import com.goodybox.mobile.data.remote.Network
import com.goodybox.mobile.data.remote.UpdateManifest
import com.goodybox.mobile.remind.ReminderScheduler
import com.goodybox.mobile.ui.theme.GoodyPalette
import com.goodybox.mobile.widget.WidgetsUpdater
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/**
 * 设置（PRD §7.2.4）：账号信息与退出、设备名、立即同步与上次同步时间、
 * 提醒权限状态与一键引导（电池优化白名单 + 荣耀启动管理图文指引）、CA 导入。
 * （荣耀推送注册状态条目随协议 v1.3 移除推送端点一并取消。）
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    onBack: () -> Unit,
    // 工单 M4：复用 MainActivity(AppRoot) 的 SnackbarHost 通道——成功反馈从列表
    // 尾部条目改走 Snackbar，操作后立刻在屏幕底部可见，不再要求用户滚到页尾找
    snackbarHostState: SnackbarHostState,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    val username by Graph.prefs.usernameFlow.collectAsState(initial = null)
    val deviceName by Graph.prefs.deviceNameFlow.collectAsState(initial = "")
    val defaultRemind by Graph.prefs.defaultRemindFlow.collectAsState(initial = 15)
    val syncState by Graph.engine.state.collectAsState()
    val serverUrl by Graph.prefs.serverUrlFlow.collectAsState(initial = "")
    var deviceId by remember { mutableStateOf<String?>(null) }
    var caImported by remember { mutableStateOf(false) }
    var caBundled by remember { mutableStateOf(false) }
    var updateBusy by remember { mutableStateOf(false) }
    var updateManifest by remember { mutableStateOf<UpdateManifest?>(null) }
    var updateStatus by remember { mutableStateOf<String?>(null) }
    val pkgInfo = remember(context) {
        runCatching { context.packageManager.getPackageInfo(context.packageName, 0) }.getOrNull()
    }
    val currentVersionName = pkgInfo?.versionName ?: "0.8.0"
    val currentVersionCode = if (android.os.Build.VERSION.SDK_INT >= 28) {
        (pkgInfo?.longVersionCode ?: 2L).toInt()
    } else {
        @Suppress("DEPRECATION")
        pkgInfo?.versionCode ?: 2
    }
    var deviceNameDraft by remember(deviceName) { mutableStateOf(deviceName) }
    var busy by remember { mutableStateOf(false) }
    // 尾部条目只承载错误类提示（证书解析失败等）；成功类一律走 Snackbar（工单 M4）
    var errorMessage by remember { mutableStateOf<String?>(null) }
    var defaultRemindMenu by remember { mutableStateOf(false) }
    var themeMenu by remember { mutableStateOf(false) }
    val themeId by Graph.prefs.calendarThemeFlow.collectAsState(initial = "paper")
    // 桌面小组件设置（T-145：卡上双 pill 撤除，范围/显完成改在 App 内改，即改即刷卡片）
    val todoScope by Graph.prefs.todoScopeFlow.collectAsState(initial = "today")
    val todoShowDone by Graph.prefs.todoShowDoneFlow.collectAsState(initial = true)
    var scopeMenu by remember { mutableStateOf(false) }
    var showLogout by remember { mutableStateOf(false) }
    val e2eeEnabled by Graph.prefs.e2eeEnabledFlow.collectAsState(initial = false)
    var showE2eeDialog by remember { mutableStateOf(false) }
    var e2eeDraft by remember { mutableStateOf("") }
    var e2eeBusy by remember { mutableStateOf(false) }
    // 精确闹钟授权态随 onResume 重读（从系统授权页回来后界面即刷新）
    var exactGranted by remember { mutableStateOf(ReminderScheduler.canExact(context)) }
    androidx.lifecycle.compose.LifecycleResumeEffect(Unit) {
        exactGranted = ReminderScheduler.canExact(context)
        onPauseOrDispose { }
    }

    LaunchedEffect(Unit) {
        deviceId = Graph.prefs.deviceId()
        caImported = !Graph.prefs.caPem().isNullOrBlank()
        caBundled = !Graph.prefs.bundledCaPem().isNullOrBlank()
    }

    val caPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            runCatching {
                context.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() }
            }.getOrNull()?.takeIf { it.contains("BEGIN CERTIFICATE") }?.let { pem ->
                // 工单 M1：导入前试构建 TrustManager，坏证书当场拒绝、不落盘
                // （坏 CA 曾致 rebuildNetwork 崩溃并落盘成启动循环）
                if (runCatching { Network.caTrustManager(pem) }.isSuccess) {
                    Graph.prefs.setCaPem(pem)
                    Graph.rebuildNetwork()
                    caImported = true
                    // 成功反馈走 Snackbar（工单 M4）：钉扎生效属安全语义，用 Long 多留几秒
                    snackbarHostState.showSnackbar("CA 已导入，HTTPS 钉扎生效", duration = SnackbarDuration.Long)
                } else {
                    errorMessage = "证书无法解析"
                }
            } ?: run {
                errorMessage = "所选文件不是 PEM 证书"
            }
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("设置") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回")
                    }
                },
            )
        },
    ) { padding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(padding).padding(horizontal = 12.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            item {
                Section("账号") {
                    Text("已登录：${username ?: "—"}")
                    Text(
                        "设备 ID：${deviceId?.take(8)?.let { "$it…" } ?: "—"}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    OutlinedTextField(
                        value = deviceNameDraft,
                        onValueChange = { deviceNameDraft = it },
                        label = { Text("设备名（下次登录时生效）") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    TextButton(onClick = {
                        scope.launch {
                            Graph.prefs.setDeviceName(deviceNameDraft.trim())
                            snackbarHostState.showSnackbar("设备名已保存", duration = SnackbarDuration.Short)
                        }
                    }) { Text("保存设备名") }
                }
            }
            item {
                Section("同步") {
                    Text(
                        "上次同步：" + if (syncState.lastSyncAt > 0) {
                            formatter.format(Instant.ofEpochMilli(syncState.lastSyncAt).atZone(ZoneId.systemDefault()))
                        } else {
                            "尚未同步"
                        },
                    )
                    Text(
                        "服务器：$serverUrl",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    if (syncState.pendingCount > 0) {
                        Text(
                            "待推条数：${syncState.pendingCount}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    syncState.lastError?.let {
                        Text(
                            "上次错误：$it",
                            color = MaterialTheme.colorScheme.error,
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                    Button(
                        onClick = {
                            scope.launch {
                                // 工单 M1：立即同步的未预期异常就地收口（reconcile 兜底之外的第二道）
                                runCatching { Graph.engine.requestSyncNow() }.onFailure { e ->
                                    if (e is CancellationException) throw e // 工单 M2：取消不吞，原样上抛
                                    android.util.Log.e("goodybox-ui", "立即同步失败", e)
                                    Graph.engine.reportError("同步失败：${e.message ?: "未知错误"}")
                                }
                            }
                        },
                        enabled = !syncState.syncing,
                    ) { Text(if (syncState.syncing) "同步中…" else "立即同步") }
                }
            }
            item {
                Section("端到端加密（E2EE）") {
                    Text(
                        if (e2eeEnabled) "🔒 已开启（Android Keystore 硬件保护）" else "未开启（云端明文存储）",
                    )
                    Text(
                        "独立同步加密口令与登录密码分离，PBKDF2 + AES-256-GCM 加密待办与手机远程管家指令，云端仅盲存密文。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(
                            onClick = {
                                e2eeDraft = ""
                                showE2eeDialog = true
                            },
                            enabled = !e2eeBusy,
                        ) { Text(if (e2eeEnabled) "更换加密口令" else "设置加密口令") }
                        if (e2eeEnabled) {
                            OutlinedButton(
                                onClick = {
                                    scope.launch {
                                        Graph.prefs.clearE2eeKey()
                                        snackbarHostState.showSnackbar("已清除本机端到端加密密钥")
                                    }
                                },
                                enabled = !e2eeBusy,
                            ) { Text("清除口令") }
                        }
                    }
                }
            }
            item {
                Section("外观") {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("配色方向：${GoodyPalette.title(themeId)}")
                        Box {
                            TextButton(onClick = { themeMenu = true }) { Text("修改") }
                            DropdownMenu(expanded = themeMenu, onDismissRequest = { themeMenu = false }) {
                                GoodyPalette.ids.forEach { id ->
                                    DropdownMenuItem(
                                        text = { Text(GoodyPalette.title(id)) },
                                        onClick = {
                                            themeMenu = false
                                            scope.launch {
                                                Graph.prefs.setCalendarTheme(id)
                                                // 工单 M3：配色与提醒时点无关，不再全量重排闹钟；
                                                // 仅刷小组件色板
                                                WidgetsUpdater.refreshAll(context)
                                            }
                                        },
                                    )
                                }
                            }
                        }
                    }
                    Text(
                        "与桌面端 CalendarTheme 四方向同源（宣纸墨朱/松烟青瓷/黛夜鎏金/暮山紫），小组件同步生效",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            item {
                Section("提醒") {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("全局默认提前量：${if (defaultRemind > 0) "$defaultRemind 分钟" else "不提醒"}")
                        Box {
                            TextButton(onClick = { defaultRemindMenu = true }) { Text("修改") }
                            DropdownMenu(expanded = defaultRemindMenu, onDismissRequest = { defaultRemindMenu = false }) {
                                listOf(5, 10, 15, 30, 60).forEach { v ->
                                    DropdownMenuItem(
                                        text = { Text("提前 $v 分钟") },
                                        onClick = {
                                            defaultRemindMenu = false
                                            scope.launch {
                                                Graph.prefs.setDefaultRemindMinutes(v)
                                                ReminderScheduler.recomputeAll(context)
                                            }
                                        },
                                    )
                                }
                                DropdownMenuItem(
                                    text = { Text("不提醒") },
                                    onClick = {
                                        defaultRemindMenu = false
                                        scope.launch {
                                            Graph.prefs.setDefaultRemindMinutes(0)
                                            ReminderScheduler.recomputeAll(context)
                                        }
                                    },
                                )
                            }
                        }
                    }
                    Text(
                        "精确闹钟：" + if (exactGranted) "已授权" else "未授权（提醒可能不准点）",
                        color = if (exactGranted) {
                            MaterialTheme.colorScheme.onSurface
                        } else {
                            MaterialTheme.colorScheme.error
                        },
                    )
                    if (!exactGranted) {
                        Button(onClick = {
                            ReminderScheduler.exactAlarmSettingsIntent(context)?.let { pi ->
                                runCatching { pi.send() }
                            }
                        }) { Text("去开启精确闹钟权限") }
                    }
                    Button(onClick = {
                        runCatching { context.startActivity(ReminderScheduler.batteryWhitelistIntent(context)) }
                    }) { Text("申请加入电池优化白名单") }
                    Text(
                        HONOR_GUIDE,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            item {
                Section("桌面小组件") {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("待办范围：${if (todoScope == "all") "全部" else "今日"}")
                        Box {
                            TextButton(onClick = { scopeMenu = true }) { Text("修改") }
                            DropdownMenu(expanded = scopeMenu, onDismissRequest = { scopeMenu = false }) {
                                DropdownMenuItem(
                                    text = { Text("今日") },
                                    onClick = {
                                        scopeMenu = false
                                        scope.launch {
                                            Graph.prefs.setTodoScope("today")
                                            WidgetsUpdater.refreshAll(context)
                                        }
                                    },
                                )
                                DropdownMenuItem(
                                    text = { Text("全部") },
                                    onClick = {
                                        scopeMenu = false
                                        scope.launch {
                                            Graph.prefs.setTodoScope("all")
                                            WidgetsUpdater.refreshAll(context)
                                        }
                                    },
                                )
                            }
                        }
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("显示已完成：${if (todoShowDone) "显示" else "隐藏"}")
                        Switch(
                            checked = todoShowDone,
                            onCheckedChange = { v ->
                                scope.launch {
                                    Graph.prefs.setTodoShowDone(v)
                                    WidgetsUpdater.refreshAll(context)
                                }
                            },
                            modifier = Modifier.padding(start = 12.dp),
                        )
                    }
                    Text(
                        "卡片放置即占满整行宽，桌面仅允许一张（多余的那张会提示移除）；卡片上直接勾选完成并同步",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            item {
                Section("应用热更新") {
                    Text(
                        "当前版本：v$currentVersionName (code $currentVersionCode)",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    updateStatus?.let {
                        Text(it, style = MaterialTheme.typography.bodySmall)
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(
                            enabled = !updateBusy,
                            onClick = {
                                scope.launch {
                                    updateBusy = true
                                    updateStatus = "正在向服务器检查更新…"
                                    runCatching { Network.call { Graph.api.latestUpdate("android") } }
                                        .onSuccess { m ->
                                            if (m.versionCode > currentVersionCode) {
                                                updateManifest = m
                                                val note = if (m.notes.isNotBlank()) " · ${m.notes}" else ""
                                                updateStatus = "发现新版本 v${m.version} (code ${m.versionCode})$note"
                                            } else {
                                                updateManifest = null
                                                updateStatus = "当前已是最新版本"
                                            }
                                        }
                                        .onFailure { e ->
                                            if (e is CancellationException) throw e
                                            updateManifest = null
                                            updateStatus = if (e is ApiException && e.code == 404) {
                                                "当前已是最新版本（服务端暂无更新包）"
                                            } else {
                                                "检查更新失败：${e.message ?: "网络异常"}"
                                            }
                                        }
                                    updateBusy = false
                                }
                            },
                        ) { Text(if (updateBusy) "处理中…" else "检查更新") }
                        updateManifest?.let { m ->
                            Button(
                                enabled = !updateBusy,
                                onClick = {
                                    scope.launch {
                                        updateBusy = true
                                        updateStatus = "正在下载并校验 v${m.version}…"
                                        AppUpdater.downloadAndInstall(context, m)
                                            .onSuccess {
                                                updateStatus = "校验通过，已唤起安装器"
                                            }
                                            .onFailure { e ->
                                                updateStatus = "更新失败：${e.message ?: "未知错误"}"
                                            }
                                        updateBusy = false
                                    }
                                },
                            ) { Text("下载并安装") }
                        }
                    }
                }
            }
            item {
                Section("安全（生产 HTTPS）") {
                    Text(
                        when {
                            caImported -> "已导入自定义 CA 证书（HTTPS 钉扎生效）"
                            caBundled -> "已内置自建 CA 证书（HTTPS 钉扎自动生效）"
                            else -> "未导入 CA（本地联调 HTTP 明文可用）"
                        },
                        style = MaterialTheme.typography.bodySmall,
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(
                            onClick = { caPicker.launch(arrayOf("application/x-pem-file", "application/pkix-cert", "*/*")) },
                        ) { Text("导入 CA 证书（PEM）") }
                        if (caImported) {
                            TextButton(onClick = {
                                scope.launch {
                                    Graph.prefs.setCaPem(null)
                                    Graph.rebuildNetwork()
                                    caImported = false
                                    // 钉扎被撤除同样是安全语义，Long 多留几秒（工单 M4）
                                    snackbarHostState.showSnackbar("CA 已清除", duration = SnackbarDuration.Long)
                                }
                            }) { Text("清除") }
                        }
                    }
                }
            }
            item {
                Button(
                    onClick = { showLogout = true },
                    enabled = !busy,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.error,
                        contentColor = MaterialTheme.colorScheme.onError,
                    ),
                    modifier = Modifier.fillMaxWidth(),
                ) { Text(if (busy) "退出中…" else "退出登录") }
            }
            errorMessage?.let {
                item {
                    Text(it, color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.bodySmall)
                }
            }
        }
    }

    if (showLogout) {
        AlertDialog(
            onDismissRequest = { showLogout = false },
            title = { Text("退出登录") },
            text = { Text("本地待办将清空（云端不受影响），确定退出吗？") },
            confirmButton = {
                TextButton(onClick = {
                    showLogout = false
                    scope.launch {
                        busy = true
                        // 服务端注销尽力而为（401 已失效也照样走本地清理）
                        runCatching { Network.call { Graph.api.logout(EmptyBody) } }
                        // 工单 M1：本地清理失败也收口，登出流程照常走完
                        runCatching { Graph.engine.wipeLocalData() }.onFailure { e ->
                            if (e is CancellationException) throw e // 工单 M2：取消不吞，原样上抛
                            android.util.Log.e("goodybox-ui", "退出清理失败", e)
                            Graph.engine.reportError("退出清理失败：${e.message ?: "未知错误"}")
                        }
                        Graph.prefs.clearSession()
                        Graph.clearSession()
                        busy = false
                        Graph.authEvents.tryEmit(AuthEvent.LoggedOut)
                    }
                }) { Text("确定退出") }
            },
            dismissButton = {
                TextButton(onClick = { showLogout = false }) { Text("取消") }
            },
        )
    }
    if (showE2eeDialog) {
        AlertDialog(
            onDismissRequest = { if (!e2eeBusy) showE2eeDialog = false },
            title = { Text("设置同步加密口令（E2EE）") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        "请与 Windows 桌面端输入相同的独立加密口令（至少 6 位）。口令不上传服务器，丢失将无法解密密文。",
                        style = MaterialTheme.typography.bodySmall,
                    )
                    OutlinedTextField(
                        value = e2eeDraft,
                        onValueChange = { e2eeDraft = it },
                        label = { Text("独立加密口令") },
                        singleLine = true,
                        visualTransformation = PasswordVisualTransformation(),
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            },
            confirmButton = {
                Button(
                    enabled = e2eeDraft.trim().length >= 6 && !e2eeBusy,
                    onClick = {
                        e2eeBusy = true
                        scope.launch {
                            val ok = Graph.prefs.setE2eePassphrase(e2eeDraft)
                            e2eeBusy = false
                            showE2eeDialog = false
                            if (ok) {
                                snackbarHostState.showSnackbar("端到端加密已开启，正在同步…")
                                runCatching { Graph.engine.reencryptAndSync() }
                            } else {
                                errorMessage = "Keystore 封装加密密钥失败"
                            }
                        }
                    },
                ) { Text(if (e2eeBusy) "派生密钥中…" else "确定开启") }
            },
            dismissButton = {
                TextButton(
                    enabled = !e2eeBusy,
                    onClick = { showE2eeDialog = false },
                ) { Text("取消") }
            },
        )
    }
}

private val formatter: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")

private const val HONOR_GUIDE =
    "荣耀后台保活引导：手机管家 → 应用启动管理 → GoodyBox → 手动管理，" +
        "勾选「允许自启动 / 允许关联启动 / 允许后台活动」；" +
        "设置 → 电池 → 更多电池设置 → 开启「休眠时始终保持网络连接」。"

@Composable
private fun Section(title: String, content: @Composable () -> Unit) {
    // T-146 Apple 化：卡片大圆角 + 充足内边距，节标题收窄字距（留白节奏）
    Card(modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(16.dp)) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                title,
                style = MaterialTheme.typography.titleMedium,
                letterSpacing = 0.2.sp,
            )
            content()
        }
    }
}
