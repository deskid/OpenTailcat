package com.tailcat.vpn.ui.screens.speedtest

import com.tailcat.vpn.core.model.TunnelState
import com.tailcat.vpn.core.speedtest.SpeedTestStage

/** Which path the speed test measures, stated before and after a run. */
object SpeedTestBanner {
    const val GATEWAY =
        "网关测速：测量通过当前网关的网络速度。"
    const val DEVICE =
        "本机测速：VPN 已断开，测量本机网络速度。"
    const val HALF_UP =
        "隧道尚未连接。本次测速使用本机路由，若 VPN 接口仍存在，流量会进入该接口；结果不代表网关速度。"

    fun text(stage: SpeedTestStage, viaGateway: Boolean, tunnelState: TunnelState): String = when {
        // A started or finished run reports the path it actually used.
        stage != SpeedTestStage.IDLE && viaGateway -> GATEWAY
        stage == SpeedTestStage.IDLE && tunnelState == TunnelState.CONNECTED -> GATEWAY
        tunnelState == TunnelState.DISCONNECTED -> DEVICE
        else -> HALF_UP
    }
}
