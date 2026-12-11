package com.goodybox.mobile.widget

import android.content.Context
import android.content.res.Configuration
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.action.ActionParameters
import androidx.glance.action.actionParametersOf
import androidx.glance.action.actionStartActivity
import androidx.glance.action.clickable
import androidx.glance.appwidget.CheckBox
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import androidx.glance.appwidget.action.ActionCallback
import androidx.glance.appwidget.action.actionRunCallback
import androidx.glance.appwidget.lazy.LazyColumn
import androidx.glance.appwidget.lazy.items
import androidx.glance.appwidget.provideContent
import androidx.glance.background
import androidx.glance.layout.Alignment
import androidx.glance.layout.Column
import androidx.glance.layout.Row
import androidx.glance.layout.Spacer
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.fillMaxWidth
import androidx.glance.layout.padding
import androidx.glance.layout.width
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextStyle
import androidx.glance.unit.ColorProvider
import com.goodybox.mobile.Graph
import com.goodybox.mobile.MainActivity
import com.goodybox.mobile.data.db.TaskEntity
import com.goodybox.mobile.ui.theme.GoodyTokens
import com.goodybox.mobile.ui.theme.LocalGoodyTokens
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime

/** Color 语义色 → Glance ColorProvider 简写 */
private fun cp(color: Color): ColorProvider = ColorProvider(color)

/**
 * 桌面待办卡片（用户 2026-12-12 需求）：卡片上自带两组切换——
 * 【今日/全部】范围切换、【显示/隐藏已完成】过滤，逻辑全在卡片侧
 * （偏好落 DataStore，两 Action 触发即改即刷）；列表一条一条展示，
 * 勾选框桌面直接 toggle（走仓库出口自动同步），点条目进 App 日详情。
 */
class TodoListWidget : GlanceAppWidget() {

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val today = LocalDate.now()
        val scope = Graph.prefs.todoScope()
        val showDone = Graph.prefs.todoShowDone()
        val all = Graph.db.taskDao().all()
        var tasks = if (scope == "all") {
            all.sortedWith(compareBy({ it.date }, { it.time.ifBlank { "00:00" } }, { it.uuid }))
        } else {
            all.filter { it.date == today.toString() }
                .sortedWith(compareBy({ it.time.ifBlank { "00:00" } }, { it.uuid }))
        }
        if (!showDone) tasks = tasks.filter { !it.done }

        val dark = (context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) ==
            Configuration.UI_MODE_NIGHT_YES
        val tokens = com.goodybox.mobile.ui.theme.GoodyPalette.tokens(Graph.prefs.calendarTheme(), dark)
        provideContent {
            androidx.compose.runtime.CompositionLocalProvider(
                com.goodybox.mobile.ui.theme.LocalGoodyTokens provides tokens,
            ) {
                Content(today, scope, showDone, tasks)
            }
        }
    }

    @Composable
    private fun Content(today: LocalDate, scope: String, showDone: Boolean, tasks: List<TaskEntity>) {
        val goody = LocalGoodyTokens.current
        Column(
            modifier = GlanceModifier.fillMaxSize().padding(6.dp)
                .background(cp(goody.panelSolid)),
        ) {
            // 控制区：标题 + 【今日/全部】 + 【显完成/隐完成】
            Row(
                modifier = GlanceModifier.fillMaxWidth().padding(vertical = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    if (scope == "all") "全部待办" else "今日待办 · ${today.monthValue}月${today.dayOfMonth}日",
                    style = TextStyle(color = cp(goody.textPrimary), fontSize = 11.sp, fontWeight = FontWeight.Bold),
                    modifier = GlanceModifier.defaultWeight(),
                )
                Pill(
                    "今日", scope == "today", goody,
                    actionRunCallback<ToggleScopeAction>(actionParametersOf(ToggleScopeAction.KEY_VALUE to "today")),
                )
                Spacer(modifier = GlanceModifier.width(3.dp))
                Pill(
                    "全部", scope == "all", goody,
                    actionRunCallback<ToggleScopeAction>(actionParametersOf(ToggleScopeAction.KEY_VALUE to "all")),
                )
                Spacer(modifier = GlanceModifier.width(6.dp))
                Pill(
                    if (showDone) "显完成" else "隐完成", showDone, goody,
                    // 无参纯翻转：RemoteViews extras 陈旧也不会吞掉点击
                    actionRunCallback<ToggleShowDoneAction>(),
                )
            }
            if (tasks.isEmpty()) {
                Column(
                    modifier = GlanceModifier.fillMaxSize(),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        if (scope == "today") "今天没有待办" else "还没有任何待办",
                        style = TextStyle(color = cp(goody.textSecondary), fontSize = 10.sp),
                    )
                }
            } else {
                LazyColumn(modifier = GlanceModifier.fillMaxSize().padding(top = 2.dp)) {
                    items(tasks, itemId = { it.uuid.hashCode().toLong() }) { t ->
                        TaskRow(t, showDone)
                    }
                }
            }
        }
    }

    /** 切换 pill：选中=朱砂底白字；未选中=墨字透底（两态都保持"可按"观感，不做成灰禁用样） */
    @Composable
    private fun Pill(text: String, active: Boolean, goody: GoodyTokens, action: androidx.glance.action.Action) {
        Text(
            text,
            modifier = GlanceModifier
                .background(cp(if (active) goody.accentWarm else Color.Transparent))
                .padding(horizontal = 4.dp, vertical = 1.dp)
                .clickable(onClick = action),
            style = TextStyle(
                color = cp(if (active) goody.panelSolid else goody.textPrimary),
                fontSize = 9.sp,
                fontWeight = if (active) FontWeight.Bold else FontWeight.Normal,
            ),
        )
    }

    @Composable
    private fun TaskRow(task: TaskEntity, showDone: Boolean) {
        val goody = LocalGoodyTokens.current
        // 三色状态沿用桌面 TodoScheduler 口径：白=等待、绿=完成、红=超时（色随方向）
        val overdue = !task.done && task.time.isNotBlank() && runCatching {
            LocalDateTime.of(LocalDate.parse(task.date), LocalTime.parse(task.time)).isBefore(LocalDateTime.now())
        }.getOrDefault(false)
        val titleColor = when {
            task.done -> cp(goody.todoDone)
            overdue -> cp(goody.todoOver)
            else -> cp(goody.textPrimary)
        }
        Row(
            modifier = GlanceModifier.fillMaxWidth().padding(vertical = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            CheckBox(
                checked = task.done,
                onCheckedChange = actionRunCallback<ToggleDoneAction>(
                    parameters = actionParametersOf(TodoListWidget.KEY_UUID to task.uuid),
                ),
            )
            Column(
                modifier = GlanceModifier.defaultWeight().padding(start = 4.dp)
                    .clickable(
                        onClick = actionStartActivity(
                            MainActivity::class.java,
                            actionParametersOf(MainActivity.OPEN_DATE_KEY to task.date),
                        ),
                    ),
            ) {
                val datePrefix = if (task.date == LocalDate.now().toString()) "" else "${task.date.substring(5)} "
                Text(
                    datePrefix + task.time.ifBlank { "全天" },
                    style = TextStyle(color = cp(goody.textSecondary), fontSize = 9.sp),
                )
                Text(
                    (if (task.done) "✓ " else "") + task.title.ifBlank { task.text },
                    style = TextStyle(color = titleColor, fontSize = 11.sp),
                    maxLines = 1,
                )
            }
        }
    }

    companion object {
        val KEY_UUID: ActionParameters.Key<String> = ActionParameters.Key("todo_uuid")
    }
}

/** 桌面勾选完成/撤销：走仓库统一出口（落库 → 重排提醒 → 防抖同步 → 刷新小组件） */
class ToggleDoneAction : ActionCallback {
    override suspend fun onAction(context: Context, glanceId: GlanceId, parameters: ActionParameters) {
        val uuid = parameters[TodoListWidget.KEY_UUID] ?: return
        android.util.Log.i(TAG, "桌面小组件勾选 toggle：uuid=$uuid")
        Graph.repo.toggleDone(uuid)
    }

    companion object {
        private const val TAG = "goodybox-widget"
    }
}

/** 卡片上切换【今日/全部】 */
class ToggleScopeAction : ActionCallback {
    override suspend fun onAction(context: Context, glanceId: GlanceId, parameters: ActionParameters) {
        val v = parameters[KEY_VALUE] ?: return
        android.util.Log.i(TAG, "待办卡片切换范围：$v")
        Graph.prefs.setTodoScope(v)
        WidgetsUpdater.refreshAll(context)
    }

    companion object {
        private const val TAG = "goodybox-widget"
        val KEY_VALUE: ActionParameters.Key<String> = ActionParameters.Key("value")
    }
}

/** 卡片上切换【显示/隐藏已完成】：无参纯翻转（每次点击必读当前值取反） */
class ToggleShowDoneAction : ActionCallback {
    override suspend fun onAction(context: Context, glanceId: GlanceId, parameters: ActionParameters) {
        val cur = Graph.prefs.todoShowDone()
        android.util.Log.i(TAG, "待办卡片切换显示已完成：$cur → ${!cur}")
        Graph.prefs.setTodoShowDone(!cur)
        WidgetsUpdater.refreshAll(context)
    }

    companion object {
        private const val TAG = "goodybox-widget"
    }
}

class TodoListWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = TodoListWidget()
}
