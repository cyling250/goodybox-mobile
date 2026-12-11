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
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId

/**
 * 提醒主通道（PRD §7.3）：AlarmManager 精确闹钟 + 开机重排 + 按重要性配的通知渠道。
 * 提醒时点 = date+time − 提前量（remindMinutes=-1 用全局默认，0 不提醒）。
 * 已错过的时点不补排；完成/重复提醒由 notified/done 挡住。
 */
object ReminderScheduler {
    const val CHANNEL_ID = "reminders"
    const val EXTRA_UUID = "uuid"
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
     * 全量重排：先撤销已登记的旧闹钟再按当前任务表排未来的。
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
        for (t in tasks) {
            if (t.done) continue
            val trigger = triggerOf(t, defaultRemind) ?: continue
            if (!trigger.isAfter(now)) continue // 已错过的时点不补排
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
    }

    /** null = 该条目不应设提醒（全天/不提醒/时间非法） */
    private fun triggerOf(t: TaskEntity, defaultRemind: Int): LocalDateTime? {
        if (t.time.isBlank()) return null
        if (t.remindMinutes == 0) return null
        val lead = if (t.remindMinutes == -1) defaultRemind else t.remindMinutes
        if (lead <= 0) return null
        val date = runCatching { LocalDate.parse(t.date) }.getOrNull() ?: return null
        val time = runCatching { LocalTime.parse(t.time) }.getOrNull() ?: return null
        return LocalDateTime.of(date, time).minusMinutes(lead.toLong())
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
    override fun onReceive(context: Context, intent: Intent) {
        val action = intent.action ?: return
        val relevant = action == Intent.ACTION_BOOT_COMPLETED ||
            action == Intent.ACTION_TIME_CHANGED ||
            action == Intent.ACTION_TIMEZONE_CHANGED
        if (!relevant) return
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
}
