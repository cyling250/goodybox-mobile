package com.goodybox.mobile.widget

import android.app.Activity
import android.os.Bundle
import androidx.glance.action.ActionParameters
import com.goodybox.mobile.Graph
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
        // Glance actionStartActivity 的参数传递口径做双路解析 + 全量日志：
        // 主路 intent.getStringExtra(key.name)，兜底遍历 extras 取首个形如 uuid 的字符串
        val extras = intent?.extras
        var uuid = intent?.getStringExtra(KEY_UUID.name)
        if (uuid.isNullOrBlank() && extras != null) {
            for (key in extras.keySet()) {
                val v = extras.getString(key)
                if (v != null && v.length == 36 && v.count { it == '-' } == 4) {
                    uuid = v
                    break
                }
            }
        }
        android.util.Log.i(
            "goodybox-widget",
            "WidgetActionActivity uuid=$uuid data=${intent?.data} extraKeys=${extras?.keySet()?.toList()}",
        )
        if (uuid.isNullOrBlank()) return
        CoroutineScope(SupervisorJob() + Dispatchers.Default).launch {
            Graph.repo.toggleDone(uuid)
        }
    }

    companion object {
        val KEY_UUID: ActionParameters.Key<String> = ActionParameters.Key("todo_uuid")
    }
}
