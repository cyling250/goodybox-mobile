package com.goodybox.mobile.ui

import android.os.Handler
import android.os.Looper
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import java.time.LocalDateTime

/**
 * 每分钟一跳的「现在」（工单 M3 跨午夜自愈）：Compose 里裸取 LocalDateTime.now() 不响应，
 * 跨午夜/整点后「今日」高亮与超时红不会自己翻面；此 state 每分钟对齐分钟边界刷新一次。
 * tick 挂在主线程 Handler 上，DisposableEffect 离开组合即摘除回调，不留泄漏；
 * 重复 set 同一分钟值时 equals 判等不触发多余重组。
 */
@Composable
fun rememberNow(): LocalDateTime {
    var now by remember { mutableStateOf(LocalDateTime.now()) }
    DisposableEffect(Unit) {
        val handler = Handler(Looper.getMainLooper())
        val tick = object : Runnable {
            override fun run() {
                now = LocalDateTime.now()
                // 对齐下一个分钟边界（墙钟毫秒），跨日翻面不漂移；休眠空档由下次回调自然追平
                handler.postDelayed(this, MINUTE_MS - System.currentTimeMillis() % MINUTE_MS)
            }
        }
        handler.postDelayed(tick, MINUTE_MS - System.currentTimeMillis() % MINUTE_MS)
        onDispose { handler.removeCallbacks(tick) }
    }
    return now
}

private const val MINUTE_MS = 60_000L
