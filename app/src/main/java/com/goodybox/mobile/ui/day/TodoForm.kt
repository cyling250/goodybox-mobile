package com.goodybox.mobile.ui.day

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimePicker
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import com.goodybox.mobile.data.db.TaskEntity
import java.time.LocalTime
import java.util.Locale

/**
 * 待办表单共享件（工单 M4 收敛）：DayScreen 编辑弹窗与 AddTodoScreen 新增页的
 * 字段组（标题/简介/时间行/提醒下拉/完成勾选 + TimePicker 弹窗）原本是两份近乎
 * 全量复制，收敛为 TodoFormState + TodoFormFields 唯一出处，两屏只留壳与提交。
 */

/** 提醒选项表（分钟提前量 → 文案），两屏下拉共用 */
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

/**
 * 表单状态 holder：五个字段参与状态恢复（rememberSaveable，进程重建不丢），
 * 两个弹窗开关是瞬态。canSave 口径两屏一致：标题或简介任一非空白即可保存。
 */
internal class TodoFormState(
    val title: MutableState<String>,
    val desc: MutableState<String>,
    val done: MutableState<Boolean>,
    val time: MutableState<String>,
    val remindMinutes: MutableState<Int>,
) {
    /** TimePicker 弹窗开关（瞬态，不参与恢复） */
    var showTimePicker by mutableStateOf(false)
    /** 提醒下拉展开（瞬态，不参与恢复） */
    var remindMenuOpen by mutableStateOf(false)

    val canSave: Boolean
        get() = title.value.isNotBlank() || desc.value.isNotBlank()
}

/** 从已有待办初始化（编辑弹窗传原任务）；新增页传 null，即全空默认 */
@Composable
internal fun rememberTodoFormState(existing: TaskEntity?): TodoFormState {
    val title = rememberSaveable { mutableStateOf(existing?.title ?: "") }
    val desc = rememberSaveable { mutableStateOf(existing?.desc ?: "") }
    val done = rememberSaveable { mutableStateOf(existing?.done ?: false) }
    val time = rememberSaveable { mutableStateOf(existing?.time ?: "") }
    val remind = rememberSaveable { mutableStateOf(existing?.remindMinutes ?: -1) }
    return remember(title, desc, done, time, remind) {
        TodoFormState(title, desc, done, time, remind)
    }
}

/**
 * 字段组（不自带容器 Column）：标题/简介/时间行/提醒下拉/完成勾选，末尾挂
 * TimePicker 弹窗。外层容器与节奏由调用方提供（编辑弹窗 8dp、新增页 16dp，
 * 两屏原有间距各自保留）。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun TodoFormFields(state: TodoFormState) {
    val context = LocalContext.current
    OutlinedTextField(
        value = state.title.value,
        onValueChange = { state.title.value = it },
        label = { Text("标题") },
        singleLine = true,
        modifier = Modifier.fillMaxWidth(),
    )
    OutlinedTextField(
        value = state.desc.value,
        onValueChange = { state.desc.value = it },
        label = { Text("简介") },
        modifier = Modifier.fillMaxWidth(),
    )
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text("时间：" + (state.time.value.ifBlank { "全天" }))
        Row {
            TextButton(onClick = { state.showTimePicker = true }) { Text("选时间") }
            if (state.time.value.isNotBlank()) {
                TextButton(onClick = { state.time.value = "" }) { Text("改全天") }
            }
        }
    }
    Box {
        OutlinedButton(onClick = { state.remindMenuOpen = true }) {
            Text("提醒：" + remindLabel(state.remindMinutes.value))
        }
        DropdownMenu(expanded = state.remindMenuOpen, onDismissRequest = { state.remindMenuOpen = false }) {
            REMIND_OPTIONS.forEach { (v, label) ->
                DropdownMenuItem(
                    text = { Text(label) },
                    onClick = {
                        state.remindMinutes.value = v
                        state.remindMenuOpen = false
                    },
                )
            }
        }
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Checkbox(checked = state.done.value, onCheckedChange = { state.done.value = it })
        Text("已完成")
    }

    if (state.showTimePicker) {
        val initialState = runCatching { LocalTime.parse(state.time.value) }.getOrElse { LocalTime.of(9, 0) }
        val timeState = rememberTimePickerState(
            initialHour = initialState.hour,
            initialMinute = initialState.minute,
            // 12/24 小时制跟系统设置走（工单 M3），不再以地区为 US 粗判
            is24Hour = android.text.format.DateFormat.is24HourFormat(context),
        )
        AlertDialog(
            onDismissRequest = { state.showTimePicker = false },
            title = { Text("选择时间") },
            text = { TimePicker(state = timeState) },
            confirmButton = {
                TextButton(onClick = {
                    // 时间串格式化统一 ROOT（工单 M4 收敛）：原编辑弹窗 ROOT、新增页 US
                    // 是同串无效变体，取机器可读口径的一处
                    state.time.value = String.format(Locale.ROOT, "%02d:%02d", timeState.hour, timeState.minute)
                    state.showTimePicker = false
                }) { Text("确定") }
            },
            dismissButton = {
                TextButton(onClick = { state.showTimePicker = false }) { Text("取消") }
            },
        )
    }
}
