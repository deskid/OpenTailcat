package com.tailcat.vpn.core.dns

import java.net.Inet6Address
import java.net.InetAddress

sealed class DnsValidationResult {
    data class Valid(val ip: String, val isIpv6: Boolean) : DnsValidationResult()
    data class Invalid(val reason: String) : DnsValidationResult()
}

/**
 * Strict IP address validator for DNS resolvers.
 * Ensures resolver addresses passed to Android VpnService.Builder and
 * native tunnel engines are valid unicast IP addresses.
 */
object DnsValidator {

    fun isValid(ip: String?): Boolean {
        return validate(ip) is DnsValidationResult.Valid
    }

    /**
     * Returns why [resolver] cannot work through this gateway, or null when
     * it can. An IPv6 resolver needs gateway IPv6 internet ([ipv6Egress],
     * measured by prepare); without it the engine refuses every lookup and
     * the device would have no DNS while the VPN shows connected.
     */
    fun gatewayRejection(resolver: DnsValidationResult.Valid, ipv6Egress: Boolean): String? =
        if (resolver.isIpv6 && !ipv6Egress) {
            "DNS 服务器 ${resolver.ip} 使用 IPv6，但此网关无法访问 IPv6 互联网。请使用 IPv4 DNS，例如 1.1.1.1。"
        } else {
            null
        }

    fun validate(rawInput: String?): DnsValidationResult {
        if (rawInput.isNullOrBlank()) {
            return DnsValidationResult.Invalid("DNS 服务器 IP 不能为空")
        }

        val trimmed = rawInput.trim()

        if (trimmed.contains("/") || trimmed.contains("%") ||
            trimmed.contains("[") || trimmed.contains("]") ||
            trimmed.startsWith("http://") || trimmed.startsWith("https://")
        ) {
            return DnsValidationResult.Invalid("请输入纯 IP 地址，不要包含括号、端口、路径、区域标识或 CIDR 前缀")
        }

        // Reject explicit host:port forms. Do not treat IPv6 hextets like ::53 as a port.
        if (trimmed.count { it == '.' } == 3 && trimmed.contains(":") &&
            trimmed.substringAfterLast(':').all { it.isDigit() }
        ) {
            return DnsValidationResult.Invalid("请输入纯 IP 地址，不要包含端口、路径、区域标识或 CIDR 前缀")
        }

        // Fast reject for domain names / hostnames containing alphabetical characters other than hex
        val hasLetters = trimmed.any { it.isLetter() }
        val isPotentiallyIpv6 = trimmed.contains(":")

        if (hasLetters && !isPotentiallyIpv6) {
            return DnsValidationResult.Invalid("DNS 服务器必须使用 IP 地址，不能使用域名")
        }

        // Check IPv6 first so IPv4-mapped/embedded IPv6 (e.g. 64:ff9b::1.1.1.1)
        // is not misrouted to IPv4 parsing.
        if (isPotentiallyIpv6) {
            return validateIpv6(trimmed)
        }

        if (trimmed.contains(".")) {
            return validateIpv4(trimmed)
        }

        return DnsValidationResult.Invalid("IP 地址格式无效")
    }

    private fun validateIpv4(ipStr: String): DnsValidationResult {
        val parts = ipStr.split(".")
        if (parts.size != 4) {
            return DnsValidationResult.Invalid("IPv4 地址必须包含 4 段数字")
        }

        val octets = IntArray(4)
        for (i in 0 until 4) {
            val part = parts[i]
            if (part.isEmpty() || part.length > 3) {
                return DnsValidationResult.Invalid("IPv4 地址中的数字段无效：'$part'")
            }
            if (!part.all { it.isDigit() }) {
                return DnsValidationResult.Invalid("地址段必须为数字：'$part'")
            }
            // Disallow leading zeroes that could be interpreted as octal (e.g. 01)
            if (part.length > 1 && part.startsWith("0")) {
                return DnsValidationResult.Invalid("IPv4 地址中的数字不能以零开头")
            }
            val num = part.toIntOrNull() ?: return DnsValidationResult.Invalid("地址段必须为数字：'$part'")
            if (num !in 0..255) {
                return DnsValidationResult.Invalid("地址段超出 0–255 范围：$num")
            }
            octets[i] = num
        }

        rejectUnusableIpv4Bytes(octets)?.let { return DnsValidationResult.Invalid(it) }

        return DnsValidationResult.Valid(ip = ipStr, isIpv6 = false)
    }

    private fun rejectUnusableIpv4Bytes(octets: IntArray): String? {
        // Unspecified / "this network" (0.0.0.0/8)
        if (octets[0] == 0) {
            return "不能将 0.0.0.0/8 地址用作 DNS 服务器"
        }
        // Loopback (127.0.0.0/8)
        if (octets[0] == 127) {
            return "不能将回环地址用作 VPN 的 DNS 服务器"
        }
        // Multicast (224.0.0.0/4) and reserved/broadcast (240.0.0.0/4)
        if (octets[0] in 224..239) {
            return "不能将组播地址用作 DNS 服务器"
        }
        if (octets[0] >= 240) {
            return "不能将保留的 IPv4 地址用作 DNS 服务器"
        }
        // Private/LAN ranges (RFC 1918): the live gateway's allowProxyDest
        // rejects private destinations, so a private forced resolver would
        // black out DNS entirely while CONNECTED.
        if (octets[0] == 10) {
            return "不能将私有地址 10.0.0.0/8 用作 VPN 的 DNS 服务器，网关拒绝访问私有地址"
        }
        if (octets[0] == 172 && octets[1] in 16..31) {
            return "不能将私有地址 172.16.0.0/12 用作 VPN 的 DNS 服务器，网关拒绝访问私有地址"
        }
        if (octets[0] == 192 && octets[1] == 168) {
            return "不能将私有地址 192.168.0.0/16 用作 VPN 的 DNS 服务器，网关拒绝访问私有地址"
        }
        // Carrier-grade NAT shared space (100.64.0.0/10, RFC 6598)
        if (octets[0] == 100 && octets[1] in 64..127) {
            return "不能将运营商 NAT 地址 100.64.0.0/10 用作 VPN 的 DNS 服务器"
        }
        // IPv4 link-local (169.254.0.0/16)
        if (octets[0] == 169 && octets[1] == 254) {
            return "不能将链路本地地址 169.254.0.0/16 用作 DNS 服务器"
        }
        // IETF protocol assignments (192.0.0.0/24), documentation (TEST-NET-1/2/3), benchmarking (198.18.0.0/15)
        if (octets[0] == 192 && octets[1] == 0 && (octets[2] == 0 || octets[2] == 2)) {
            return "不能将特殊用途 IPv4 地址用作 DNS 服务器"
        }
        if (octets[0] == 198 && ((octets[1] and 0xFE) == 18 || (octets[1] == 51 && octets[2] == 100))) {
            return "不能将特殊用途 IPv4 地址用作 DNS 服务器"
        }
        if (octets[0] == 203 && octets[1] == 0 && octets[2] == 113) {
            return "不能将文档示例 IPv4 地址用作 DNS 服务器"
        }
        return null
    }

    private fun validateIpv6(ipStr: String): DnsValidationResult {
        val parsed = runCatching {
            val addr = InetAddress.getByName(ipStr)
            if (addr is Inet6Address) addr else null
        }.getOrNull() ?: return DnsValidationResult.Invalid("IPv6 地址格式无效")

        if (parsed.isAnyLocalAddress) {
            return DnsValidationResult.Invalid("不能将 :: 用作 DNS 服务器")
        }

        if (parsed.isLoopbackAddress) {
            return DnsValidationResult.Invalid("不能将 IPv6 回环地址 ::1 用作 VPN 的 DNS 服务器")
        }

        if (parsed.isMulticastAddress) {
            return DnsValidationResult.Invalid("不能将 IPv6 组播地址用作 DNS 服务器")
        }

        if (parsed.isLinkLocalAddress) {
            return DnsValidationResult.Invalid("不能将 IPv6 链路本地地址用作 DNS 服务器")
        }

        val raw = parsed.address
        if (raw.size != 16) {
            return DnsValidationResult.Invalid("IPv6 地址格式无效")
        }
        // Unique-local (fc00::/7, RFC 4193) and deprecated site-local (fec0::/10)
        if ((raw[0].toInt() and 0xFE) == 0xFC) {
            return DnsValidationResult.Invalid("不能将 IPv6 唯一本地地址用作 DNS 服务器")
        }
        if (raw[0] == 0xFE.toByte() && (raw[1].toInt() and 0xC0) == 0xC0) {
            return DnsValidationResult.Invalid("不能将 IPv6 站点本地地址用作 DNS 服务器")
        }
        // Deprecated IPv4-compatible IPv6 ::/96
        if ((0 until 12).all { raw[it] == 0.toByte() }) {
            return DnsValidationResult.Invalid("不能将兼容 IPv4 的 IPv6 地址用作 DNS 服务器")
        }
        // Discard-only 100::/64
        if (raw[0] == 0x01.toByte() && raw[1] == 0x00.toByte() && (2 until 8).all { raw[it] == 0.toByte() }) {
            return DnsValidationResult.Invalid("不能将仅用于丢弃流量的 100::/64 地址用作 DNS 服务器")
        }
        // Documentation 2001:db8::/32
        if (raw[0] == 0x20.toByte() && raw[1] == 0x01.toByte() && raw[2] == 0x0d.toByte() && raw[3] == 0xb8.toByte()) {
            return DnsValidationResult.Invalid("不能将文档示例地址 2001:db8::/32 用作 DNS 服务器")
        }
        // RFC 8215 local-use NAT64 64:ff9b:1::/48
        if (raw[0] == 0x00.toByte() && raw[1] == 0x64.toByte() &&
            raw[2] == 0xff.toByte() && raw[3] == 0x9b.toByte() &&
            raw[4] == 0x00.toByte() && raw[5] == 0x01.toByte()
        ) {
            return DnsValidationResult.Invalid("不能将本地 NAT64 地址 64:ff9b:1::/48 用作 DNS 服务器")
        }
        // Well-known NAT64 64:ff9b::/96: validate the embedded IPv4 address
        if (raw[0] == 0x00.toByte() && raw[1] == 0x64.toByte() &&
            raw[2] == 0xff.toByte() && raw[3] == 0x9b.toByte() &&
            (4 until 12).all { raw[it] == 0.toByte() }
        ) {
            val v4Octets = intArrayOf(
                raw[12].toInt() and 0xff,
                raw[13].toInt() and 0xff,
                raw[14].toInt() and 0xff,
                raw[15].toInt() and 0xff
            )
            rejectUnusableIpv4Bytes(v4Octets)?.let { return DnsValidationResult.Invalid(it) }
        }

        return DnsValidationResult.Valid(ip = ipStr, isIpv6 = true)
    }
}
