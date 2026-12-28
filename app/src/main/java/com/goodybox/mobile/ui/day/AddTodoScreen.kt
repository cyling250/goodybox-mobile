package com.goodybox.mobile.ui.day

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.goodybox.mobile.Graph
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import java.time.LocalDate

/**
 * 新增待办独立页（T-145b 用户决议：+ 不再弹卡片对话框，整页编辑）：
 * 字段组共用 TodoFormFields（工单 M4 收敛），本屏只留壳、保存走 repo.save
 * 统一出口（uuid=null 新增）。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AddTodoScreen(
    date: String,
    onDone: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    val localDate = remember(date) {
        runCatching { LocalDate.parse(date) }.getOrElse { LocalDate.now() }
    }
    val form = rememberTodoFormState(null)
    val canSave = form.canSave

    // 工单 M1：UI 出口兜底——落库异常收进 lastError 呈现，不再击穿协程崩溃
    fun launchSafely(block: suspend () -> Unit) {
        scope.launch {
            runCatching { block() }.onFailure { e ->
                if (e is CancellationException) throw e // 工单 M2：取消不吞，原样上抛
                android.util.Log.e("goodybox-ui", "待办操作失败", e)
                Graph.engine.reportError("操作失败：${e.message ?: "未知错误"}")
            }
        }
    }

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
                        launchSafely {
                            Graph.repo.save(
                                date = localDate.toString(),
                                uuid = null,
                                title = form.title.value.trim(),
                                desc = form.desc.value.trim(),
                                done = form.done.value,
                                time = form.time.value,
                                remindMinutes = form.remindMinutes.value,
                            )
                            onDone()
                        }
                    }) { Text("保存") }
                },
            )
        },
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                // 工单 M4 键盘遮挡：Scaffold 的内容 padding 不含 IME（material3 1.3
                // 只并 systemBars），先声明已消费 Scaffold padding 再补 imePadding，
                // 避免键盘弹出时导航栏高度被重复计入；配合 verticalScroll，表单
                // 底部字段不再被键盘顶住够不着
                .consumeWindowInsets(padding)
                .imePadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 24.dp, vertical = 20.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            TodoFormFields(form)
            Text(
                "日期：${localDate.year}年${localDate.monthValue}月${localDate.dayOfMonth}日",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}
