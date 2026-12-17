package com.tailcat.vpn.ui.screens.home.components

import com.tailcat.vpn.core.model.NetworkMetrics
import com.tailcat.vpn.core.model.TransportType
import com.tailcat.vpn.core.model.TunnelState

/**
 * Text the Home screen shows for the tunnel, kept free of Compose so it can
 * be unit tested. Nothing here may present a stale or missing measurement
 * as live (invariant 4).
 */
object TelemetryDisplay {

    fun statusLabel(state: TunnelState, deviceOffline: Boolean, engineAvailable: Boolean): String = when {
        deviceOffline && state == TunnelState.DISCONNECTED -> "离线，网络不可用"
        !engineAvailable && state == TunnelState.DISCONNECTED -> "引擎不可用，VPN 已停用"
        state == TunnelState.CONNECTED -> "已连接"
        state == TunnelState.CONNECTING -> "正在建立连接…"
        state == TunnelState.RECONNECTING -> "正在重新连接…"
        // discoStale means the gateway stopped answering, not that traffic is relayed.
        state == TunnelState.DEGRADED -> "连接异常，网关无响应"
        else -> "准备连接"
    }

    data class Egress(val label: String, val value: String)

    /**
     * While the tunnel is live the exit address comes only from the engine's
     * audit through the tunnel; otherwise the device's own address is shown.
     */
    fun egress(metrics: NetworkMetrics, deviceIp: String, nowSec: Long): Egress {
        if (!metrics.isLiveRunning(nowSec)) return Egress("本机 IP", deviceIp)
        val exit = metrics.tunnelEgressIp
        val error = metrics.egressAuditError
        val value = when {
            exit != null -> exit
            !error.isNullOrBlank() -> "无法获取（${shorten(error)}）"
            else -> "正在查询…"
        }
        return Egress("出口 IP", value)
    }

    enum class Path { DIRECT, RELAY, NOT_RESPONDING, NONE }

    data class Transport(val path: Path, val text: String)

    fun transport(metrics: NetworkMetrics): Transport = when {
        metrics.transportType == TransportType.UNKNOWN -> Transport(Path.NONE, "未连接")
        // The engine keeps the last transport after DiscoPing fails; do not show it as current.
        metrics.discoStale -> Transport(Path.NOT_RESPONDING, "网关无响应")
        metrics.transportType == TransportType.DIRECT_P2P -> Transport(Path.DIRECT, "P2P 直连")
        else -> {
            val name = metrics.derpRegionName
                ?: metrics.derpRegionCode
                ?: metrics.derpRegionId?.let { "区域 $it" }
            Transport(Path.RELAY, if (name != null) "DERP 中继（$name）" else "DERP 中继")
        }
    }

    /** RTT text; a stale sample is replaced by how long the gateway has been silent. */
    fun rtt(metrics: NetworkMetrics, nowSec: Long): String = when {
        metrics.transportType == TransportType.UNKNOWN -> "—"
        metrics.discoStale -> {
            val silent = nowSec - metrics.lastDiscoOkUnixSec
            if (metrics.lastDiscoOkUnixSec > 0 && silent > 0) "$silent 秒无响应" else "无响应"
        }
        metrics.rttLatencyMs <= 0 && metrics.jitterMs == null -> "—"
        metrics.jitterMs != null -> "${metrics.rttLatencyMs} ms (±${metrics.jitterMs})"
        else -> "${metrics.rttLatencyMs} ms"
    }

    private fun shorten(message: String): String {
        val oneLine = message.lineSequence().first().trim()
        return if (oneLine.length <= MAX_CAUSE) oneLine else oneLine.take(MAX_CAUSE - 1) + "…"
    }

    private const val MAX_CAUSE = 60
}
