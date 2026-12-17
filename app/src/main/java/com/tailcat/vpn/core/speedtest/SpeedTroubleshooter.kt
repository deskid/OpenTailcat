package com.tailcat.vpn.core.speedtest

import com.tailcat.vpn.core.model.NetworkMetrics
import com.tailcat.vpn.core.model.TunnelState
import com.tailcat.vpn.core.model.TransportType

enum class FindingSeverity { INFO, WARNING, ERROR }

data class TroubleshootFinding(
    val severity: FindingSeverity,
    val message: String
)

/**
 * Surfaces silent speed-test and tunnel failure causes as user-facing findings.
 *
 * Diagnostic text never includes public exit/Direct endpoints — those stay in
 * structured fields. Only private/loopback host hints may appear in free text.
 */
object SpeedTroubleshooter {

    private const val REDACTED = "[ip-redacted]"
    private const val TOKEN_REDACTED = "[token-redacted]"

    // Runs of characters an IP literal can contain; each run is validated as
    // a literal so a neighbouring word character cannot leave part of an
    // address behind (e.g. "x2001:db8::1", "ip_203.0.113.5").
    private val CANDIDATE = Regex("""[0-9A-Fa-f:.]+""")

    // IPv4 written with dashes inside hostnames (ec2-203-0-113-5.compute...).
    private val DASHED_IPV4 = Regex("""(?<![0-9])[0-9]{1,3}(?:-[0-9]{1,3}){3}(?![0-9])""")

    private val TOKEN_PATTERN = Regex("""\btc[A-Za-z0-9_-]{16,}\b""")

    private val PRIVATE_HINT = Regex(
        """(?:10\.\d{1,3}\.\d{1,3}\.\d{1,3}|192\.168\.\d{1,3}\.\d{1,3}|127\.\d{1,3}\.\d{1,3}\.\d{1,3}|172\.(?:1[6-9]|2\d|3[01])\.\d{1,3}\.\d{1,3})"""
    )

    private val IPV4_WITH_PORT = Regex("""(.+):([0-9]{1,5})""")

    fun sanitizeMessage(raw: String?): String {
        if (raw.isNullOrBlank()) return raw.orEmpty()
        val detokened = TOKEN_PATTERN.replace(raw, TOKEN_REDACTED)
        val undashed = DASHED_IPV4.replace(detokened) { m ->
            if (isIpv4(m.value.replace('-', '.'))) REDACTED else m.value
        }
        return CANDIDATE.replace(undashed) { m -> redactToken(m.value) }
    }

    private fun redactToken(token: String): String {
        if (isIpv6(token)) return REDACTED
        // Strip leading '.' or single ':' (preserving leading "::") and trailing '.' / ':'.
        var start = 0
        while (start < token.length) {
            val ch = token[start]
            if (ch == '.' || (ch == ':' && !(start + 1 < token.length && token[start + 1] == ':'))) {
                start++
            } else {
                break
            }
        }
        var end = token.length
        while (end > start && (token[end - 1] == '.' || token[end - 1] == ':')) {
            if (token[end - 1] == ':' && end - 2 >= start && token[end - 2] == ':') break
            end--
        }
        val prefix = token.substring(0, start)
        val trimmed = token.substring(start, end)
        val suffix = token.substring(end)
        if (isIpv6(trimmed)) return prefix + REDACTED + suffix
        if (isIpv4(trimmed)) return prefix + keepPrivate(trimmed) + suffix
        IPV4_WITH_PORT.matchEntire(trimmed)?.let { m ->
            if (isIpv4(m.groupValues[1])) return prefix + keepPrivate(m.groupValues[1]) + ":" + m.groupValues[2] + suffix
        }
        // Strip leading hex-word ':' prefix (e.g. "ab:203.0.113.5", "dead:2001:db8::1").
        val firstColon = trimmed.indexOf(':')
        if (firstColon in 1 until trimmed.length - 1 &&
            trimmed.substring(0, firstColon).all { it.isDigit() || it.lowercaseChar() in 'a'..'f' }
        ) {
            val hexPrefix = prefix + trimmed.substring(0, firstColon + 1)
            val rest = trimmed.substring(firstColon + 1)
            if (isIpv6(rest)) return hexPrefix + REDACTED + suffix
            if (isIpv4(rest)) return hexPrefix + keepPrivate(rest) + suffix
            IPV4_WITH_PORT.matchEntire(rest)?.let { m ->
                if (isIpv4(m.groupValues[1])) return hexPrefix + keepPrivate(m.groupValues[1]) + ":" + m.groupValues[2] + suffix
            }
        }
        return token
    }

    private fun keepPrivate(ipv4: String): String =
        if (PRIVATE_HINT.matches(ipv4)) ipv4 else REDACTED

    private fun isIpv4(s: String): Boolean {
        val parts = s.split('.')
        return parts.size == 4 && parts.all { p ->
            p.length in 1..3 && p.all(Char::isDigit) && p.toInt() <= 255
        }
    }

    private fun isHextet(s: String): Boolean =
        s.length in 1..4 && s.all { it.isDigit() || it.lowercaseChar() in 'a'..'f' }

    /** Literal IPv6 check (no resolver involved): hextets, one "::", optional IPv4 tail. */
    private fun isIpv6(s: String): Boolean {
        if (s.count { it == ':' } < 2) return false
        var body = s
        var tailGroups = 0
        val lastColon = body.lastIndexOf(':')
        val tail = body.substring(lastColon + 1)
        if (tail.contains('.')) {
            if (!isIpv4(tail)) return false
            body = body.substring(0, lastColon)
            tailGroups = 2
            if (body.endsWith(':')) body += ":" // "::1.2.3.4" keeps its "::"
        }
        val first = body.indexOf("::")
        if (first != body.lastIndexOf("::")) return false
        if (first < 0) {
            val groups = body.split(':')
            return groups.size + tailGroups == 8 && groups.all(::isHextet)
        }
        val left = body.substring(0, first).let { if (it.isEmpty()) emptyList() else it.split(':') }
        val right = body.substring(first + 2).let { if (it.isEmpty()) emptyList() else it.split(':') }
        return (left + right).all(::isHextet) && left.size + right.size + tailGroups <= 7
    }

    fun diagnose(
        tunnelState: TunnelState,
        metrics: NetworkMetrics?,
        stage: SpeedTestStage,
        errorMessage: String?,
        viaGateway: Boolean,
        nowUnixSec: Long,
        stageDetail: String? = null
    ): List<TroubleshootFinding> {
        val findings = mutableListOf<TroubleshootFinding>()
        val msg = sanitizeMessage(errorMessage)
        val detail = sanitizeMessage(stageDetail)

        if (stage == SpeedTestStage.FAILED) {
            if (msg.isNotBlank()) {
                findings += TroubleshootFinding(FindingSeverity.ERROR, msg)
            } else {
                findings += TroubleshootFinding(FindingSeverity.ERROR, "测速未能完成")
            }
            if (detail.isNotBlank()) {
                findings += TroubleshootFinding(FindingSeverity.INFO, detail)
            }
        }

        if (viaGateway) {
            when {
                metrics == null -> findings += TroubleshootFinding(
                    FindingSeverity.WARNING,
                    "暂无实时隧道数据，无法判断网关测速缓慢或失败的原因。"
                )
                !metrics.isLiveRunning(nowUnixSec) -> findings += TroubleshootFinding(
                    FindingSeverity.ERROR,
                    "隧道心跳无效（状态=${metrics.state.ifBlank { "未知" }}），网关测速将失败。"
                )
                else -> {
                    if (metrics.discoStale) {
                        findings += TroubleshootFinding(
                            FindingSeverity.WARNING,
                            "网关未响应最近的发现探测，当前显示的延迟和连接路径已过期。"
                        )
                    }
                    when (metrics.transportType) {
                        TransportType.DERP_RELAY -> findings += TroubleshootFinding(
                            FindingSeverity.WARNING,
                            "正在通过 DERP 中继（区域 ${metrics.derpRegionCode ?: metrics.derpRegionId ?: "?"}），延迟通常高于直连。"
                        )
                        TransportType.UNKNOWN -> findings += TroubleshootFinding(
                            FindingSeverity.WARNING,
                            "连接路径未知，无法判断是直连还是中继。"
                        )
                        TransportType.DIRECT_P2P -> Unit
                    }
                    if (metrics.tcpOnly) {
                        findings += TroubleshootFinding(
                            FindingSeverity.WARNING,
                            "本次连接的网关仅支持 TCP。非 DNS 的 UDP 流量会被丢弃，DNS 使用 TCP。"
                        )
                    }
                    if (metrics.rttLatencyMs > 0 && metrics.rttLatencyMs >= 250) {
                        findings += TroubleshootFinding(
                            FindingSeverity.WARNING,
                            "隧道延迟为 ${metrics.rttLatencyMs} ms，网络路径较慢或中继距离较远。"
                        )
                    }
                    val drops = metrics.dropCounters
                    if (drops.total > 0) {
                        findings += TroubleshootFinding(
                            FindingSeverity.WARNING,
                            "隧道丢包：格式错误=${drops.malformedIp}，超出 MTU=${drops.mtuExceeded}，" +
                                "队列已满=${drops.queueExhaustion}，策略拒绝=${drops.policyRejections}，" +
                                "链路队列=${drops.linkQueueDrops}，UDP 缓冲=${drops.udpBufferDrops}"
                        )
                    }
                    if (metrics.egressAuditError != null) {
                        findings += TroubleshootFinding(
                            FindingSeverity.WARNING,
                            "出口检测失败：${sanitizeMessage(metrics.egressAuditError)}"
                        )
                    }
                    if (!metrics.ipv6Egress && stage == SpeedTestStage.FAILED) {
                        findings += TroubleshootFinding(
                            FindingSeverity.INFO,
                            "网关 IPv6 出口未启用，IPv6 目标会回退到隧道内的 IPv4。"
                        )
                    }
                }
            }
        } else if (tunnelState != TunnelState.DISCONNECTED) {
            findings += TroubleshootFinding(
                FindingSeverity.WARNING,
                "测速时隧道尚未连接，使用的是本机路由。若 VPN 接口仍存在，流量会进入该接口；结果不代表网关速度。"
            )
        }

        if (stage == SpeedTestStage.FAILED && viaGateway) {
            findings += TroubleshootFinding(
                FindingSeverity.INFO,
                "请先断开 VPN，再测一次本机网络，以便比较网关和本机网络速度。"
            )
        }

        return findings
    }
}
