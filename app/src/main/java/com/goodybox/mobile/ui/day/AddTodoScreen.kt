package com.goodybox.mobile.ui.day

import android.content.Context
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.goodybox.mobile.Graph
import com.goodybox.mobile.remind.ReminderScheduler
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.LocalTime
import java.util.Locale

/**
 * 新增待办独立页（T-145b 用户决议：+ 不再弹卡片对话框，整页编辑）：
 * 标题/简介/时间/提醒/已完成，保存走 repo.save 统一出口（uuid=null 新增）。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AddTodoScreen(
    date: String,
    onDone: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val localDate = remember(date) {
        runCatching { LocalDate.parse(date) }.getOrElse { LocalDate.now() }
    }
    var title by rememberSaveable { mutableStateOf("") }
    var desc by rememberSaveable { mutableStateOf("") }
    var done by rememberSaveable { mutableStateOf(false) }
    var time by rememberSaveable { mutableStateOf("") }
    var remind by rememberSaveable { mutableStateOf(-1) }
    var showTimePicker by remember { mutableStateOf(false) }
    var remindMenu by remember { mutableStateOf(false) }
    val canSave = title.isNotBlank() || desc.isNotBlank()

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("新增待办") },
                navigationIcon = {
                    IconButton(onClick = onDone) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回")
                    }
                },
                actions = {
                    TextButton(enabled = canSave, onClick = {
                        scope.launch {
                            Graph.repo.save(
                                date = localDate.toString(),
                                uuid = null,
                                title = title.trim(),
                                desc = desc.trim(),
                                done = done,
                                time = time,
                                remindMinutes = remind,
                            )
                            onDone()
                        }
                    }) { Text("保存") }
                },
            )
        },
    ) { padding ->
        Column(
            modifier = Modifier.fillMaxSize().padding(padding).padding(horizontal = 24.dp, vertical = 20.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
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
            Text(
                "日期：${localDate.year}年${localDate.monthValue}月${localDate.dayOfMonth}日",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }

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
                    time = String.format(Locale.US, "%02d:%02d", timeState.hour, timeState.minute)
                    showTimePicker = false
                }) { Text("确定") }
            },
            dismissButton = {
                TextButton(onClick = { showTimePicker = false }) { Text("取消") }
            },
        )
    }
}
