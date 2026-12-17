package com.tailcat.vpn.ui.screens.settings

import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Apps
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.tailcat.vpn.TailcatApplication
import com.tailcat.vpn.core.model.TunnelState
import com.tailcat.vpn.service.SplitTunnelAllowlist
import com.tailcat.vpn.ui.theme.AccentCyan
import com.tailcat.vpn.ui.theme.TailcatButtons
import com.tailcat.vpn.ui.theme.TailcatShapes
import com.tailcat.vpn.ui.theme.panel
import com.tailcat.vpn.ui.theme.TextMuted
import com.tailcat.vpn.ui.theme.TextSecondary
import com.tailcat.vpn.ui.theme.YellowWarning

data class AppInfoItem(
    val packageName: String,
    val appName: String,
    val uid: Int = -1,
    val sharedWith: List<String> = emptyList()
)

internal fun loadInstalledApps(context: Context): List<AppInfoItem> {
    val pm = context.packageManager
    val apps = if (Build.VERSION.SDK_INT >= 33) {
        pm.getInstalledApplications(
            PackageManager.ApplicationInfoFlags.of(PackageManager.GET_META_DATA.toLong())
        )
    } else {
        @Suppress("DEPRECATION")
        pm.getInstalledApplications(PackageManager.GET_META_DATA)
    }
    val labelled = apps
        .filterNot { it.packageName == context.packageName }
        .map { info ->
            Triple(
                info.packageName,
                runCatching { info.loadLabel(pm).toString() }.getOrDefault(info.packageName),
                info.uid
            )
        }
        .filter { it.second.isNotBlank() }
        .distinctBy { it.first }
    val peers = SplitTunnelAllowlist.sharedUidPeers(labelled)
    return labelled
        .map { (pkg, name, uid) -> AppInfoItem(pkg, name, uid, peers[pkg].orEmpty()) }
        .sortedBy { it.appName.lowercase() }
}

@Composable
internal fun AppAllowlistTab(
    app: TailcatApplication,
    installedApps: List<AppInfoItem>?,
    appQuery: String,
    onAppQueryChange: (String) -> Unit,
    includedApps: Set<String>,
    onIncludedAppsChange: (Set<String>) -> Unit
) {
    val query = appQuery.trim()
    val visibleApps = remember(installedApps, includedApps, query) {
        val installed = installedApps.orEmpty()
        val installedPackages = installed.mapTo(HashSet(installed.size)) { it.packageName }
        val uninstalledIncluded = (includedApps - installedPackages)
            .sorted()
            .map { pkg -> AppInfoItem(packageName = pkg, appName = "$pkg（未安装）") }
        (uninstalledIncluded + installed).filter { item ->
            query.isEmpty() ||
                item.appName.contains(query, ignoreCase = true) ||
                item.packageName.contains(query, ignoreCase = true)
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .imePadding()
    ) {
        OutlinedTextField(
            value = appQuery,
            onValueChange = onAppQueryChange,
            singleLine = true,
            placeholder = { Text("搜索应用名或包名", color = TextMuted) },
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 10.dp)
        )
        LazyColumn(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
                .padding(horizontal = 16.dp, vertical = 0.dp)
        ) {
            item {
                val appliedIncludedApps by app.tunnelController.appliedIncludedApps.collectAsStateWithLifecycle()
                if (query.isEmpty()) {
                    Text(
                        "只有选中的应用使用 VPN，OpenTailcat 自身始终包含在内。其他应用直接使用本机网络；" +
                            "开启 Android 的“阻止未使用 VPN 的连接”后，未选中的应用将无法联网。",
                        style = MaterialTheme.typography.bodyMedium.copy(color = TextSecondary),
                        modifier = Modifier.padding(bottom = 12.dp, top = 6.dp)
                    )
                }
                val tunnelState by app.tunnelController.tunnelState.collectAsStateWithLifecycle()
                if (tunnelState != TunnelState.DISCONNECTED &&
                    appliedIncludedApps != null && includedApps != appliedIncludedApps
                ) {
                    Text(
                        "应用白名单已更改，请断开并重新连接后生效。",
                        style = MaterialTheme.typography.bodySmall.copy(color = YellowWarning),
                        modifier = Modifier.padding(bottom = 12.dp)
                    )
                } else if (query.isEmpty()) {
                    Text(
                        "更改将在下次连接时生效。",
                        style = MaterialTheme.typography.bodySmall.copy(color = TextMuted),
                        modifier = Modifier.padding(bottom = 12.dp)
                    )
                }
                if (query.isEmpty() && installedApps != null && installedApps.none { it.packageName in includedApps }) {
                    Text(
                        SplitTunnelAllowlist.SELECTION_REQUIRED,
                        style = MaterialTheme.typography.bodySmall.copy(color = YellowWarning),
                        modifier = Modifier.padding(bottom = 12.dp)
                    )
                }
                if (installedApps == null) {
                    Text(
                        "正在加载已安装应用…",
                        style = MaterialTheme.typography.bodySmall.copy(color = TextMuted),
                        modifier = Modifier.padding(bottom = 12.dp)
                    )
                } else if (query.isNotEmpty() && visibleApps.isEmpty()) {
                    Text(
                        "未找到匹配的应用",
                        style = MaterialTheme.typography.bodyMedium.copy(color = TextMuted),
                        modifier = Modifier.padding(vertical = 12.dp)
                    )
                }
            }

            items(visibleApps, key = { it.packageName }) { item ->
                val isIncluded = item.packageName in includedApps
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 6.dp)
                        .panel(TailcatShapes.Tile)
                        .clip(TailcatShapes.Tile)
                        .toggleable(
                            value = isIncluded,
                            role = Role.Checkbox,
                            onValueChange = { checked ->
                                onIncludedAppsChange(
                                    if (checked) {
                                        includedApps + item.packageName
                                    } else {
                                        includedApps - item.packageName
                                    }
                                )
                            }
                        )
                        .padding(horizontal = 14.dp, vertical = 12.dp)
                ) {
                    Icon(Icons.Default.Apps, null, tint = AccentCyan, modifier = Modifier.size(22.dp))
                    Spacer(Modifier.width(12.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(item.appName, style = MaterialTheme.typography.bodyLarge)
                        Text(
                            item.packageName,
                            style = MaterialTheme.typography.labelMedium.copy(color = TextMuted)
                        )
                        if (item.sharedWith.isNotEmpty()) {
                            Text(
                                "与 ${item.sharedWith.take(3).joinToString("、")}" +
                                    (if (item.sharedWith.size > 3) " 等 ${item.sharedWith.size} 个应用" else "") +
                                    "共享 UID，选中其中一个，这些应用都会使用 VPN。",
                                style = MaterialTheme.typography.labelMedium.copy(color = YellowWarning)
                            )
                        }
                        if (item.uid >= 0 && SplitTunnelAllowlist.isSystemUid(item.uid)) {
                            Text(
                                "系统组件（UID ${item.uid}）。",
                                style = MaterialTheme.typography.labelMedium.copy(color = YellowWarning)
                            )
                        }
                    }
                    Checkbox(
                        checked = isIncluded,
                        onCheckedChange = null,
                        colors = TailcatButtons.checkbox(uncheckedColor = TextMuted)
                    )
                }
            }
        }
    }
}
