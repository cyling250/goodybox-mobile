package com.goodybox.mobile.ui.calendar

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.goodybox.mobile.Graph
import com.goodybox.mobile.data.db.DateCount
import com.goodybox.mobile.data.repo.SyncState
import com.goodybox.mobile.lunar.Lunar
import com.goodybox.mobile.ui.rememberNow
import com.goodybox.mobile.ui.theme.GoodyMotion
import com.goodybox.mobile.ui.theme.LocalGoodyTokens
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.YearMonth
import java.time.format.DateTimeFormatter

/**
 * 月历主视图（PRD §7.2.2）：公历大字 + 农历/节气/节日小字 + 每日待办圆点，
 * 观感延续桌面日历；今日高亮，点格进日详情，下拉刷新手动对账。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CalendarScreen(
    onOpenDay: (String) -> Unit,
    onOpenSettings: () -> Unit,
    onOpenRemote: () -> Unit = {},
    onAddTodo: (String) -> Unit = {},
) {
    val scope = rememberCoroutineScope()
    var year by rememberSaveable { mutableIntStateOf(LocalDate.now().year) }
    var month by rememberSaveable { mutableIntStateOf(LocalDate.now().monthValue) }
    val current = YearMonth.of(year, month)
    val syncState by Graph.engine.state.collectAsState()
    val counts by Graph.repo
        .observeCounts(current.atDay(1).toString(), current.atEndOfMonth().toString())
        .collectAsState(initial = emptyList())
    val countsByDate = remember(counts) { counts.associateBy { it.date } }
    // 「今日」取每分钟一跳的响应式时刻（工单 M3）：跨午夜后今日高亮自动翻面
    val today = rememberNow().toLocalDate()
    val goody = LocalGoodyTokens.current

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        // 工单 M4：顶栏定名 GoodyBox——月份与翻页行重复显示，去冗余
                        // 只留翻页行一处；同步状态副行保留
                        Text("GoodyBox")
                        Text(
                            syncSubtitle(syncState),
                            style = MaterialTheme.typography.labelSmall,
                            color = syncState.lastError?.let { MaterialTheme.colorScheme.error }
                                ?: MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                },
                actions = {
                    IconButton(onClick = onOpenRemote) {
                        Icon(Icons.AutoMirrored.Filled.Send, contentDescription = "远程管家")
                    }
                    IconButton(onClick = onOpenSettings) {
                        Icon(Icons.Filled.Settings, contentDescription = "设置")
                    }
                },
            )
        },
        floatingActionButton = {
            // 工单 M3：FAB 直达新增页（少一步高频操作），不再绕道日详情
            FloatingActionButton(onClick = { onAddTodo(today.toString()) }) {
                Icon(Icons.Filled.Add, contentDescription = "新增今日待办")
            }
        },
    ) { padding ->
        PullToRefreshBox(
            isRefreshing = syncState.syncing,
            onRefresh = { scope.launch { Graph.engine.requestSyncNow() } },
            modifier = Modifier.padding(padding).fillMaxSize(),
        ) {
            Column(Modifier.fillMaxSize().padding(horizontal = 16.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    IconButton(onClick = {
                        val prev = current.minusMonths(1)
                        year = prev.year
                        month = prev.monthValue
                    }) {
                        Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, "上个月")
                    }
                    Text("${year}年${month}月", style = MaterialTheme.typography.titleMedium)
                    IconButton(onClick = {
                        val next = current.plusMonths(1)
                        year = next.year
                        month = next.monthValue
                    }) {
                        Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, "下个月")
                    }
                }
                Row(Modifier.fillMaxWidth()) {
                    // 周末列染（桌面惯例：六/日朱砂日期字）
                    listOf("一", "二", "三", "四", "五", "六", "日").forEachIndexed { i, it ->
                        Text(
                            it,
                            modifier = Modifier.weight(1f),
                            textAlign = TextAlign.Center,
                            style = MaterialTheme.typography.labelMedium,
                            color = if (i >= 5) goody.accentWarm else MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                // 月切换（T-146）：整月网格随翻页方向滑动+淡入淡出（360ms 减速进、
                // 加速出），单主角不添乱；系统移除动画时 AnimatedContent 直达终态
                AnimatedContent(
                    targetState = current,
                    // 工单 M4：5 行月/6 行月切换时容器高度平滑过渡（Motion 快速档），
                    // 翻月不再因整月少一行/多一行而整体跳变
                    modifier = Modifier.animateContentSize(
                        tween(GoodyMotion.FAST, easing = GoodyMotion.Decel),
                    ),
                    transitionSpec = {
                        val dir = if (targetState > initialState) 1 else -1
                        (slideInHorizontally(tween(GoodyMotion.BASE, easing = GoodyMotion.Decel)) {
                            if (dir > 0) it else -it
                        } + fadeIn(tween(GoodyMotion.BASE, easing = GoodyMotion.Decel))) togetherWith
                            (slideOutHorizontally(tween(GoodyMotion.BASE, easing = GoodyMotion.Standard)) {
                                if (dir > 0) -it / 3 else it / 3
                            } + fadeOut(tween(GoodyMotion.FAST + 40)))
                    },
                    label = "month-grid",
                ) { m ->
                    val leading = m.atDay(1).dayOfWeek.value - 1 // 周一为首
                    val days = m.lengthOfMonth()
                    val rows = (leading + days + 6) / 7
                    Column {
                        for (r in 0 until rows) {
                            Row(Modifier.fillMaxWidth()) {
                                for (c in 0 until 7) {
                                    val index = r * 7 + c - leading
                                    Box(
                                        Modifier
                                            .weight(1f)
                                            .aspectRatio(0.9f)
                                            .padding(1.dp),
                                    ) {
                                        if (index in 0 until days) {
                                            val d = m.atDay(index + 1)
                                            DayCell(
                                                date = d,
                                                isToday = d == today,
                                                isWeekend = c >= 5,
                                                count = countsByDate[d.toString()],
                                                modifier = Modifier.fillMaxSize(),
                                                onClick = { onOpenDay(d.toString()) },
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
                Spacer(Modifier.height(6.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Dot(goody.todoWaiting)
                    Text(" 等待　", style = MaterialTheme.typography.labelSmall)
                    Dot(goody.todoDone)
                    Text(" 完成　", style = MaterialTheme.typography.labelSmall)
                    Text("列表内红色 = 超时（桌面同口径）", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }
}

@Composable
private fun DayCell(
    date: LocalDate,
    isToday: Boolean,
    isWeekend: Boolean,
    count: DateCount?,
    modifier: Modifier,
    onClick: () -> Unit,
) {
    val label = remember(date.toString()) {
        Lunar.dayLabel(date.year, date.monthValue, date.dayOfMonth)
    }
    val goody = LocalGoodyTokens.current
    Column(
        modifier = modifier.clickable(onClick = onClick),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(1.dp, Alignment.CenterVertically),
    ) {
        Box(
            modifier = Modifier
                .size(30.dp)
                .background(
                    if (isToday) MaterialTheme.colorScheme.primary else Color.Transparent,
                    CircleShape,
                ),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                "${date.dayOfMonth}",
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = if (isToday) FontWeight.Bold else FontWeight.Normal,
                color = when {
                    isToday -> MaterialTheme.colorScheme.onPrimary
                    isWeekend -> goody.accentWarm
                    else -> MaterialTheme.colorScheme.onSurface
                },
            )
        }
        Text(
            label.text,
            style = MaterialTheme.typography.labelSmall,
            maxLines = 1,
            color = when (label.kind) {
                Lunar.Kind.SOLAR_TERM -> goody.solarTerm
                Lunar.Kind.HOLIDAY -> goody.accentWarm
                Lunar.Kind.LUNAR_MONTH -> goody.solarTerm
                Lunar.Kind.LUNAR -> MaterialTheme.colorScheme.onSurfaceVariant
            },
        )
        if (count != null && count.cnt > 0) {
            val total = minOf(count.cnt, 3)
            val greenDots = minOf(count.doneCnt, total)
            val grayDots = total - greenDots
            Row(horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                repeat(greenDots) { Dot(goody.todoDone) }
                repeat(grayDots) { Dot(goody.todoWaiting) }
            }
        }
    }
}

@Composable
private fun Dot(color: Color) {
    Box(
        Modifier
            .size(5.dp)
            .background(color, CircleShape),
    )
}

private fun syncSubtitle(state: SyncState): String = when {
    state.syncing -> "同步中…"
    state.lastError != null -> "同步异常：${state.lastError}"
    state.lastSyncAt > 0 -> "上次同步 " + DateTimeFormatter.ofPattern("HH:mm").format(
        java.time.Instant.ofEpochMilli(state.lastSyncAt).atZone(java.time.ZoneId.systemDefault()),
    ) + if (state.pendingCount > 0) " · 待推 ${state.pendingCount}" else ""
    else -> "尚未同步"
}
