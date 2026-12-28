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
import androidx.glance.appwidget.GlanceAppWidgetManager
import androidx.glance.appwidget.lazy.LazyColumn
import androidx.glance.appwidget.lazy.items
import androidx.glance.appwidget.provideContent
import androidx.glance.background
import androidx.glance.layout.Alignment
import androidx.glance.layout.Column
import androidx.glance.layout.Row
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.fillMaxWidth
import androidx.glance.layout.padding
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextStyle
import androidx.glance.unit.ColorProvider
import com.goodybox.mobile.Graph
import com.goodybox.mobile.MainActivity
import com.goodybox.mobile.data.db.TaskEntity
import com.goodybox.mobile.data.repo.TaskIds
import com.goodybox.mobile.ui.theme.GoodyTokens
import com.goodybox.mobile.ui.theme.LocalGoodyTokens
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime

/** Color 语义色 → Glance ColorProvider 简写 */
private fun cp(color: Color): ColorProvider = ColorProvider(color)

/**
 * 桌面待办卡片（T-145 用户决议）：放置即占满整行宽、桌面仅允许一张；范围与
 * 显完成两设置迁入 App 设置页（卡上双 pill 撤除——App 退后台后进程被缓存应用
 * 冻结器冻住，卡上广播动作被押后几分钟才投递，见 WidgetActionActivity 注）。
 * 卡片只留两类动作：点标头/条目进 App（activity 启动系统必解冻）、勾选框经
 * 跳板 activity 落库（刷新随仓库出口自动走）。
 */
class TodoListWidget : GlanceAppWidget() {

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        // 单实例裁定：多余实例渲染占位提示（保留最早一张为真身，删掉真身余卡自愈）
        val ids = GlanceAppWidgetManager(context).getGlanceIds(TodoListWidget::class.java)
        if (ids.size > 1 && ids.first() != id) {
            provideContent { DuplicatePlaceholder() }
            return
        }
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
            modifier = GlanceModifier.fillMaxSize().padding(10.dp)
                .background(cp(goody.panelSolid)),
        ) {
            // 标题行：文字即入口进 App（activity 启动解冻可靠；原双 pill 设置已迁 App 设置页）
            Row(
                modifier = GlanceModifier.fillMaxWidth().padding(vertical = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    if (scope == "all") "全部待办" else "今日待办 · ${today.monthValue}月${today.dayOfMonth}日",
                    style = TextStyle(color = cp(goody.textPrimary), fontSize = 12.sp, fontWeight = FontWeight.Bold),
                    modifier = GlanceModifier.defaultWeight().padding(end = 4.dp)
                        .clickable(onClick = actionStartActivity(MainActivity::class.java)),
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
                    // itemId 走 TaskIds 的 64 位无符号映射：原 hashCode() 只有 32 位，
                    // 且可能落在 NO_ID(-1) 上导致条目复用错行（见 TaskIds.widgetItemId）
                    items(tasks, itemId = { TaskIds.widgetItemId(it.uuid) }) { t ->
                        TaskRow(t, showDone)
                    }
                }
            }
        }
    }

    /** 单实例裁定占位：第二张及以后的卡只显示这句 */
    @Composable
    private fun DuplicatePlaceholder() {
        val goody = LocalGoodyTokens.current
        Column(
            modifier = GlanceModifier.fillMaxSize().padding(6.dp)
                .background(cp(goody.panelSolid)),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                "桌面只允许一张待办卡片，请移除这一张",
                style = TextStyle(color = cp(goody.textSecondary), fontSize = 10.sp),
            )
        }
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
            modifier = GlanceModifier.fillMaxWidth().padding(vertical = 3.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            CheckBox(
                checked = task.done,
                onCheckedChange = actionStartActivity(
                    WidgetActionActivity::class.java,
                    actionParametersOf(WidgetActionActivity.KEY_UUID to task.uuid),
                ),
            )
            // T-145b 用户决议：点条目不再进 App（避免误触整卡跳转），只有标头行进 App
            Column(
                modifier = GlanceModifier.defaultWeight().padding(start = 6.dp),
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
}

class TodoListWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = TodoListWidget()
}
