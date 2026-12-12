package com.goodybox.mobile.sync

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.goodybox.mobile.Graph
import com.goodybox.mobile.R

/**
 * 前台常驻同步服务（T-147 用户决议：后台 30 秒内跨端可见，不能被后台杀死）。
 *
 * 原理：前台服务的宿主进程处于前台态——Android 不冻结、不清理（缓存应用冻结器
 * do_freezer_trap 对前台态失效），引擎长轮询因此在后台真实存活，远端变更秒级
 * 唤醒对账；引擎本体在进程级 scope，服务只负责「持住前台态 + 常驻通知」，
 * START_STICKY 被杀自动重启，onCreate 里幂等重挂长轮询。
 *
 * FGS 类型用 specialUse：dataSync 类型在 Android 15 起有 6 小时/日 的硬限，
 * 自签 APK 不上商店，specialUse 无时长限制（subtype 备注用途，见 Manifest）。
 * 权限：POST_NOTIFICATIONS（登录态启动时已向用户申请）+ 电池优化白名单
 * （设置→提醒页按钮引导，荣耀机型必做）。
 */
class SyncForegroundService : Service() {

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        startForegroundCompat()
        Graph.engine.startWaitLoop() // 幂等：服务被杀重启（START_STICKY）后自愈
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int = START_STICKY

    private fun startForegroundCompat() {
        val nm = getSystemService(NotificationManager::class.java)
        if (Build.VERSION.SDK_INT >= 26) {
            nm.createNotificationChannel(
                NotificationChannel(CHANNEL_ID, "后台同步", NotificationManager.IMPORTANCE_MIN).apply {
                    setShowBadge(false)
                    setDescription("保持待办跨端实时同步")
                },
            )
        }
        val notification = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle("GoodyBox 同步")
            .setContentText("待办跨端实时同步已开启")
            .setOngoing(true)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .build()
        if (Build.VERSION.SDK_INT >= 29) {
            startForeground(NOTIF_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        } else {
            startForeground(NOTIF_ID, notification)
        }
    }

    companion object {
        private const val CHANNEL_ID = "goodybox_sync"
        private const val NOTIF_ID = 1001

        /** 登录态调用：拉起常驻同步（重复调用幂等，复用同一服务实例） */
        fun start(context: Context) {
            ContextCompat.startForegroundService(
                context,
                Intent(context, SyncForegroundService::class.java),
            )
        }

        /** 登出/登录失效调用 */
        fun stop(context: Context) {
            context.stopService(Intent(context, SyncForegroundService::class.java))
        }
    }
}
