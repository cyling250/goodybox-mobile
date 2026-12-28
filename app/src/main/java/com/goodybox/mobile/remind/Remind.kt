package com.goodybox.mobile.remind

import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import com.goodybox.mobile.Graph
import com.goodybox.mobile.MainActivity
import com.goodybox.mobile.R
import com.goodybox.mobile.data.db.TaskEntity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import java.time.Duration
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId

/**
 * 提醒主通道（PRD §7.3）：AlarmManager 精确闹钟 + 开机重排 + 按重要性配的通知渠道。
 * 提醒时点 = date+time − 提前量（remindMinutes=-1 用全局默认，0 不提醒）。
 * 错过口径对齐桌面 TodoScheduler：未来时点排闹钟；(now−12h, now] 内未提醒的
 * 条目在重算时立即补弹；宽限外的陈年过期静默跳过。完成/重复提醒由 notified/done 挡住。
 */
object ReminderScheduler {
    const val CHANNEL_ID = "reminders"
    const val EXTRA_UUID = "uuid"
    /** 错过补弹宽限：对齐桌面 TodoScheduler.h kOverdueGraceSec = 12 * 3600 秒。
     *  到期落在 [now−12h, now] 且 !done && !notified 的条目在 recomputeAll 里
     *  立即补发通知并落 notified；宽限外维持不补（正好 12h 仍在窗内：桌面
     *  dueTodos 是 at.secsTo(now) > grace 才跳过，左边界闭）。 */
    const val OVERDUE_GRACE_MS = 12 * 60 * 60 * 1000L
    private const val SP_NAME = "reminder_scheduled"
    private const val SP_KEY = "uuid_set"

    fun ensureChannel(context: Context) {
        val nm = context.getSystemService(NotificationManager::class.java) ?: return
        val channel = NotificationChannel(
            CHANNEL_ID,
            "待办到点提醒",
            NotificationManager.IMPORTANCE_HIGH,
        ).apply {
            description = "待办到达提醒时间时响铃并横幅展示"
            enableVibration(true)
        }
        nm.createNotificationChannel(channel)
    }

    fun canExact(context: Context): Boolean =
        if (Build.VERSION.SDK_INT >= 31) {
            val am = context.getSystemService(AlarmManager::class.java)
            am?.canScheduleExactAlarms() ?: true
        } else {
            true
        }

    fun exactAlarmSettingsIntent(context: Context): PendingIntent? {
        if (Build.VERSION.SDK_INT < 31) return null
        val am = context.getSystemService(AlarmManager::class.java) ?: return null
        if (am.canScheduleExactAlarms()) return null
        val intent = Intent(android.provider.Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM)
            .setData(android.net.Uri.fromParts("package", context.packageName, null))
        return PendingIntent.getActivity(
            context, 1001, intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    fun batteryWhitelistIntent(context: Context): Intent =
        Intent(android.provider.Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS)
            .setData(android.net.Uri.fromParts("package", context.packageName, null))

    /**
     * 全量重排 + 错过补扫：先撤销已登记的旧闹钟，排未来时点；错过未超 12h
     * 宽限且未提醒的条目立即补弹（见 OVERDUE_GRACE_MS）。
     * 触发点：本地增删改、同步落库、开机/时间变化、应用启动。
     */
    suspend fun recomputeAll(context: Context) {
        val sp = scheduledPrefs(context)
        val am = context.getSystemService(AlarmManager::class.java) ?: return
        val previous = sp.getStringSet(SP_KEY, emptySet()).orEmpty().toSet()
        for (uuid in previous) am.cancel(pendingIntent(context, uuid))

        val prefs = Graph.prefs
        val tasks = Graph.db.taskDao().all()
        val defaultRemind = prefs.defaultRemindMinutes()
        val now = LocalDateTime.now()
        val scheduled = mutableSetOf<String>()
        val missed = mutableListOf<TaskEntity>()
        for (t in tasks) {
            if (t.done) continue
            val trigger = triggerOf(t, defaultRemind) ?: continue
            if (!trigger.isAfter(now)) {
                // 错过补发（工单 M3 汇总形态 + 12h 宽限，对齐桌面 TodoScheduler）：
                // trigger 已过且未通知（多见于关机/进程被杀期间）收进汇总补发；
                // 宽限外（超过 OVERDUE_GRACE_MS）视为陈年过期，静默跳过不堆通知。
                // 已弹过的由 notified 挡住，不会重复补发。
                if (!t.notified && isWithinOverdueGrace(trigger, now)) missed.add(t)
                continue // 已错过的时点不补排
            }
            val at = trigger.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
            val pi = pendingIntent(context, t.uuid)
            if (canExact(context)) {
                am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi)
            } else {
                // 未授予精确闹钟：退化为窗口内非精确（误差几分钟级），设置页引导补授权
                am.setWindow(AlarmManager.RTC_WAKEUP, at, 5 * 60 * 1000L, pi)
            }
            scheduled.add(t.uuid)
        }
        sp.edit().putStringSet(SP_KEY, scheduled).apply()

        // 工单 M3：错过条目聚合补发一条汇总通知，发出成功才落 notified——
        // 发送失败（通知总开关关/异常）留待下次重算重试，防静默丢失
        if (missed.isNotEmpty() && ReminderNotifications.showMissedSummary(context, missed)) {
            for (t in missed) Graph.db.taskDao().markNotified(t.uuid)
        }
    }

    /** null = 该条目不应设提醒（全天/不提醒/时间非法）。internal 仅为单测可见（工单 M2），函数体零改动 */
    internal fun triggerOf(t: TaskEntity, defaultRemind: Int): LocalDateTime? {
        if (t.time.isBlank()) return null
        if (t.remindMinutes == 0) return null
        val lead = if (t.remindMinutes == -1) defaultRemind else t.remindMinutes
        if (lead <= 0) return null
        val date = runCatching { LocalDate.parse(t.date) }.getOrNull() ?: return null
        val time = runCatching { LocalTime.parse(t.time) }.getOrNull() ?: return null
        return LocalDateTime.of(date, time).minusMinutes(lead.toLong())
    }

    /** 错过补弹窗口判定（纯函数，表驱动单测见 RemindLogicTest）：对齐桌面
     *  TodoScheduler.cpp dueTodos —— now >= remindAt 且 now − remindAt <= 12h。
     *  左边界闭：正好 12h 仍在窗内（桌面 secsTo > kOverdueGraceSec 才跳过）。 */
    fun isWithinOverdueGrace(trigger: LocalDateTime, now: LocalDateTime): Boolean {
        val behindMs = Duration.between(trigger, now).toMillis()
        return behindMs in 0L..OVERDUE_GRACE_MS
    }

    private fun scheduledPrefs(context: Context): SharedPreferences =
        context.getSharedPreferences(SP_NAME, Context.MODE_PRIVATE)

    private fun pendingIntent(context: Context, uuid: String): PendingIntent =
        PendingIntent.getBroadcast(
            context,
            uuid.hashCode(),
            Intent(context, AlarmReceiver::class.java)
                .putExtra(EXTRA_UUID, uuid)
                .setFlags(Intent.FLAG_INCLUDE_STOPPED_PACKAGES),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
}

/** 到点广播：存在、未完成、未弹过才弹；弹后立即落 notified 本地标记 */
class AlarmReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val uuid = intent.getStringExtra(ReminderScheduler.EXTRA_UUID) ?: return
        val pending = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                val task = Graph.db.taskDao().byUuid(uuid) ?: return@launch
                if (task.done || task.notified) return@launch
                ReminderNotifications.showReminder(context, task)
                Graph.db.taskDao().markNotified(uuid)
            } finally {
                pending.finish()
            }
        }
    }
}

/** 开机 / 时间或时区变化：重排全部未来提醒（PRD §7.3 杀后台、重启后仍能弹的底座） */
class BootReceiver : BroadcastReceiver() {
    companion object {
        /** 受理动作白名单（须与 AndroidManifest intent-filter 保持一致；
         *  表驱动单测见 RemindLogicTest）。改时间挂两个字符串：
         *  - "android.intent.action.TIME_SET"：API 21+ 系统改时间的受保护广播，
         *    minSdk 26 的实际主路径。注意 Intent.ACTION_TIME_CHANGED 常量的真实值
         *    就是它（AOSP 定义 ACTION_TIME_CHANGED = "android.intent.action.TIME_SET"），
         *    与下面 TIME_CHANGED 字面量并非同一动作；
         *  - "android.intent.action.TIME_CHANGED"：老字符串，SDK 无常量只能字面量，
         *    部分老版本/ROM 在网络校时等场景仍按它广播。
         *  两个都挂（清单同样都注册，收不到不碍事）才覆盖不同 Android 版本/ROM
         *  的广播行为；TIMEZONE_CHANGED 换算触发时刻、BOOT_COMPLETED 开机重排。 */
        val RELEVANT_ACTIONS: Set<String> = setOf(
            Intent.ACTION_BOOT_COMPLETED,
            "android.intent.action.TIME_SET",
            "android.intent.action.TIME_CHANGED",
            Intent.ACTION_TIMEZONE_CHANGED,
        )

        /** 白名单判定（纯函数，可 JVM 单测）。 */
        fun isRelevantAction(action: String?): Boolean =
            action != null && action in RELEVANT_ACTIONS
    }

    override fun onReceive(context: Context, intent: Intent) {
        if (!isRelevantAction(intent.action)) return
        val pending = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                ReminderScheduler.recomputeAll(context)
                com.goodybox.mobile.widget.WidgetsUpdater.refreshAll(context)
            } finally {
                pending.finish()
            }
        }
    }
}

object ReminderNotifications {
    /** 错过汇总通知的固定 notify id（错开 uuid.hashCode() 的随机域，防与单条提醒互撞） */
    private const val MISSED_NOTIFY_ID = 730_000

    /** 汇总正文最多列出的条数，超出以计数收尾，避免长列表撑爆下拉栏 */
    private const val MISSED_BODY_MAX = 10

    fun showReminder(context: Context, task: TaskEntity) {
        val nm = NotificationManagerCompat.from(context)
        if (!nm.areNotificationsEnabled()) return
        val title = task.title.ifBlank { task.text.ifBlank { "待办提醒" } }
        val body = buildString {
            append(task.date)
            if (task.time.isNotBlank()) append(" ").append(task.time)
            if (task.desc.isNotBlank()) append("\n").append(task.desc)
        }
        val open = Intent(context, MainActivity::class.java)
            .putExtra(MainActivity.EXTRA_OPEN_DATE, task.date)
            .setFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        val contentPi = PendingIntent.getActivity(
            context, task.uuid.hashCode(), open,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val notification = NotificationCompat.Builder(context, ReminderScheduler.CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(title)
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
            .setAutoCancel(true)
            .setContentIntent(contentPi)
            .build()
        runCatching { nm.notify(task.uuid.hashCode(), notification) }
    }

    /**
     * 错过提醒汇总（工单 M3）：重算时发现「trigger 已过＋未通知＋未完成」的条目，
     * 聚合成一条通知（计数标题＋逐条标题/日期），复用现有提醒渠道，不逐条轰炸。
     * 返回是否成功发出——总开关关闭或发送抛错时为 false，调用方据此不落 notified，
     * 留待下次重算重试；并发重算撞车时同 id 通知互相覆盖，天然只留一条。
     */
    fun showMissedSummary(context: Context, tasks: List<TaskEntity>): Boolean {
        if (tasks.isEmpty()) return false
        val nm = NotificationManagerCompat.from(context)
        if (!nm.areNotificationsEnabled()) return false
        val title = "有 ${tasks.size} 条错过的提醒"
        val body = buildString {
            tasks.take(MISSED_BODY_MAX).forEach { t ->
                append("· ").append(t.title.ifBlank { t.text })
                append("（").append(t.date)
                if (t.time.isNotBlank()) append(" ").append(t.time)
                append("）\n")
            }
            if (tasks.size > MISSED_BODY_MAX) append("…共 ${tasks.size} 条")
        }.trim()
        val open = Intent(context, MainActivity::class.java)
            .setFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        val contentPi = PendingIntent.getActivity(
            context, MISSED_NOTIFY_ID, open,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val notification = NotificationCompat.Builder(context, ReminderScheduler.CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(title)
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
            .setAutoCancel(true)
            .setContentIntent(contentPi)
            .build()
        return runCatching { nm.notify(MISSED_NOTIFY_ID, notification) }.isSuccess
    }
}
