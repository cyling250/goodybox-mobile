package com.goodybox.mobile.ui.day

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimePicker
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import com.goodybox.mobile.Graph
import com.goodybox.mobile.data.db.TaskEntity
import com.goodybox.mobile.lunar.Lunar
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.util.Locale

/** 日详情/编辑（PRD §7.2.3）：当日待办列表 + 新增/编辑（时刻、提前量、标题、简介） */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DayScreen(
    date: String,
    onBack: () -> Unit,
    onAddTodo: (String) -> Unit = {},
) {
    val scope = rememberCoroutineScope()
    val localDate = remember(date) {
        runCatching { LocalDate.parse(date) }.getOrElse { LocalDate.now() }
    }
    val tasks by Graph.repo.observeDate(localDate.toString()).collectAsState(initial = emptyList())

    var editing by remember { mutableStateOf<TaskEntity?>(null) }
    var deleting by remember { mutableStateOf<TaskEntity?>(null) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        val lunarLabel = remember(localDate.toString()) {
                            Lunar.dayLabel(localDate.year, localDate.monthValue, localDate.dayOfMonth)
                        }
                        Text("${localDate.monthValue}月${localDate.dayOfMonth}日 星期${"一二三四五六日"[localDate.dayOfWeek.value - 1]}")
                        Text(
                            "农历${Lunar.lunarMonthName(localDate.year, localDate.monthValue, localDate.dayOfMonth)}${Lunar.lunarDayName(localDate.year, localDate.monthValue, localDate.dayOfMonth)}" +
                                (lunarLabel.text.takeIf {
                                    lunarLabel.kind == Lunar.Kind.SOLAR_TERM || lunarLabel.kind == Lunar.Kind.HOLIDAY
                                }?.let { " · $it" } ?: ""),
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
            )
        },
        floatingActionButton = {
            // T-145b 用户决议：+ 跳转独立新增页，不再弹卡片对话框
            FloatingActionButton(onClick = { onAddTodo(localDate.toString()) }) {
                Icon(Icons.Filled.Add, contentDescription = "新增待办")
            }
        },
    ) { padding ->
        if (tasks.isEmpty()) {
            Column(
                modifier = Modifier.fillMaxSize().padding(padding),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text("这一天还没有待办", color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text("点右下角 ＋ 新增", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize().padding(padding).padding(horizontal = 16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                items(tasks, key = { it.uuid }) { t ->
                    // 增删/重排随 animateItem 平滑落位（T-146），入场的淡入由导航转场承担
                    TaskRow(
                        modifier = Modifier.animateItem(),
                        task = t,
                        onToggle = { scope.launch { Graph.repo.toggleDone(t.uuid) } },
                        onClick = { editing = t },
                        onDelete = { deleting = t },
                    )
                }
            }
        }
    }

    if (editing != null) {
        TaskEditor(
            existing = editing,
            onDismiss = {
                editing = null
            },
            onSave = { title, desc, done, time, remind ->
                scope.launch {
                    Graph.repo.save(
                        date = localDate.toString(),
                        uuid = editing?.uuid,
                        title = title,
                        desc = desc,
                        done = done,
                        time = time,
                        remindMinutes = remind,
                    )
                    editing = null
                }
            },
        )
    }

    deleting?.let { t ->
        AlertDialog(
            onDismissRequest = { deleting = null },
            title = { Text("删除待办") },
            text = { Text("确定删除「${t.title.ifBlank { t.text }}」吗？删除将同步到所有设备。") },
            confirmButton = {
                TextButton(onClick = {
                    scope.launch { Graph.repo.delete(t.uuid) }
                    deleting = null
                }) { Text("删除", color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = {
                TextButton(onClick = { deleting = null }) { Text("取消") }
            },
        )
    }
}

@Composable
private fun TaskRow(
    task: TaskEntity,
    modifier: Modifier = Modifier,
    onToggle: () -> Unit,
    onClick: () -> Unit,
    onDelete: () -> Unit,
) {
    val goody = com.goodybox.mobile.ui.theme.LocalGoodyTokens.current
    // 条目三色状态沿用桌面 TodoScheduler 口径：白=等待、绿=完成、红=超时（色值随方向）
    val overdue = !task.done && task.time.isNotBlank() && runCatching {
        LocalDateTime.of(LocalDate.parse(task.date), LocalTime.parse(task.time)).isBefore(LocalDateTime.now())
    }.getOrDefault(false)
    val stateColor = when {
        task.done -> goody.todoDone
        overdue -> goody.todoOver
        else -> MaterialTheme.colorScheme.onSurface
    }
    Row(
        modifier = modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Checkbox(checked = task.done, onCheckedChange = { onToggle() })
        Column(
            modifier = Modifier
                .weight(1f)
                .padding(vertical = 6.dp)
                .clickable(onClick = onClick),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    if (task.time.isBlank()) "全天" else task.time,
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                val remindText = when (task.remindMinutes) {
                    -1 -> null
                    0 -> "不提醒"
                    else -> "提前 ${task.remindMinutes} 分"
                }
                remindText?.let {
                    Text(it, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.tertiary)
                }
            }
            Text(
                task.title.ifBlank { task.text },
                style = MaterialTheme.typography.bodyLarge,
                color = stateColor,
                textDecoration = if (task.done) TextDecoration.LineThrough else null,
            )
            if (task.desc.isNotBlank()) {
                Text(
                    task.desc,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                )
            }
        }
        IconButton(onClick = onDelete) {
            Icon(Icons.Filled.Delete, contentDescription = "删除", tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

internal val REMIND_OPTIONS: List<Pair<Int, String>> = listOf(
    -1 to "跟随默认",
    0 to "不提醒",
    5 to "提前 5 分钟",
    10 to "提前 10 分钟",
    15 to "提前 15 分钟",
    30 to "提前 30 分钟",
    60 to "提前 1 小时",
    120 to "提前 2 小时",
    240 to "提前 4 小时",
    480 to "提前 8 小时",
    720 to "提前 12 小时",
)

internal fun remindLabel(v: Int): String =
    REMIND_OPTIONS.firstOrNull { it.first == v }?.second ?: "提前 $v 分钟"

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun TaskEditor(
    existing: TaskEntity?,
    onDismiss: () -> Unit,
    onSave: (title: String, desc: String, done: Boolean, time: String, remindMinutes: Int) -> Unit,
) {
    var title by rememberSaveable { mutableStateOf(existing?.title ?: "") }
    var desc by rememberSaveable { mutableStateOf(existing?.desc ?: "") }
    var done by rememberSaveable { mutableStateOf(existing?.done ?: false) }
    var time by rememberSaveable { mutableStateOf(existing?.time ?: "") }
    var remind by rememberSaveable { mutableStateOf(existing?.remindMinutes ?: -1) }
    var showTimePicker by remember { mutableStateOf(false) }
    var remindMenu by remember { mutableStateOf(false) }
    val canSave = title.isNotBlank() || desc.isNotBlank()

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (existing == null) "新增待办" else "编辑待办") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = title,
                    onValueChange = { title = it },
                    label = { Text("标题") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = desc,
                    onValueChange = { desc = it },
                    label = { Text("简介") },
                    modifier = Modifier.fillMaxWidth(),
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text("时间：" + (time.ifBlank { "全天" }))
                    Row {
                        TextButton(onClick = { showTimePicker = true }) { Text("选时间") }
                        if (time.isNotBlank()) {
                            TextButton(onClick = { time = "" }) { Text("改全天") }
                        }
                    }
                }
                Box {
                    OutlinedButton(onClick = { remindMenu = true }) {
                        Text("提醒：" + remindLabel(remind))
                    }
                    DropdownMenu(expanded = remindMenu, onDismissRequest = { remindMenu = false }) {
                        REMIND_OPTIONS.forEach { (v, label) ->
                            DropdownMenuItem(
                                text = { Text(label) },
                                onClick = {
                                    remind = v
                                    remindMenu = false
                                },
                            )
                        }
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(checked = done, onCheckedChange = { done = it })
                    Text("已完成")
                }
            }
        },
        confirmButton = {
            TextButton(enabled = canSave, onClick = { onSave(title.trim(), desc.trim(), done, time, remind) }) {
                Text("保存")
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } },
    )

    if (showTimePicker) {
        val initialState = runCatching { LocalTime.parse(time) }.getOrElse { LocalTime.of(9, 0) }
        val timeState = rememberTimePickerState(
            initialHour = initialState.hour,
            initialMinute = initialState.minute,
            is24Hour = Locale.getDefault().country != "US",
        )
        AlertDialog(
            onDismissRequest = { showTimePicker = false },
            title = { Text("选择时间") },
            text = { TimePicker(state = timeState) },
            confirmButton = {
                TextButton(onClick = {
                    time = String.format(Locale.ROOT, "%02d:%02d", timeState.hour, timeState.minute)
                    showTimePicker = false
                }) { Text("确定") }
            },
            dismissButton = {
                TextButton(onClick = { showTimePicker = false }) { Text("取消") }
            },
        )
    }
}
