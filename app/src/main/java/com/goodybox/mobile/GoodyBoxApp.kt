package com.goodybox.mobile

import android.app.Application
import com.goodybox.mobile.remind.ReminderScheduler
import com.goodybox.mobile.widget.WidgetsUpdater
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

class GoodyBoxApp : Application() {
    override fun onCreate() {
        super.onCreate()
        Graph.init(this)
        ReminderScheduler.ensureChannel(this)
        // 进程拉起即重排提醒 + 刷新小组件（覆盖应用升级/清理后台场景；
        // 开机场景由 BootReceiver 兜底）
        CoroutineScope(Dispatchers.IO).launch {
            ReminderScheduler.recomputeAll(this@GoodyBoxApp)
            WidgetsUpdater.refreshAll(this@GoodyBoxApp)
        }
    }
}
