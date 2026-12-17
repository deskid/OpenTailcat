package com.tailcat.vpn.ui.screens.settings

import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Dns
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.RadioButtonDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.tailcat.vpn.TailcatApplication
import com.tailcat.vpn.core.dns.DnsValidationResult
import com.tailcat.vpn.core.dns.DnsValidator
import com.tailcat.vpn.core.model.DnsPolicy
import com.tailcat.vpn.core.model.TunnelState
import com.tailcat.vpn.ui.theme.AccentCyan
import com.tailcat.vpn.ui.theme.BorderSubtle
import com.tailcat.vpn.ui.theme.RedDegraded
import com.tailcat.vpn.ui.theme.TextMuted
import com.tailcat.vpn.ui.theme.TextSecondary

/** Resolver and DNS policy of the active profile. */
@Composable
internal fun ActiveProfileDnsCard(app: TailcatApplication) {
    val store = app.preferencesStore
    SettingsCard(icon = Icons.Default.Dns, title = "当前网关 DNS") {
        val activeProfile by app.profileRepository.activeProfile.collectAsStateWithLifecycle()
        var activeDnsText by remember(activeProfile?.id) {
            mutableStateOf(activeProfile?.customDns ?: store.defaultDns)
        }
        var activePolicy by remember(activeProfile?.id) {
            mutableStateOf(
                activeProfile?.dnsPolicy
                    ?: DnsPolicy.PROFILE_RESOLVER
            )
        }
        var activeDnsMessage by remember { mutableStateOf<String?>(null) }
        var activeDnsIsError by remember { mutableStateOf(false) }

        if (activeProfile == null) {
            Text(
                "请先添加网关。",
                style = MaterialTheme.typography.bodySmall.copy(color = TextSecondary)
            )
        } else {
            Text(
                activeProfile!!.name,
                style = MaterialTheme.typography.bodySmall.copy(color = TextMuted)
            )
            Spacer(Modifier.height(8.dp))
            val activeDnsValidation = remember(activeDnsText) {
                DnsValidator.validate(activeDnsText)
            }
            OutlinedTextField(
                value = activeDnsText,
                onValueChange = { activeDnsText = it; activeDnsMessage = null; activeDnsIsError = false },
                label = { Text("DNS 服务器 IP") },
                supportingText = {
                    if (activeDnsValidation is DnsValidationResult.Invalid) {
                        Text(activeDnsValidation.reason, color = RedDegraded, fontSize = 11.sp)
                    }
                },
                isError = activeDnsValidation is DnsValidationResult.Invalid,
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
            Spacer(Modifier.height(8.dp))
            listOf(
                DnsPolicy.PROFILE_RESOLVER to "使用配置的 DNS",
                DnsPolicy.FORCED_RESOLVER to "强制指定 DNS"
            ).forEach { (policy, label) ->
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .fillMaxWidth()
                        .selectable(
                            selected = activePolicy == policy,
                            role = Role.RadioButton,
                            onClick = {
                                activePolicy = policy
                                activeDnsMessage = null
                                activeDnsIsError = false
                            }
                        )
                ) {
                    RadioButton(
                        selected = activePolicy == policy,
                        onClick = null,
                        colors = RadioButtonDefaults.colors(
                            selectedColor = AccentCyan,
                            unselectedColor = BorderSubtle
                        )
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(label, style = MaterialTheme.typography.bodySmall, color = TextSecondary)
                }
            }
            Spacer(Modifier.height(8.dp))
            OutlinedButton(
                enabled = activeDnsValidation is DnsValidationResult.Valid,
                modifier = Modifier.fillMaxWidth().height(40.dp),
                onClick = {
                    val result = app.profileRepository.updateProfileDns(
                        profileId = activeProfile!!.id,
                        customDns = activeDnsText,
                        dnsPolicy = activePolicy
                    )
                    activeDnsIsError = result.isFailure
                    activeDnsMessage = result.fold(
                        onSuccess = {
                            val reconnect = app.tunnelController.tunnelState.value !=
                                TunnelState.DISCONNECTED
                            if (reconnect) {
                                "DNS 设置已保存，重新连接后生效。"
                            } else {
                                "已保存 ${activeProfile!!.name} 的 DNS 设置。"
                            }
                        },
                        onFailure = { it.message ?: "无法保存 DNS 设置" }
                    )
                }
            ) {
                Text("保存 DNS 设置", maxLines = 1, overflow = TextOverflow.Ellipsis, softWrap = false)
            }
            activeDnsMessage?.let { msg ->
                Spacer(Modifier.height(6.dp))
                Text(
                    msg,
                    style = MaterialTheme.typography.bodySmall.copy(
                        color = if (activeDnsIsError) RedDegraded else AccentCyan
                    )
                )
            }
        }
    }
}
