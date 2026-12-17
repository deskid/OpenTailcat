package com.tailcat.vpn.service

object SplitTunnelAllowlist {
    const val SELECTION_REQUIRED = "请先在“设置 > 应用”中选择至少一个已安装的应用，再连接 VPN。"
    const val FIRST_APPLICATION_UID = 10_000

    fun allowedPackages(
        included: Set<String>,
        ownPackage: String,
        isInstalled: (String) -> Boolean
    ): List<String> {
        val selected = included.filter { it.isNotBlank() && it != ownPackage && isInstalled(it) }
        if (selected.isEmpty()) throw PermanentStartFailure(SELECTION_REQUIRED)
        return (selected + ownPackage).sorted()
    }

    fun sharedUidPeers(apps: List<Triple<String, String, Int>>): Map<String, List<String>> {
        val byUid = apps.groupBy { it.third }
        return apps.associate { (pkg, _, uid) ->
            pkg to byUid.getValue(uid).filter { it.first != pkg }.map { it.second }.sorted()
        }
    }

    fun isSystemUid(uid: Int): Boolean = uid < FIRST_APPLICATION_UID
}
