package com.tailcat.vpn.service

import com.tailcat.vpn.core.exitnode.ExitNodeStats
import com.tailcat.vpn.core.metrics.TrafficFormat

/**
 * The words in the sharing notifications, kept pure so they can be tested.
 * Nothing here may include a code, a device key, or a destination: a
 * notification is visible to anyone who can see the lock screen.
 */
object ExitNodeNotificationText {
    const val TITLE = "正在共享本机网络"
    const val STARTING = "正在启动…"
    const val PENDING_TITLE = "设备连接请求"
    const val PENDING_TEXT = "打开 OpenTailcat 审核连接请求。"
    const val NO_LIMIT = "不限时"

    /** Body of the ongoing notification while a session is live. */
    fun sharingText(stats: ExitNodeStats, nowSec: Long): String {
        val expires = stats.expiresUnixSec
        val left = if (expires == null) NO_LIMIT else "剩余 " + formatLeft(expires - nowSec)
        val devices = stats.guests.count { it.activeFlows > 0 }
        val who = when {
            stats.pending.isNotEmpty() -> "${stats.pending.size} 台设备待批准"
            devices == 1 -> "1 台设备"
            devices > 1 -> "$devices 台设备"
            else -> "暂无设备"
        }
        return "$who，${TrafficFormat.formatBytes(stats.totalBytes)}，$left"
    }

    /** Body of the notification left behind when a session ends. */
    fun endedTitle(reason: ExitNodeEnd): String = when (reason) {
        ExitNodeEnd.EXPIRED -> "共享已到期"
        ExitNodeEnd.STOPPED -> "共享已停止"
        ExitNodeEnd.FAILED -> "共享无法继续"
    }

    fun formatLeft(seconds: Long): String {
        val s = seconds.coerceAtLeast(0)
        return when {
            s >= 3600 -> "${s / 3600} 小时 ${(s % 3600) / 60} 分钟"
            s >= 60 -> "${s / 60} 分钟"
            else -> "$s 秒"
        }
    }
}
