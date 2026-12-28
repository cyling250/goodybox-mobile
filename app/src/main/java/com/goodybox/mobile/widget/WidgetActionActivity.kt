package com.goodybox.mobile.widget

import android.app.Activity
import android.os.Bundle
import androidx.glance.action.ActionParameters
import com.goodybox.mobile.Graph
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * 小组件勾选跳板（Theme.NoDisplay）：App 退后台后进程会被缓存应用冻结器冻住
 * （实测全部线程停 do_freezer_trap、cgroup.freeze=1），广播型 action
 * （actionRunCallback）被系统押后到下次解冻才投递——桌面观感即「点了没反应，
 * 几分钟后突然全生效」。activity 启动系统必解冻，故卡片上唯一的写动作（勾选
 * 完成）改走本跳板：解冻 → finish → 异步落库（repo.toggleDone 出口自带重排
 * 提醒、防抖同步与刷新卡片）。
 */
class WidgetActionActivity : Activity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        finish()
        // Glance actionStartActivity 主路传参：intent.getStringExtra(key.name)。
        // 历史兜底已删：「36 字符 + 4 连字符」的 UUID 启发式永不命中——本 App 条目
        // id 是 8/16 位 hex（协议 §3；本轮起新条目 16 位，旧 8 位共存），不是标准 UUID。
        // 这里只按字符串透传，不解析、不校验长度，故新旧两种长度都吃得住
        val uuid = intent?.getStringExtra(KEY_UUID.name)
        if (uuid.isNullOrBlank()) return
        CoroutineScope(SupervisorJob() + Dispatchers.Default).launch {
            // 工单 M1：跳板 activity 已 finish，落库异常就地收口进 lastError，不再崩进程
            runCatching { Graph.repo.toggleDone(uuid) }.onFailure { e ->
                if (e is CancellationException) throw e // 工单 M2：取消不吞，原样上抛
                android.util.Log.e("goodybox-widget", "widget 勾选失败 uuid=$uuid", e)
                Graph.engine.reportError("勾选失败：${e.message ?: "未知错误"}")
            }
        }
    }

    companion object {
        val KEY_UUID: ActionParameters.Key<String> = ActionParameters.Key("todo_uuid")
    }
}
