package com.tailcat.vpn.service

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class SplitTunnelAllowlistTest {

    private val installed = setOf("com.alpha", "com.beta", "com.gamma")
    private val ownPackage = "com.tailcat.vpn"

    private fun isInstalled(pkg: String) = pkg in installed

    @Test
    fun includesOnlySelectedInstalledAppsAndOpenTailcat() {
        assertEquals(
            listOf("com.alpha", "com.beta", "com.tailcat.vpn"),
            SplitTunnelAllowlist.allowedPackages(
                included = setOf("com.beta", "", "  ", "com.alpha", "com.uninstalled"),
                ownPackage = ownPackage,
                isInstalled = ::isInstalled
            )
        )
    }

    @Test
    fun returnsInstalledEntriesInDeterministicOrder() {
        assertEquals(
            listOf("com.alpha", "com.beta", "com.gamma", "com.tailcat.vpn"),
            SplitTunnelAllowlist.allowedPackages(
                included = setOf("com.gamma", "com.alpha", "com.beta"),
                ownPackage = ownPackage,
                isInstalled = ::isInstalled
            )
        )
    }

    @Test
    fun emptySelectionRequiresAnApp() {
        val failure = assertThrows(PermanentStartFailure::class.java) {
            SplitTunnelAllowlist.allowedPackages(
                included = emptySet(),
                ownPackage = ownPackage,
                isInstalled = ::isInstalled
            )
        }
        assertEquals(
            "请先在“设置 > 应用”中选择至少一个已安装的应用，再连接 VPN。",
            failure.message
        )
    }

    @Test
    fun uninstalledAndBlankEntriesDoNotCountAsSelection() {
        assertThrows(PermanentStartFailure::class.java) {
            SplitTunnelAllowlist.allowedPackages(
                included = setOf("com.gone.one", "com.gone.two", "", "  "),
                ownPackage = ownPackage,
                isInstalled = ::isInstalled
            )
        }
    }

    @Test
    fun ownPackageDoesNotCountAsSelection() {
        assertThrows(PermanentStartFailure::class.java) {
            SplitTunnelAllowlist.allowedPackages(
                included = setOf(ownPackage),
                ownPackage = ownPackage,
                isInstalled = { true }
            )
        }
    }

    @Test
    fun ownPackageIsIncludedOnceWithoutAnInstallationMatch() {
        assertEquals(
            listOf("com.alpha", "com.tailcat.vpn"),
            SplitTunnelAllowlist.allowedPackages(
                included = setOf("com.alpha", ownPackage),
                ownPackage = ownPackage,
                isInstalled = ::isInstalled
            )
        )
    }
}
