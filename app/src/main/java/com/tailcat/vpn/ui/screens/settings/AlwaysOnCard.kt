package com.tailcat.vpn.ui.screens.settings

import android.content.Intent
import android.os.Build
import android.provider.Settings
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Security
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.tailcat.vpn.TailcatApplication
import com.tailcat.vpn.service.LockdownProbe
import com.tailcat.vpn.ui.theme.EmeraldConnected
import com.tailcat.vpn.ui.theme.TextSecondary

@Composable
internal fun AlwaysOnCard() {
    val context = LocalContext.current
    SettingsCard(icon = Icons.Default.Security, title = "始终开启与断网保护") {
        val alwaysOn by TailcatApplication.instance.tunnelController
            .alwaysOnStatus.collectAsStateWithLifecycle()
        Text(
            LockdownProbe.statusText(Build.VERSION.SDK_INT, alwaysOn),
            style = MaterialTheme.typography.bodySmall.copy(
                color = if (LockdownProbe.isProtected(alwaysOn)) {
                    EmeraldConnected
                } else {
                    TextSecondary
                }
            )
        )
        Spacer(Modifier.height(8.dp))
        Text(
            "建议开启“始终开启 VPN”和“阻止未使用 VPN 的连接”（Android 8 及以上）。" +
                "未开启时，VPN 断开或重连期间，应用会直接使用本机网络；这不影响手动连接。" +
                "开启断网保护后，Android 会阻止未加入应用白名单的应用联网。",
            style = MaterialTheme.typography.bodyMedium.copy(color = TextSecondary)
        )
        Spacer(Modifier.height(10.dp))
        OutlinedButton(
            onClick = {
                runCatching { context.startActivity(Intent(Settings.ACTION_VPN_SETTINGS)) }
            },
            modifier = Modifier.fillMaxWidth().height(40.dp)
        ) {
            Text(
                "打开 Android VPN 设置",
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                softWrap = false
            )
        }
    }
}
