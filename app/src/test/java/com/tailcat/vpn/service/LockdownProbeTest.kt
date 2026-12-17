package com.tailcat.vpn.service

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LockdownProbeTest {

    @Test
    fun unknownUnlessTheServiceReportedIt() {
        assertTrue(LockdownProbe.statusText(35, null).contains("仅在 VPN 连接期间"))
        assertTrue(LockdownProbe.statusText(28, AlwaysOnStatus(true, true)).contains("Android 8–9"))
        assertFalse(LockdownProbe.isProtected(null))
    }

    @Test
    fun reportsEachCombination() {
        assertTrue(LockdownProbe.statusText(35, AlwaysOnStatus(alwaysOn = true, lockdown = true)).contains("已为本应用开启"))
        assertTrue(LockdownProbe.statusText(35, AlwaysOnStatus(alwaysOn = true, lockdown = false)).contains("未开启“阻止未使用 VPN 的连接”"))
        assertTrue(LockdownProbe.statusText(35, AlwaysOnStatus(alwaysOn = false, lockdown = false)).contains("未为本应用开启“始终开启 VPN”"))
        assertTrue(LockdownProbe.isProtected(AlwaysOnStatus(alwaysOn = true, lockdown = true)))
        assertFalse(LockdownProbe.isProtected(AlwaysOnStatus(alwaysOn = true, lockdown = false)))
    }
}
