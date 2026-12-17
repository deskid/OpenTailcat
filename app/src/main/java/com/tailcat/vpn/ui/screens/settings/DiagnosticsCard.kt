package com.tailcat.vpn.ui.screens.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.BugReport
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.tailcat.vpn.ui.theme.BorderSubtle
import com.tailcat.vpn.ui.theme.TailcatButtons
import com.tailcat.vpn.ui.theme.TextPrimary
import com.tailcat.vpn.ui.theme.TextSecondary

@Composable
internal fun DiagnosticsCard(debugMode: Boolean, onDebugModeChange: (Boolean) -> Unit) {
    SettingsCard(icon = Icons.Default.BugReport, title = "诊断") {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
            modifier = Modifier
                .fillMaxWidth()
                .toggleable(
                    value = debugMode,
                    role = Role.Checkbox,
                    onValueChange = onDebugModeChange
                )
        ) {
            Text(
                "详细故障报告",
                style = MaterialTheme.typography.bodyMedium.copy(color = TextPrimary),
                modifier = Modifier.weight(1f)
            )
            Checkbox(
                checked = debugMode,
                onCheckedChange = null,
                colors = TailcatButtons.checkbox(uncheckedColor = BorderSubtle)
            )
        }
        Spacer(Modifier.height(4.dp))
        Text(
            "开启后，故障提示会显示原因和运行数据，包括状态、传输方式、健康检查时间和流量计数。" +
                "下次连接起，引擎还会向系统日志写入完整日志，其中包含公网和本地 IP 地址。" +
                "默认关闭，不影响路由和断网保护。",
            style = MaterialTheme.typography.bodySmall.copy(color = TextSecondary)
        )
    }
}
