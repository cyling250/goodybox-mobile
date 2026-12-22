package com.goodybox.mobile.ui.remote

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.goodybox.mobile.Graph
import com.goodybox.mobile.data.crypto.E2eeCrypto
import com.goodybox.mobile.data.remote.CreateRelayJobRequest
import com.goodybox.mobile.data.remote.Network
import com.goodybox.mobile.data.remote.RelayJobDto
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.UUID

private val timeFmt = DateTimeFormatter.ofPattern("MM/dd HH:mm")

private data class DisplayRelayJob(
    val id: String,
    val status: String,
    val encrypted: Boolean,
    val command: String,
    val reply: String,
    val error: String,
    val createdAt: Long,
)

/**
 * 手机远程派活给桌面 GAH 管家：
 * - 指令经自建加密中继队列下发至在线桌面端，桌面 GAH 执行后回传；
 * - 若已配置同步加密口令（E2EE），指令与回信均用 AES-256-GCM 端到端加密，云端盲存。
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun RemoteButlerScreen(
    onBack: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    val e2eeEnabled by Graph.prefs.e2eeEnabledFlow.collectAsState(initial = false)
    var input by remember { mutableStateOf("") }
    var sending by remember { mutableStateOf(false) }
    var loading by remember { mutableStateOf(true) }
    var errorMsg by remember { mutableStateOf<String?>(null) }
    var jobs by remember { mutableStateOf<List<DisplayRelayJob>>(emptyList()) }
    var latestUpdatedAt by remember { mutableLongStateOf(0L) }

    suspend fun decodeJob(dto: RelayJobDto, key: ByteArray?): DisplayRelayJob {
        val cmd = if (dto.encrypted || E2eeCrypto.isEncryptedEnvelope(dto.commandPayload)) {
            key?.let { k ->
                E2eeCrypto.decryptEnvelope(k, dto.commandPayload, "relay-req:${dto.id}".toByteArray())
                    ?.toString(Charsets.UTF_8)
            } ?: "🔒 已加密指令（请在设置输入同步加密口令）"
        } else {
            dto.commandPayload
        }
        val rep = if (dto.resultPayload.isBlank()) {
            ""
        } else if (dto.encrypted || E2eeCrypto.isEncryptedEnvelope(dto.resultPayload)) {
            key?.let { k ->
                E2eeCrypto.decryptEnvelope(k, dto.resultPayload, "relay-res:${dto.id}".toByteArray())
                    ?.toString(Charsets.UTF_8)
            } ?: "🔒 已加密回信（请在设置输入同步加密口令）"
        } else {
            dto.resultPayload
        }
        return DisplayRelayJob(
            id = dto.id,
            status = dto.status,
            encrypted = dto.encrypted,
            command = cmd,
            reply = rep,
            error = dto.errorMsg,
            createdAt = dto.createdAt,
        )
    }

    suspend fun reload() {
        runCatching {
            val key = Graph.prefs.e2eeKey()
            val resp = Network.call { Graph.api.listRelayJobs(30) }
            latestUpdatedAt = resp.latestUpdatedAt
            jobs = resp.jobs.map { decodeJob(it, key) }
            errorMsg = null
        }.onFailure { e ->
            if (e is CancellationException) throw e
            errorMsg = e.message ?: "拉取远程指令记录失败"
        }
        loading = false
    }

    // 首次加载 + 长轮询监听电脑认领与执行完成（秒级刷新）
    LaunchedEffect(Unit) {
        reload()
        while (isActive) {
            try {
                val w = Network.call { Graph.api.waitRelay(since = latestUpdatedAt, role = "mobile") }
                if (w.latestUpdatedAt > latestUpdatedAt) {
                    reload()
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                delay(5_000L)
            }
        }
    }

    fun sendCommand(text: String) {
        val trimmed = text.trim()
        if (trimmed.isEmpty() || sending) return
        sending = true
        errorMsg = null
        scope.launch {
            runCatching {
                val jobId = "mob-${UUID.randomUUID().toString().replace("-", "").take(16)}"
                val key = Graph.prefs.e2eeKey()
                val encrypted = key != null
                val wirePayload = if (key != null) {
                    E2eeCrypto.encryptEnvelope(
                        key,
                        trimmed.toByteArray(Charsets.UTF_8),
                        "relay-req:$jobId".toByteArray(Charsets.UTF_8),
                    )
                } else {
                    trimmed
                }
                Network.call {
                    Graph.api.createRelayJob(
                        CreateRelayJobRequest(id = jobId, payload = wirePayload, encrypted = encrypted),
                    )
                }
                input = ""
                reload()
            }.onFailure { e ->
                if (e is CancellationException) throw e
                errorMsg = e.message ?: "发送远程指令失败"
            }
            sending = false
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text("远程管家")
                        Text(
                            if (e2eeEnabled) "🔒 端到端加密通道 · 电脑在线秒级执行"
                            else "标准 HTTPS 通道（可在设置开启 E2EE）",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回")
                    }
                },
                actions = {
                    IconButton(onClick = { scope.launch { reload() } }) {
                        Icon(Icons.Filled.Refresh, contentDescription = "刷新")
                    }
                },
            )
        },
    ) { padding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(horizontal = 14.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item {
                Card(
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
                ) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        OutlinedTextField(
                            value = input,
                            onValueChange = { input = it },
                            placeholder = { Text("远程派活给桌面 GAH 管家，例如：查今天待办、总结工作记录…") },
                            minLines = 2,
                            maxLines = 4,
                            modifier = Modifier.fillMaxWidth(),
                        )
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            listOf(
                                "今日待办与提醒" to "帮我查看今天及未来 7 天的待办与提醒，列出最重要的 3~5 项",
                                "总结最新下载文件" to "查看 workspace/00_Inbox 里最近记录的下载与桌面新文件摘要，帮我用简短要点总结重点",
                                "今日专注复盘" to "调用 activity_daily 和 todo_list，帮我生成今日专注复盘并存入 workspace/20_Wiki/，同时回传 5 行精华给我",
                                "整理电脑收件箱" to "扫描 workspace/00_Inbox 里的待整理笔记与新文件，按 workspace/RULES.md 给出清晰分类建议",
                                "生成今日晨报" to "汇总今天待办、收件箱新笔记与超过 7 天未动的项目，给我一份简明今日晨报",
                                "检查管家状态" to "检查电脑端 GoodyBox 状态与可用工具概况，用两句话汇报",
                            ).forEach { (label, fullPrompt) ->
                                AssistChip(
                                    onClick = { input = fullPrompt },
                                    label = { Text(label, style = MaterialTheme.typography.labelMedium) },
                                )
                            }
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                if (e2eeEnabled) {
                                    Icon(
                                        Icons.Filled.Lock,
                                        contentDescription = null,
                                        modifier = Modifier.size(14.dp),
                                        tint = MaterialTheme.colorScheme.primary,
                                    )
                                    Text(
                                        "AES-256-GCM 盲存加密",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.primary,
                                    )
                                }
                            }
                            Button(
                                onClick = { sendCommand(input) },
                                enabled = input.isNotBlank() && !sending,
                            ) {
                                if (sending) {
                                    CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                                } else {
                                    Icon(Icons.AutoMirrored.Filled.Send, contentDescription = null, modifier = Modifier.size(16.dp))
                                }
                                Spacer(Modifier.size(6.dp))
                                Text("派发给电脑")
                            }
                        }
                        errorMsg?.let {
                            Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
            }

            if (loading) {
                item {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(24.dp),
                        horizontalArrangement = Arrangement.Center,
                    ) {
                        CircularProgressIndicator(modifier = Modifier.size(24.dp))
                    }
                }
            } else if (jobs.isEmpty()) {
                item {
                    Card(
                        shape = RoundedCornerShape(14.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
                    ) {
                        Text(
                            "暂无远程指令记录。发送一条指令后，只要电脑端 GoodyBox 在线，GAH 管家会自动认领执行并加密回传结果。",
                            modifier = Modifier.padding(16.dp),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            } else {
                items(jobs, key = { it.id }) { job ->
                    RelayJobCard(job)
                }
            }
            item { Spacer(Modifier.height(16.dp)) }
        }
    }
}

@Composable
private fun RelayJobCard(job: DisplayRelayJob) {
    val isDesktopNotice = job.id.startsWith("desk-")
    val (statusLabel, badgeColor) = when {
        isDesktopNotice -> "电脑离桌推送" to MaterialTheme.colorScheme.primaryContainer
        job.status == "pending" -> "等待电脑认领" to MaterialTheme.colorScheme.secondaryContainer
        job.status == "running" -> "桌面执行中…" to MaterialTheme.colorScheme.primaryContainer
        job.status == "done" -> "已完成" to MaterialTheme.colorScheme.tertiaryContainer
        else -> "执行失败" to MaterialTheme.colorScheme.errorContainer
    }
    Card(
        shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Surface(color = badgeColor, shape = RoundedCornerShape(999.dp)) {
                    Text(
                        text = if (job.encrypted) "🔒 $statusLabel" else statusLabel,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 3.dp),
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Medium,
                    )
                }
                Text(
                    timeFmt.format(Instant.ofEpochMilli(job.createdAt).atZone(ZoneId.systemDefault())),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Text(job.command, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
            if (job.reply.isNotBlank()) {
                Surface(
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        job.reply,
                        modifier = Modifier.padding(10.dp),
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
            }
            if (job.error.isNotBlank()) {
                Text(job.error, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}
