package com.tailcat.vpn.service

/**
 * Always-on VPN and "Block connections without VPN" state, as reported by
 * the running [android.net.VpnService] (`isAlwaysOn()` / `isLockdownEnabled()`,
 * API 29+). Apps cannot read it otherwise: the `always_on_vpn_*` secure
 * settings are hidden and unreadable for apps targeting Android 12+, and
 * `isLockdownEnabled()` needs a live VPN network.
 */
data class AlwaysOnStatus(val alwaysOn: Boolean, val lockdown: Boolean)

object LockdownProbe {
    /** API level where VpnService reports Always-on and lockdown. */
    const val STATUS_API = 29

    /** Settings text for [status], which is null unless the VPN service is running. */
    fun statusText(sdkInt: Int, status: AlwaysOnStatus?): String = when {
        sdkInt < STATUS_API ->
            "状态：Android 8–9 无法向应用提供始终开启 VPN 的状态，请到系统 VPN 设置中查看。"
        status == null ->
            "状态：仅在 VPN 连接期间可读取。"
        status.alwaysOn && status.lockdown ->
            "状态：已为本应用开启“始终开启 VPN”和“阻止未使用 VPN 的连接”。"
        status.alwaysOn ->
            "状态：已开启“始终开启 VPN”，未开启“阻止未使用 VPN 的连接”。VPN 重连时，应用会使用本机网络。"
        else ->
            "状态：未为本应用开启“始终开启 VPN”。"
    }

    fun isProtected(status: AlwaysOnStatus?): Boolean = status?.alwaysOn == true && status.lockdown
}
