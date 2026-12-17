package com.tailcat.vpn.ui.screens.settings

import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.SettingsEthernet
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.tailcat.vpn.service.EngineAvailability
import com.tailcat.vpn.ui.theme.EmeraldConnected
import com.tailcat.vpn.ui.theme.RedDegraded
import com.tailcat.vpn.ui.theme.TextSecondary
import com.tailcat.vpn.ui.theme.YellowWarning

@Composable
internal fun EngineStatusCard(engineAvailability: EngineAvailability) {
    SettingsCard(
        icon = Icons.Default.SettingsEthernet,
        title = "原生隧道引擎"
    ) {
        val color = if (engineAvailability.isAvailable) EmeraldConnected else RedDegraded
        Text(
            text = engineAvailability.message,
            style = MaterialTheme.typography.bodyMedium.copy(
                color = color,
                fontWeight = FontWeight.SemiBold
            )
        )
        if (engineAvailability.testRouting) {
            Spacer(Modifier.height(6.dp))
            Text(
                "测试路由版本：已启用数据转发，实机流量泄漏验收尚未完成。" +
                    "此版本尚未达到正式使用标准，也不保证无流量泄漏。",
                style = MaterialTheme.typography.bodySmall.copy(color = YellowWarning)
            )
        }
        if (!engineAvailability.isAvailable) {
            Spacer(Modifier.height(6.dp))
            Text(
                "兼容的引擎确认 WireGuard 和 Magicsock 数据转发可用后，才能连接。",
                style = MaterialTheme.typography.bodySmall.copy(color = TextSecondary)
            )
        }
    }
}
