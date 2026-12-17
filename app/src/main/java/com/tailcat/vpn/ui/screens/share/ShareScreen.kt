package com.tailcat.vpn.ui.screens.share

import android.Manifest
import android.content.ClipData
import android.content.ClipDescription
import android.content.ClipboardManager
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.PersistableBundle
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.core.content.ContextCompat
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.tailcat.vpn.core.exitnode.ExitNodeStats
import com.tailcat.vpn.core.exitnode.GuestDevice
import com.tailcat.vpn.core.exitnode.PendingDevice
import com.tailcat.vpn.core.exitnode.deviceShortId
import com.tailcat.vpn.core.metrics.TrafficFormat
import com.tailcat.vpn.core.model.TunnelState
import com.tailcat.vpn.service.ExitNodeAdmission
import com.tailcat.vpn.service.ExitNodeRelay
import com.tailcat.vpn.service.ExitNodeUiState
import com.tailcat.vpn.ui.SecureWindowWhile
import com.tailcat.vpn.ui.screens.home.QrMatrixCanvas
import com.tailcat.vpn.ui.screens.home.encodeTokenQr
import com.tailcat.vpn.ui.theme.AccentCyan
import com.tailcat.vpn.ui.theme.TailcatButtons
import com.tailcat.vpn.ui.theme.BorderSubtle
import com.tailcat.vpn.ui.theme.EmeraldConnected
import com.tailcat.vpn.ui.theme.RedDegraded
import com.tailcat.vpn.ui.theme.TailcatShapes
import com.tailcat.vpn.ui.theme.TailcatText
import com.tailcat.vpn.ui.theme.TextMuted
import com.tailcat.vpn.ui.theme.TextPrimary
import com.tailcat.vpn.ui.theme.TextSecondary
import com.tailcat.vpn.ui.theme.YellowWarning
import com.tailcat.vpn.ui.theme.panel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Share this phone's connection as an exit gateway. A separate screen on
 * purpose: the home screen is the client (a ring that connects *to* a
 * gateway), and this is the opposite role, so it gets its own state, copy and
 * safety messaging instead of a mode switch on the connect ring.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ShareScreen(
    onNavigateBack: () -> Unit,
    viewModel: ShareViewModel = viewModel()
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val duration by viewModel.duration.collectAsStateWithLifecycle()
    val admission by viewModel.admission.collectAsStateWithLifecycle()
    val relay by viewModel.relay.collectAsStateWithLifecycle()
    val tunnelState by viewModel.tunnelState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val snackbar = remember { SnackbarHostState() }
    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) {
        viewModel.start()
    }

    LaunchedEffect(Unit) {
        viewModel.events.collect { snackbar.showSnackbar(it) }
    }
    // The code on screen is a credential: no screenshots or recents preview
    // while it is shown.
    SecureWindowWhile(state is ExitNodeUiState.Sharing)

    Scaffold(
        containerColor = Color.Transparent,
        snackbarHost = { SnackbarHost(snackbar) },
        topBar = {
            TopAppBar(
                title = { Text("共享本机网络", color = TextPrimary) },
                navigationIcon = {
                    IconButton(onClick = onNavigateBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, "返回", tint = TextPrimary)
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = Color.Transparent)
            )
        }
    ) { innerPadding ->
        Column(
            verticalArrangement = Arrangement.spacedBy(12.dp),
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .imePadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 8.dp)
        ) {
            when (val s = state) {
                ExitNodeUiState.Idle -> SetupContent(
                    duration = duration,
                    admission = admission,
                    relay = relay,
                    blockedReason = when {
                        !viewModel.availability.isAvailable -> viewModel.availability.message
                        tunnelState != TunnelState.DISCONNECTED ->
                            "请先断开 VPN。共享网络和 VPN 不能同时运行。"
                        else -> null
                    },
                    onDuration = viewModel::selectDuration,
                    onAdmission = viewModel::selectAdmission,
                    onRelayEnabled = viewModel::selectRelayEnabled,
                    onRelayHostname = viewModel::setRelayHostname,
                    onRelayDerpPort = viewModel::setRelayDerpPort,
                    onRelayStunPort = viewModel::setRelayStunPort,
                    onStart = {
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                            ContextCompat.checkSelfPermission(
                                context,
                                Manifest.permission.POST_NOTIFICATIONS
                            ) != PackageManager.PERMISSION_GRANTED
                        ) {
                            notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                        } else {
                            viewModel.start()
                        }
                    }
                )
                ExitNodeUiState.Starting -> StartingContent()
                is ExitNodeUiState.Sharing -> SharingContent(
                    token = s.token,
                    stats = s.stats,
                    onApprove = viewModel::approve,
                    onDeny = viewModel::deny,
                    onRevoke = viewModel::revoke,
                    onStop = viewModel::stop,
                    onCopied = { scope.launch { snackbar.showSnackbar("连接码已复制到剪贴板") } }
                )
                is ExitNodeUiState.Ended -> EndedContent(s.message, viewModel::acknowledgeEnded)
            }
        }
    }
}

// ---- setup ------------------------------------------------------------------

@Composable
private fun SetupContent(
    duration: ShareDuration,
    admission: ExitNodeAdmission,
    relay: ShareRelay,
    blockedReason: String?,
    onDuration: (ShareDuration) -> Unit,
    onAdmission: (ExitNodeAdmission) -> Unit,
    onRelayEnabled: (Boolean) -> Unit,
    onRelayHostname: (String) -> Unit,
    onRelayDerpPort: (String) -> Unit,
    onRelayStunPort: (String) -> Unit,
    onStart: () -> Unit
) {
    Card {
        Text("共享本机网络", style = MaterialTheme.typography.titleMedium)
        Spacer(Modifier.height(6.dp))
        Text(
            "访客扫描连接码后，网络流量会通过本机转发。网站和服务会看到" +
                "本机的 IP 地址，并消耗本机流量和电量。",
            style = MaterialTheme.typography.bodyMedium.copy(color = TextSecondary)
        )
    }

    Card {
        Eyebrow("共享时长")
        Spacer(Modifier.height(8.dp))
        DurationChoices(duration, onDuration)
        Spacer(Modifier.height(4.dp))
        Text(
            if (duration.isTimed) {
                "到达设定时间后，连接码失效，共享自动停止。"
            } else {
                "共享会持续到你选择“停止共享”。如果 Android 关闭应用，共享也会停止，" +
                    "连接码随之失效。每台新设备仍需你批准。"
            },
            style = MaterialTheme.typography.bodySmall.copy(color = TextMuted)
        )
    }

    Card {
        Eyebrow("连接权限")
        Spacer(Modifier.height(4.dp))
        AdmissionOption(
            selected = admission == ExitNodeAdmission.APPROVAL,
            title = "逐台批准",
            body = "新设备需等待你批准。仅有连接码无法直接连接。",
            recommended = true,
            onClick = { onAdmission(ExitNodeAdmission.APPROVAL) }
        )
        AdmissionOption(
            selected = admission == ExitNodeAdmission.OPEN,
            title = "无需批准",
            body = if (duration.isTimed) {
                "连接码有效期内，任何持有连接码的人都能连接。"
            } else {
                "必须设定时限，避免泄露的连接码被长期使用。"
            },
            recommended = false,
            enabled = duration.isTimed,
            onClick = { onAdmission(ExitNodeAdmission.OPEN) }
        )
    }

    RelayCard(
        relay = relay,
        onEnabled = onRelayEnabled,
        onHostname = onRelayHostname,
        onDerpPort = onRelayDerpPort,
        onStunPort = onRelayStunPort
    )

    Text(
        "请保持亮屏或为设备充电。若已启用“始终开启 VPN”和" +
            "“阻止未使用 VPN 的连接”，请在共享期间关闭这些设置；否则 Android 会" +
            "阻止本应用联网。",
        style = MaterialTheme.typography.bodySmall.copy(color = TextMuted),
        modifier = Modifier.padding(horizontal = 4.dp)
    )

    if (blockedReason != null) Notice(blockedReason, YellowWarning)

    Button(
        onClick = onStart,
        enabled = blockedReason == null && relay.problem == null,
        colors = TailcatButtons.filled(),
        modifier = Modifier.fillMaxWidth().height(52.dp)
    ) {
        Text("开始共享", maxLines = 1, overflow = TextOverflow.Ellipsis, softWrap = false)
    }
}

/**
 * Relay choice. The default is invisible to the host on purpose: one tap starts
 * sharing. Naming a relay is for operators who run one, and it is embedded in
 * the code, so the guest needs no matching setting.
 */
@Composable
private fun RelayCard(
    relay: ShareRelay,
    onEnabled: (Boolean) -> Unit,
    onHostname: (String) -> Unit,
    onDerpPort: (String) -> Unit,
    onStunPort: (String) -> Unit
) {
    val hostProblem = ExitNodeRelay.validateHostname(relay.hostname)
    val derpOk = relay.derpPort.toIntOrNull()?.let { it in 1..65535 } == true
    val stunOk = relay.stunPort.toIntOrNull()?.let { it in 1..65535 } == true

    Card {
        Eyebrow("中继")
        Spacer(Modifier.height(4.dp))
        Text(
            "访客通过中继连接本机。自动模式选择延迟最低的公共中继；" +
                "自定义模式使用你指定的中继服务器。",
            style = MaterialTheme.typography.bodySmall.copy(color = TextSecondary)
        )
        AdmissionOption(
            selected = !relay.enabled,
            title = "自动",
            body = "根据实测延迟选择公共中继，适用于各种网络。",
            recommended = true,
            onClick = { onEnabled(false) }
        )
        AdmissionOption(
            selected = relay.enabled,
            title = "自定义中继",
            body = "访客必须能访问中继，且中继须使用与域名匹配的有效 TLS 证书。",
            recommended = false,
            onClick = { onEnabled(true) }
        )
        if (relay.enabled) {
            Spacer(Modifier.height(8.dp))
            OutlinedTextField(
                value = relay.hostname,
                onValueChange = onHostname,
                label = { Text("中继域名") },
                placeholder = { Text("derp.example.com") },
                singleLine = true,
                isError = hostProblem != null,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                modifier = Modifier.fillMaxWidth()
            )
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = relay.derpPort,
                    onValueChange = onDerpPort,
                    label = { FieldLabel("DERP 端口") },
                    singleLine = true,
                    isError = !derpOk,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier.weight(1f)
                )
                OutlinedTextField(
                    value = relay.stunPort,
                    onValueChange = onStunPort,
                    label = { FieldLabel("STUN 端口") },
                    singleLine = true,
                    isError = !stunOk,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier.weight(1f)
                )
            }
            Spacer(Modifier.height(6.dp))
            Text(
                relay.problem
                    ?: "域名已包含在连接码中，访客无需额外配置。",
                style = MaterialTheme.typography.bodySmall.copy(
                    color = if (relay.problem != null) RedDegraded else TextMuted
                )
            )
        }
    }
}

@Composable
private fun AdmissionOption(
    selected: Boolean,
    title: String,
    body: String,
    recommended: Boolean,
    enabled: Boolean = true,
    onClick: () -> Unit
) {
    Row(
        verticalAlignment = Alignment.Top,
        modifier = Modifier
            .fillMaxWidth()
            .selectable(selected = selected, enabled = enabled, role = Role.RadioButton, onClick = onClick)
            .padding(vertical = 6.dp)
    ) {
        RadioButton(
            selected = selected,
            onClick = null,
            enabled = enabled,
            modifier = Modifier.padding(top = 2.dp, end = 12.dp)
        )
        Column {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    title,
                    style = MaterialTheme.typography.bodyLarge.copy(color = if (enabled) TextPrimary else TextMuted)
                )
                if (recommended) {
                    Spacer(Modifier.width(8.dp))
                    Text("推荐", style = TailcatText.Eyebrow.copy(color = EmeraldConnected))
                }
            }
            Text(body, style = MaterialTheme.typography.bodySmall.copy(color = TextSecondary))
        }
    }
}

@Composable
private fun StartingContent() {
    Card {
        Row(verticalAlignment = Alignment.CenterVertically) {
            CircularProgressIndicator(color = AccentCyan, strokeWidth = 2.dp, modifier = Modifier.size(20.dp))
            Spacer(Modifier.width(12.dp))
            Text("正在启动，连接中继…", style = MaterialTheme.typography.bodyMedium)
        }
    }
}

// ---- sharing ----------------------------------------------------------------

@Composable
private fun SharingContent(
    token: String,
    stats: ExitNodeStats,
    onApprove: (String) -> Unit,
    onDeny: (String) -> Unit,
    onRevoke: (String) -> Unit,
    onStop: () -> Unit,
    onCopied: () -> Unit
) {
    val now by rememberNowSec()
    val expires = stats.expiresUnixSec

    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(horizontal = 4.dp)) {
        Box(Modifier.size(8.dp).background(EmeraldConnected, CircleShape))
        Spacer(Modifier.width(10.dp))
        Text("共享中", style = TailcatText.Status.copy(color = EmeraldConnected))
        Spacer(Modifier.weight(1f))
        Text(
            if (expires == null) "不限时" else "剩余 ${formatRemaining((expires - now).coerceAtLeast(0))}",
            style = TailcatText.Metric.copy(color = TextSecondary)
        )
    }

    CodeCard(token, openAdmission = stats.openAdmission, onCopied = onCopied)

    if (stats.pending.isNotEmpty()) {
        Card(border = YellowWarning.copy(alpha = 0.5f)) {
            Eyebrow("等待批准")
            if (stats.suspiciousRequests) {
                Spacer(Modifier.height(6.dp))
                Text(
                    "有多台设备请求连接，连接码可能已被转发。" +
                        "请只批准你认识的设备。",
                    style = MaterialTheme.typography.bodySmall.copy(color = YellowWarning)
                )
            }
            stats.pending.forEach { PendingRow(it, onApprove, onDeny) }
        }
    }

    Card {
        Eyebrow("设备")
        if (stats.guests.isEmpty()) {
            Spacer(Modifier.height(6.dp))
            Text(
                if (stats.openAdmission) "暂无设备连接。"
                else "暂无已批准的设备。新设备会显示在上方，等待批准。",
                style = MaterialTheme.typography.bodyMedium.copy(color = TextSecondary)
            )
        }
        stats.guests.forEach { GuestRow(it, onRevoke) }
    }

    Card {
        Eyebrow("流量")
        Spacer(Modifier.height(6.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Stat("访客上传", TrafficFormat.formatBytes(stats.bytesFromGuests))
            Stat("访客下载", TrafficFormat.formatBytes(stats.bytesToGuests))
            Stat("当前连接", stats.activeFlows.toString())
        }
        if (stats.policyRejections > 0) {
            Spacer(Modifier.height(8.dp))
            Text(
                "已阻止 ${stats.policyRejections} 次访问本机或本地网络的尝试。",
                style = MaterialTheme.typography.bodySmall.copy(color = TextMuted)
            )
        }
    }

    OutlinedButton(
        onClick = onStop,
        colors = ButtonDefaults.outlinedButtonColors(contentColor = RedDegraded),
        modifier = Modifier.fillMaxWidth().height(52.dp)
    ) {
        Text("停止共享")
    }
    Text(
        "停止共享后会销毁本次密钥，连接码无法再次使用。",
        style = MaterialTheme.typography.bodySmall.copy(color = TextMuted),
        modifier = Modifier.padding(horizontal = 4.dp)
    )
}

@Composable
private fun CodeCard(token: String, openAdmission: Boolean, onCopied: () -> Unit) {
    val context = LocalContext.current
    val matrix = remember(token) { runCatching { encodeTokenQr(token) }.getOrNull() }
    Card {
        Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.fillMaxWidth()) {
            if (matrix != null) {
                QrMatrixCanvas(matrix, Modifier.size(248.dp))
            } else {
                Text("连接码过长，无法生成二维码。请复制连接码。")
            }
            Spacer(Modifier.height(12.dp))
            OutlinedButton(onClick = {
                copySensitive(context, token)
                onCopied()
            }) {
                Icon(Icons.Default.ContentCopy, null, Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text("复制连接码")
            }
        }
        Spacer(Modifier.height(10.dp))
        if (openAdmission) {
            Notice("连接码有效期内，任何持有连接码的人都能使用本机网络。", RedDegraded)
        } else {
            Text(
                "访客扫描连接码后，设备会显示在下方，等待你批准。",
                style = MaterialTheme.typography.bodySmall.copy(color = TextSecondary)
            )
        }
    }
}

@Composable
private fun PendingRow(device: PendingDevice, onApprove: (String) -> Unit, onDeny: (String) -> Unit) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.fillMaxWidth().padding(top = 8.dp)
    ) {
        Column(Modifier.weight(1f)) {
            Text(deviceShortId(device.key), style = TailcatText.Metric)
            Text("请求连接", style = MaterialTheme.typography.bodySmall.copy(color = TextSecondary))
        }
        TextButton(onClick = { onDeny(device.key) }) { Text("拒绝", color = TextSecondary) }
        Button(
            onClick = { onApprove(device.key) },
            colors = TailcatButtons.filled()
        ) { Text("批准") }
    }
}

@Composable
private fun GuestRow(device: GuestDevice, onRevoke: (String) -> Unit) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.fillMaxWidth().padding(top = 8.dp)
    ) {
        Column(Modifier.weight(1f)) {
            Text(deviceShortId(device.key), style = TailcatText.Metric)
            Text(
                when {
                    device.flows == 0L -> "已批准，暂无活动连接"
                    device.activeFlows > 0 -> "${device.activeFlows} 个连接，${TrafficFormat.formatBytes(device.totalBytes)}"
                    else -> "空闲，${TrafficFormat.formatBytes(device.totalBytes)}"
                },
                style = MaterialTheme.typography.bodySmall.copy(color = TextSecondary)
            )
        }
        TextButton(onClick = { onRevoke(device.key) }) { Text("移除", color = RedDegraded) }
    }
}

@Composable
private fun Stat(label: String, value: String) {
    Column {
        Text(value, style = TailcatText.Metric)
        Text(label, style = MaterialTheme.typography.bodySmall.copy(color = TextMuted))
    }
}

@Composable
private fun EndedContent(message: String, onDone: () -> Unit) {
    Card {
        Text(message, style = MaterialTheme.typography.bodyLarge)
        Spacer(Modifier.height(4.dp))
        Text(
            "此连接码已失效。",
            style = MaterialTheme.typography.bodyMedium.copy(color = TextSecondary)
        )
    }
    Button(
        onClick = onDone,
        colors = TailcatButtons.filled(),
        modifier = Modifier.fillMaxWidth().height(52.dp)
    ) { Text("关闭") }
}

/** Two fixed rows, so a narrower phone does not wrap one chip and stretch the next. */
@Composable
private fun DurationChoices(duration: ShareDuration, onDuration: (ShareDuration) -> Unit) {
    val options = ShareDuration.entries
    DurationRow(options.take(3), duration, onDuration)
    Spacer(Modifier.height(8.dp))
    DurationRow(options.drop(3), duration, onDuration)
}

@Composable
private fun DurationRow(
    options: List<ShareDuration>,
    duration: ShareDuration,
    onDuration: (ShareDuration) -> Unit
) {
    Row(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        options.forEach { option ->
            FilterChip(
                selected = option == duration,
                onClick = { onDuration(option) },
                label = { FieldLabel(option.label) },
                modifier = Modifier.weight(1f)
            )
        }
    }
}

@Composable
private fun FieldLabel(text: String) {
    Text(text, maxLines = 1, overflow = TextOverflow.Ellipsis, softWrap = false)
}

// ---- small pieces -------------------------------------------------------------

@Composable
private fun Card(
    border: Color = BorderSubtle,
    content: @Composable () -> Unit
) {
    Column(
        Modifier
            .fillMaxWidth()
            .panel(border = border)
            .padding(14.dp)
    ) { content() }
}

@Composable
private fun Eyebrow(text: String) {
    Text(text, style = TailcatText.Eyebrow.copy(color = TextMuted))
}

@Composable
private fun Notice(message: String, color: Color) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .panel(TailcatShapes.Tile, fill = color.copy(alpha = 0.14f), border = color.copy(alpha = 0.45f))
            .padding(horizontal = 14.dp, vertical = 10.dp)
    ) {
        Icon(Icons.Default.WarningAmber, null, tint = color, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(10.dp))
        Text(message, style = MaterialTheme.typography.bodySmall.copy(color = color))
    }
}

/** A ticking wall clock in seconds, so the countdown moves between engine polls. */
@Composable
private fun rememberNowSec(): State<Long> = produceState(System.currentTimeMillis() / 1000) {
    while (true) {
        value = System.currentTimeMillis() / 1000
        delay(1_000)
    }
}

internal fun formatRemaining(seconds: Long): String {
    val s = seconds.coerceAtLeast(0)
    val h = s / 3600
    val m = (s % 3600) / 60
    val sec = s % 60
    return if (h > 0) "%d:%02d:%02d".format(h, m, sec) else "%02d:%02d".format(m, sec)
}

/** Copies the code and, on Android 13+, asks the system not to show it in the clipboard preview. */
private fun copySensitive(context: Context, token: String) {
    val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager ?: return
    val clip = ClipData.newPlainText("OpenTailcat 连接码", token)
    if (Build.VERSION.SDK_INT >= 33) {
        clip.description.extras = PersistableBundle().apply {
            putBoolean(ClipDescription.EXTRA_IS_SENSITIVE, true)
        }
    }
    clipboard.setPrimaryClip(clip)
}
