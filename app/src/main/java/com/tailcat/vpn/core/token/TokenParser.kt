package com.tailcat.vpn.core.token

import java.net.Inet6Address
import java.net.InetAddress
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.charset.CharacterCodingException
import java.nio.charset.CodingErrorAction
import java.text.SimpleDateFormat
import java.util.Base64
import java.util.Date
import java.util.Locale

enum class TokenClassification {
    VALID_OFFICIAL_SHORT,
    VALID_OFFICIAL_RESOLVED,
    LEGACY_REISSUE_REQUIRED,
    EXPIRED,
    INVALID
}

enum class TokenErrorCode {
    ERR_NONE,
    ERR_TOKEN_LENGTH,
    ERR_WHITESPACE,
    ERR_INVALID_PREFIX,
    ERR_BASE64_CHAR,
    ERR_BASE64_PADDED,
    ERR_BASE64_DECODE,
    ERR_CBOR_TOO_LARGE,
    ERR_CBOR_MALFORMED,
    ERR_NOT_MAP,
    ERR_DUPLICATE_KEY,
    ERR_TRAILING_DATA,
    ERR_MISSING_NODE_KEY,
    ERR_INVALID_NODE_KEY,
    ERR_MISSING_DISCO_KEY,
    ERR_INVALID_DISCO_KEY,
    ERR_SYNTHETIC_DISCO_KEY,
    ERR_MISSING_REGION,
    ERR_INVALID_REGION_ID,
    ERR_INVALID_REGION_TYPE,
    ERR_INVALID_STRUCTURED_REGION,
    ERR_INVALID_EXPIRATION,
    ERR_INVALID_ISSUED_AT,
        ERR_EXP_BEFORE_IAT,
        ERR_UNKNOWN_FIELD,
        ERR_INVALID_PRESHARED_KEY
}

data class ParsedToken(
    val rawToken: String,
    val classification: TokenClassification,
    val errorCode: TokenErrorCode = TokenErrorCode.ERR_NONE,
    val errorMessage: String? = null,
    val serverPublicKeyHex: String = "",
    val serverDiscoKeyHex: String? = null,
    val derpRegionId: Int? = null,
    val hasEmbeddedRegion: Boolean = false,
    val expiresAtUnixSec: Long? = null
) {
    val isExpired: Boolean
        get() = expiresAtUnixSec != null && (System.currentTimeMillis() / 1000L >= expiresAtUnixSec)

    val isConnectable: Boolean
        get() = (classification == TokenClassification.VALID_OFFICIAL_SHORT ||
                classification == TokenClassification.VALID_OFFICIAL_RESOLVED) && !isExpired

    val expirationFormatted: String?
        get() = expiresAtUnixSec?.let {
            val sdf = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault())
            sdf.format(Date(it * 1000L))
        }

    val serverKeyShort: String
        get() = if (serverPublicKeyHex.length >= 12) {
            "${serverPublicKeyHex.take(6)}...${serverPublicKeyHex.takeLast(4)}"
        } else {
            serverPublicKeyHex
        }

    /**
     * Region IDs refer to the DERP map the engine fetches at connect time; the
     * app has no reliable city names for them, so it shows the ID only.
     */
    val regionDisplayName: String
        get() = when {
            hasEmbeddedRegion -> "内嵌 DERP 中继配置"
            derpRegionId == null -> "默认 DERP 中继"
            else -> "DERP 中继区域 $derpRegionId"
        }

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (javaClass != other?.javaClass) return false
        other as ParsedToken
        return rawToken == other.rawToken &&
                classification == other.classification &&
                serverPublicKeyHex == other.serverPublicKeyHex
    }

    override fun hashCode(): Int {
        return rawToken.hashCode()
    }
}

sealed class TokenValidationState {
    data class Valid(val parsed: ParsedToken) : TokenValidationState()
    data class Expired(val parsed: ParsedToken, val expiredDate: String) : TokenValidationState()
    data class LegacyReissueRequired(val parsed: ParsedToken) : TokenValidationState()
    data class Invalid(val reason: String, val errorCode: TokenErrorCode = TokenErrorCode.ERR_NONE) : TokenValidationState()
    object Empty : TokenValidationState()
}

object TokenParser {

    private const val PREFIX = "tc"
    private const val MAX_TOKEN_STRING_LENGTH = 65536
    private const val MAX_CBOR_PAYLOAD_BYTES = 32768
    private const val MAX_UNIX_TIMESTAMP_SEC = 253_402_300_799L
    private const val PUBLIC_KEY_SIZE_BYTES = 32

    internal val ALLOWED_CANONICAL_FIELDS = setOf("p", "k", "q", "i", "r", "exp", "iat")

    /**
     * Validates a token string and returns structured validation state for UI presentation.
     */
    fun validate(input: String): TokenValidationState {
        if (input.isEmpty()) return TokenValidationState.Empty

        val parsed = parse(input)
        return when (parsed.classification) {
            TokenClassification.VALID_OFFICIAL_SHORT, TokenClassification.VALID_OFFICIAL_RESOLVED -> {
                if (parsed.isExpired) {
                    TokenValidationState.Expired(
                        parsed = parsed,
                        expiredDate = parsed.expirationFormatted ?: "此前"
                    )
                } else {
                    TokenValidationState.Valid(parsed)
                }
            }
            TokenClassification.EXPIRED -> {
                TokenValidationState.Expired(
                    parsed = parsed,
                    expiredDate = parsed.expirationFormatted ?: "此前"
                )
            }
            TokenClassification.LEGACY_REISSUE_REQUIRED -> {
                TokenValidationState.LegacyReissueRequired(parsed)
            }
            TokenClassification.INVALID -> {
                TokenValidationState.Invalid(
                    reason = parsed.errorMessage ?: "连接令牌格式无效",
                    errorCode = parsed.errorCode
                )
            }
        }
    }

    /**
     * Strictly parses and classifies a Tailcat token using upstream Tailcat v0.4.0 as authority.
     * No silent trimming or field rewriting is performed.
     */
    fun parse(input: String): ParsedToken {
        if (input.isEmpty()) {
            return ParsedToken(
                rawToken = input,
                classification = TokenClassification.INVALID,
                errorCode = TokenErrorCode.ERR_TOKEN_LENGTH,
                errorMessage = "连接令牌不能为空"
            )
        }

        if (input.length > MAX_TOKEN_STRING_LENGTH) {
            return ParsedToken(
                rawToken = input,
                classification = TokenClassification.INVALID,
                errorCode = TokenErrorCode.ERR_TOKEN_LENGTH,
                errorMessage = "连接令牌超过最大长度"
            )
        }

        // Reject leading or trailing whitespace (no silent trimming)
        if (input.first() <= ' ' || input.last() <= ' ') {
            return ParsedToken(
                rawToken = input,
                classification = TokenClassification.INVALID,
                errorCode = TokenErrorCode.ERR_WHITESPACE,
                errorMessage = "连接令牌开头和末尾不能包含空白字符"
            )
        }

        // Reject interior whitespace from wrapped copy-paste (no silent stripping).
        // The surrounding check above guarantees the endpoints are clean, so any
        // hit here is interior and previously surfaced as a generic ERR_BASE64_CHAR.
        for (i in input.indices) {
            if (input[i] <= ' ') {
                return ParsedToken(
                    rawToken = input,
                    classification = TokenClassification.INVALID,
                    errorCode = TokenErrorCode.ERR_WHITESPACE,
                    errorMessage = "连接令牌中不能包含空白字符，请移除粘贴时产生的换行或空格"
                )
            }
        }

        // Exact lowercase "tc" prefix required
        if (!input.startsWith(PREFIX)) {
            return ParsedToken(
                rawToken = input,
                classification = TokenClassification.INVALID,
                errorCode = TokenErrorCode.ERR_INVALID_PREFIX,
                errorMessage = "连接令牌必须以小写 tc 开头"
            )
        }

        val b64Payload = input.substring(PREFIX.length)
        if (b64Payload.isEmpty()) {
            return ParsedToken(
                rawToken = input,
                classification = TokenClassification.INVALID,
                errorCode = TokenErrorCode.ERR_TOKEN_LENGTH,
                errorMessage = "连接令牌内容不能为空"
            )
        }

        for (i in b64Payload.indices) {
            val c = b64Payload[i]
            if (c == '=') {
                return ParsedToken(
                    rawToken = input,
                    classification = TokenClassification.INVALID,
                    errorCode = TokenErrorCode.ERR_BASE64_PADDED,
                    errorMessage = "连接令牌不能包含 Base64URL 填充字符 ="
                )
            }
            val valid = (c in 'A'..'Z') || (c in 'a'..'z') || (c in '0'..'9') || c == '-' || c == '_'
            if (!valid) {
                return ParsedToken(
                    rawToken = input,
                    classification = TokenClassification.INVALID,
                    errorCode = TokenErrorCode.ERR_BASE64_CHAR,
                    errorMessage = "连接令牌包含无效的 Base64URL 字符 '$c'"
                )
            }
        }

        if (b64Payload.length % 4 == 1) {
            return ParsedToken(
                rawToken = input,
                classification = TokenClassification.INVALID,
                errorCode = TokenErrorCode.ERR_BASE64_DECODE,
                errorMessage = "连接令牌的 Base64URL 长度无效"
            )
        }

        val cborBytes = try {
            val padded = when (b64Payload.length % 4) {
                2 -> "$b64Payload=="
                3 -> "$b64Payload="
                else -> b64Payload
            }
            Base64.getUrlDecoder().decode(padded)
        } catch (e: Exception) {
            return ParsedToken(
                rawToken = input,
                classification = TokenClassification.INVALID,
                errorCode = TokenErrorCode.ERR_BASE64_DECODE,
                errorMessage = "Base64 解码失败：${e.message}"
            )
        }

        if (cborBytes.size > MAX_CBOR_PAYLOAD_BYTES) {
            return ParsedToken(
                rawToken = input,
                classification = TokenClassification.INVALID,
                errorCode = TokenErrorCode.ERR_CBOR_TOO_LARGE,
                errorMessage = "CBOR 内容超过最大长度"
            )
        }

        val reader = StrictCborReader(cborBytes)
        val rawMap = try {
            reader.readTopLevelTokenMap()
        } catch (e: StrictCborException) {
            return ParsedToken(
                rawToken = input,
                classification = TokenClassification.INVALID,
                errorCode = e.code,
                errorMessage = e.message
            )
        } catch (e: Exception) {
            return ParsedToken(
                rawToken = input,
                classification = TokenClassification.INVALID,
                errorCode = TokenErrorCode.ERR_CBOR_MALFORMED,
                errorMessage = e.message ?: "CBOR 格式无效"
            )
        }

        var pubKeyBytes: ByteArray? = null
        var discoKeyBytes: ByteArray? = null
        var regionIdNum: Long = 0
        var hasExplicitRegionID = false
        var hasNumericR = false
        var hasStructuredR = false
        var structuredRegions: List<*>? = null
        var structuredRegionFirstId = 0
        var expSec: Long? = null
        var iatSec: Long? = null

        for ((k, v) in rawMap) {
            if (!ALLOWED_CANONICAL_FIELDS.contains(k)) {
                return ParsedToken(
                    rawToken = input,
                    classification = TokenClassification.INVALID,
                    errorCode = TokenErrorCode.ERR_UNKNOWN_FIELD,
                    errorMessage = "连接令牌包含未知字段 $k"
                )
            }

            when (k) {
                "p" -> {
                    if (v !is ByteArray || v.size != PUBLIC_KEY_SIZE_BYTES) {
                        return ParsedToken(
                            rawToken = input,
                            classification = TokenClassification.INVALID,
                            errorCode = TokenErrorCode.ERR_INVALID_NODE_KEY,
                            errorMessage = "节点公钥 p 必须为 $PUBLIC_KEY_SIZE_BYTES 字节"
                        )
                    }
                    if (v.all { it == 0.toByte() }) {
                        return ParsedToken(
                            rawToken = input,
                            classification = TokenClassification.INVALID,
                            errorCode = TokenErrorCode.ERR_INVALID_NODE_KEY,
                            errorMessage = "节点公钥不能全部为零"
                        )
                    }
                    pubKeyBytes = v
                }
                "k" -> {
                    if (v !is ByteArray || v.size != PUBLIC_KEY_SIZE_BYTES) {
                        return ParsedToken(
                            rawToken = input,
                            classification = TokenClassification.INVALID,
                            errorCode = TokenErrorCode.ERR_INVALID_DISCO_KEY,
                            errorMessage = "disco 公钥 k 必须为 $PUBLIC_KEY_SIZE_BYTES 字节"
                        )
                    }
                    if (v.all { it == 0.toByte() }) {
                        return ParsedToken(
                            rawToken = input,
                            classification = TokenClassification.INVALID,
                            errorCode = TokenErrorCode.ERR_INVALID_DISCO_KEY,
                            errorMessage = "disco 公钥不能全部为零"
                        )
                    }
                    discoKeyBytes = v
                }
                "q" -> {
                    if (v !is ByteArray || v.size != PUBLIC_KEY_SIZE_BYTES) {
                        return ParsedToken(
                            rawToken = input,
                            classification = TokenClassification.INVALID,
                            errorCode = TokenErrorCode.ERR_INVALID_PRESHARED_KEY,
                            errorMessage = "预共享密钥 q 必须为 $PUBLIC_KEY_SIZE_BYTES 字节"
                        )
                    }
                    if (v.all { it == 0.toByte() }) {
                        return ParsedToken(
                            rawToken = input,
                            classification = TokenClassification.INVALID,
                            errorCode = TokenErrorCode.ERR_INVALID_PRESHARED_KEY,
                            errorMessage = "预共享密钥不能全部为零"
                        )
                    }
                }
                "i" -> {
                    val num = when (v) {
                        is Long -> v
                        is Int -> v.toLong()
                        else -> return ParsedToken(
                            rawToken = input,
                            classification = TokenClassification.INVALID,
                            errorCode = TokenErrorCode.ERR_INVALID_REGION_ID,
                            errorMessage = "中继区域 ID i 必须为正整数"
                        )
                    }
                    if (num !in 1..65535) {
                        return ParsedToken(
                            rawToken = input,
                            classification = TokenClassification.INVALID,
                            errorCode = TokenErrorCode.ERR_INVALID_REGION_ID,
                            errorMessage = "中继区域 ID i 必须在 1 到 65535 之间"
                        )
                    }
                    regionIdNum = num
                    hasExplicitRegionID = true
                }
                "r" -> {
                    when (v) {
                        is Long, is Int, is ULong -> {
                            // ULong is used only for CBOR integers above Long.MAX_VALUE.
                            val num = when (v) {
                                is Long -> v
                                is Int -> v.toLong()
                                else -> 0L
                            }
                            if (num !in 1..65535) {
                                return ParsedToken(
                                    rawToken = input,
                                    classification = TokenClassification.INVALID,
                                    errorCode = TokenErrorCode.ERR_INVALID_REGION_ID,
                                    errorMessage = "旧格式中继区域 r 的数值超出范围"
                                )
                            }
                            regionIdNum = num
                            hasNumericR = true
                        }
                        is List<*> -> {
                            if (v.isEmpty()) {
                                return ParsedToken(
                                    rawToken = input,
                                    classification = TokenClassification.INVALID,
                                    errorCode = TokenErrorCode.ERR_INVALID_STRUCTURED_REGION,
                                    errorMessage = "内嵌中继区域列表 r 不能为空"
                                )
                            }
                            try {
                                structuredRegionFirstId = parseStructuredRegions(v)
                                structuredRegions = v
                                hasStructuredR = true
                            } catch (e: Exception) {
                                return ParsedToken(
                                    rawToken = input,
                                    classification = TokenClassification.INVALID,
                                    errorCode = TokenErrorCode.ERR_INVALID_STRUCTURED_REGION,
                                    errorMessage = e.message ?: "中继区域配置格式无效"
                                )
                            }
                        }
                        else -> {
                            return ParsedToken(
                                rawToken = input,
                                classification = TokenClassification.INVALID,
                                errorCode = TokenErrorCode.ERR_INVALID_REGION_TYPE,
                                errorMessage = "中继区域 r 必须为整数（旧格式）或 DERP 区域列表"
                            )
                        }
                    }
                }
                "exp" -> {
                    val num = when (v) {
                        is Long -> v
                        is Int -> v.toLong()
                        else -> return ParsedToken(
                            rawToken = input,
                            classification = TokenClassification.INVALID,
                            errorCode = TokenErrorCode.ERR_INVALID_EXPIRATION,
                            errorMessage = "到期时间戳必须为整数"
                        )
                    }
                    if (num !in 1..MAX_UNIX_TIMESTAMP_SEC) {
                        return ParsedToken(
                            rawToken = input,
                            classification = TokenClassification.INVALID,
                            errorCode = TokenErrorCode.ERR_INVALID_EXPIRATION,
                            errorMessage = "到期时间戳超出范围"
                        )
                    }
                    expSec = num
                }
                "iat" -> {
                    val num = when (v) {
                        is Long -> v
                        is Int -> v.toLong()
                        else -> return ParsedToken(
                            rawToken = input,
                            classification = TokenClassification.INVALID,
                            errorCode = TokenErrorCode.ERR_INVALID_ISSUED_AT,
                            errorMessage = "签发时间戳必须为整数"
                        )
                    }
                    if (num !in 1..MAX_UNIX_TIMESTAMP_SEC) {
                        return ParsedToken(
                            rawToken = input,
                            classification = TokenClassification.INVALID,
                            errorCode = TokenErrorCode.ERR_INVALID_ISSUED_AT,
                            errorMessage = "签发时间戳超出范围"
                        )
                    }
                    iatSec = num
                }
            }
        }

        if (pubKeyBytes == null) {
            return ParsedToken(
                rawToken = input,
                classification = TokenClassification.INVALID,
                errorCode = TokenErrorCode.ERR_MISSING_NODE_KEY,
                errorMessage = "缺少节点公钥 p"
            )
        }

        if (expSec != null && iatSec != null && expSec < iatSec) {
            return ParsedToken(
                rawToken = input,
                classification = TokenClassification.INVALID,
                errorCode = TokenErrorCode.ERR_EXP_BEFORE_IAT,
                errorMessage = "到期时间不能早于签发时间"
            )
        }

        // Reject synthetic disco key where k == p
        if (discoKeyBytes != null && discoKeyBytes.contentEquals(pubKeyBytes)) {
            return ParsedToken(
                rawToken = input,
                classification = TokenClassification.INVALID,
                errorCode = TokenErrorCode.ERR_SYNTHETIC_DISCO_KEY,
                errorMessage = "disco 密钥不能与节点公钥相同"
            )
        }

        val effectiveRegionId = if (regionIdNum != 0L) {
            regionIdNum.toInt()
        } else if (hasStructuredR) {
            structuredRegionFirstId
        } else {
            null
        }

        val hexPubKey = pubKeyBytes.joinToString("") { "%02x".format(it) }
        val hexDiscoKey = discoKeyBytes?.joinToString("") { "%02x".format(it) }

        val candidate = ParsedToken(
            rawToken = input,
            classification = TokenClassification.VALID_OFFICIAL_SHORT,
            errorCode = TokenErrorCode.ERR_NONE,
            errorMessage = null,
            serverPublicKeyHex = hexPubKey,
            serverDiscoKeyHex = hexDiscoKey,
            derpRegionId = effectiveRegionId,
            hasEmbeddedRegion = hasStructuredR,
            expiresAtUnixSec = expSec
        )

        // 1. Check expiration
        if (candidate.isExpired) {
            return candidate.copy(
                classification = TokenClassification.EXPIRED,
                errorMessage = "连接令牌已过期"
            )
        }

        // 2. Check legacy numeric-r token schema
        if (hasNumericR) {
            if (discoKeyBytes != null) {
                return candidate.copy(
                    classification = TokenClassification.INVALID,
                    errorCode = TokenErrorCode.ERR_INVALID_REGION_TYPE,
                    errorMessage = "包含 disco 密钥的令牌必须使用 i 或结构化 r，不能使用数字 r"
                )
            }
            return candidate.copy(
                classification = TokenClassification.LEGACY_REISSUE_REQUIRED,
                errorMessage = "旧格式数字 r 令牌缺少独立的 disco 密钥，请重新签发"
            )
        }

        // 3. Official token requirements: must have separate disco key 'k'
        if (discoKeyBytes == null) {
            return candidate.copy(
                classification = TokenClassification.INVALID,
                errorCode = TokenErrorCode.ERR_MISSING_DISCO_KEY,
                errorMessage = "连接令牌缺少必要的 disco 密钥 k"
            )
        }

        // 4. Region presence check
        if (!hasExplicitRegionID && !hasStructuredR) {
            return candidate.copy(
                classification = TokenClassification.INVALID,
                errorCode = TokenErrorCode.ERR_MISSING_REGION,
                errorMessage = "缺少中继区域配置，需要提供 i 或有效的 r"
            )
        }

        // 5. Official short vs resolved classification
        val finalClassification = if (hasStructuredR) {
            TokenClassification.VALID_OFFICIAL_RESOLVED
        } else {
            TokenClassification.VALID_OFFICIAL_SHORT
        }

        // Native checks these wire types with upstream ParseAddr after the
        // semantic checks above. Keep its error code and validation order.
        if (structuredRegions != null && !hasValidStructuredWireTypes(structuredRegions)) {
            return candidate.copy(
                classification = TokenClassification.INVALID,
                errorCode = TokenErrorCode.ERR_CBOR_MALFORMED,
                errorMessage = "内嵌 DERP 字段的协议类型无效"
            )
        }

        return candidate.copy(classification = finalClassification)
    }

    private val allowedEmbeddedRegionFields = setOf("i", "c", "m", "N")
    private val allowedEmbeddedNodeFields = setOf("n", "i", "h", "t", "4", "6", "s", "d")

    private fun parseStructuredRegions(regionsList: List<*>): Int {
        var firstId = 1
        for (ri in regionsList.indices) {
            val item = regionsList[ri]
            if (item !is Map<*, *>) {
                throw IllegalArgumentException("内嵌中继区域必须为映射")
            }
            for (key in item.keys) {
                val name = key as? String
                    ?: throw IllegalArgumentException("内嵌中继区域包含未知字段")
                if (name !in allowedEmbeddedRegionFields) {
                    throw IllegalArgumentException("内嵌中继区域包含未知字段 $name")
                }
            }
            val idVal = item["i"]
            // Compare as Long before narrowing: `Long.toInt()` truncates, so a
            // region ID of 4294967297 would otherwise become 1 and pass the
            // range check that Go applies to the full value.
            val rIdLong = if (!item.containsKey("i")) {
                (ri + 1).toLong()
            } else when (idVal) {
                is Long -> idVal
                is Int -> idVal.toLong()
                else -> throw IllegalArgumentException("内嵌中继区域 ID 无效")
            }
            if (rIdLong !in 1L..65535L) {
                throw IllegalArgumentException("内嵌中继区域 ID 无效：$rIdLong")
            }
            val rId = rIdLong.toInt()
            if (ri == 0) {
                firstId = rId
            }
            val nodesVal = item["N"]
            if (nodesVal is List<*>) {
                if (nodesVal.isEmpty()) {
                    throw IllegalArgumentException("内嵌中继区域的节点列表为空")
                }
                for (nItem in nodesVal) {
                    if (nItem !is Map<*, *>) {
                        throw IllegalArgumentException("内嵌 DERP 节点必须为映射")
                    }
                    if (nItem.containsKey("x")) {
                        throw IllegalArgumentException("内嵌 DERP 节点不能开启 InsecureForTests")
                    }
                    for (key in nItem.keys) {
                        val name = key as? String
                            ?: throw IllegalArgumentException("内嵌 DERP 节点包含未知字段")
                        if (name !in allowedEmbeddedNodeFields) {
                            throw IllegalArgumentException("内嵌 DERP 节点包含未知字段 $name")
                        }
                    }
                    val host = nItem["h"] as? String
                    if (host.isNullOrEmpty()) {
                        throw IllegalArgumentException("内嵌 DERP 节点缺少主机名 h")
                    }
                    rejectUnsafeDerpEndpoint("hostname", host)
                    val ipv4 = nItem["4"] as? String
                    if (!ipv4.isNullOrEmpty()) {
                        rejectUnsafeDerpEndpoint("IPv4", ipv4)
                    }
                    val ipv6 = nItem["6"] as? String
                    if (!ipv6.isNullOrEmpty()) {
                        rejectUnsafeDerpEndpoint("IPv6", ipv6)
                    }
                }
            }
        }
        return firstId
    }

    private fun hasValidStructuredWireTypes(regions: List<*>): Boolean {
        // Match third_party/tailcat/wire.go: null leaves optional fields at
        // their zero value, strings require CBOR text, and integers are signed
        // 64-bit values. Node IDs and ports have no additional upstream range
        // restriction; the containing region ID is checked separately.
        for (region in regions) {
            val fields = region as Map<*, *>
            if (listOf("c", "m").any { fields[it] != null && fields[it] !is String }) return false
            val nodes = fields["N"] ?: continue
            if (nodes !is List<*>) return false
            for (node in nodes) {
                val nodeFields = node as Map<*, *>
                if (listOf("n", "h", "t", "4", "6").any {
                        nodeFields[it] != null && nodeFields[it] !is String
                    }) return false
                if (listOf("i", "s", "d").any {
                        nodeFields[it] != null && nodeFields[it] !is Long && nodeFields[it] !is Int
                    }) return false
            }
        }
        return true
    }

    private fun rejectUnsafeDerpEndpoint(label: String, value: String) {
        if (value.isEmpty()) return
        if (value == "none") {
            if (label == "IPv4" || label == "IPv6") return
            throw IllegalArgumentException("内嵌 DERP 的 $label 不能为 $value")
        }
        val lower = value.lowercase().trimEnd('.')
        if (lower == "localhost" || lower.endsWith(".localhost") || lower == "ip6-localhost" ||
            lower == "metadata.google.internal" || lower == "metadata.internal"
        ) {
            throw IllegalArgumentException("内嵌 DERP 的 $label 是回环主机名")
        }
        val ip = literalIp(value)
        if (ip == null) {
            if (value.contains(':')) {
                throw IllegalArgumentException("内嵌 DERP 的 $label 含冒号，但不是有效 IP 地址")
            }
            if (hostnameHasEmbeddedIp(value)) {
                throw IllegalArgumentException("内嵌 DERP 的 $label 嵌入了 IP 地址")
            }
            return
        }
        rejectUnsafeDerpIp(label, ip)
    }

    private fun rejectUnsafeDerpIp(label: String, ip: InetAddress) {
        if (ip.isLoopbackAddress) {
            throw IllegalArgumentException("内嵌 DERP 的 $label 是回环地址")
        }
        if (ip.isAnyLocalAddress) {
            throw IllegalArgumentException("内嵌 DERP 的 $label 是未指定地址")
        }
        if (ip.isLinkLocalAddress) {
            throw IllegalArgumentException("内嵌 DERP 的 $label 是链路本地地址")
        }
        if (ip.isMulticastAddress) {
            throw IllegalArgumentException("内嵌 DERP 的 $label 是组播地址")
        }
        if (ip is Inet6Address) {
            val raw = ip.address
            if (raw.size == 16) {
                // Deprecated IPv4-compatible IPv6 ::/96
                if ((0 until 12).all { raw[it] == 0.toByte() }) {
                    throw IllegalArgumentException("内嵌 DERP 的 $label 使用了已弃用的 IPv4 兼容 IPv6 地址")
                }
                // RFC 8215 local-use NAT64 64:ff9b:1::/48
                if (raw[0] == 0x00.toByte() && raw[1] == 0x64.toByte() &&
                    raw[2] == 0xff.toByte() && raw[3] == 0x9b.toByte() &&
                    raw[4] == 0x00.toByte() && raw[5] == 0x01.toByte()
                ) {
                    throw IllegalArgumentException("内嵌 DERP 的 $label 使用了本地 NAT64 地址")
                }
                // Well-known NAT64 64:ff9b::/96: validate the embedded IPv4 address
                if (raw[0] == 0x00.toByte() && raw[1] == 0x64.toByte() &&
                    raw[2] == 0xff.toByte() && raw[3] == 0x9b.toByte() &&
                    (4 until 12).all { raw[it] == 0.toByte() }
                ) {
                    val v4 = InetAddress.getByAddress(raw.copyOfRange(12, 16))
                    rejectUnsafeDerpIp(label, v4)
                }
            }
        }
    }

    private fun hostnameHasEmbeddedIp(value: String): Boolean {
        val host = value.substringBefore('%').lowercase()
        val labels = host.split('.')
        if (labels.size < 4) return false
        for (i in 0..labels.size - 4) {
            val candidate = labels.subList(i, i + 4).joinToString(".")
            if (literalIpv4(candidate) != null) return true
        }
        return false
    }

    private fun literalIpv4(value: String): InetAddress? {
        val parts = value.split('.')
        if (parts.size != 4) return null
        val bytes = ByteArray(4)
        for (i in 0 until 4) {
            val part = parts[i]
            if (part.isEmpty() || part.length > 3 || !part.all { it.isDigit() }) return null
            // Match Go netip.ParseAddr and DnsValidator: leading zeroes are
            // rejected so 01.02.03.04 cannot slip through token validation.
            if (part.length > 1 && part.startsWith("0")) return null
            val n = part.toIntOrNull() ?: return null
            if (n !in 0..255) return null
            bytes[i] = n.toByte()
        }
        return InetAddress.getByAddress(bytes)
    }

    private fun literalIp(value: String): InetAddress? {
        if (value.contains(':')) {
            if (value.contains('%')) {
                val zone = value.substringAfter('%')
                if (zone.isEmpty()) return null
            }
            val host = value.substringBefore('%')
            if (!host.all { it.isDigit() || it in 'a'..'f' || it in 'A'..'F' || it == ':' || it == '.' }) {
                return null
            }
            if (host.contains('.')) {
                val tail = host.substringAfterLast(':')
                if (literalIpv4(tail) == null) return null
            }
            return runCatching {
                // Java collapses IPv4-mapped IPv6 (::ffff:127.0.0.1) to an
                // Inet4Address. Keep it: Go's netip applies loopback and
                // link-local checks to the unmapped IPv4 address, and the
                // previous `is Inet6Address` guard let mapped loopback and
                // link-local values through as if they were hostnames.
                InetAddress.getByName(host)
            }.getOrNull()
        }
        return literalIpv4(value)
    }
}

class StrictCborException(val code: TokenErrorCode, override val message: String) : Exception(message)

class StrictCborReader(private val data: ByteArray) {
    private var off = 0

    private fun remaining(): Int = data.size - off

    private fun readByte(): Int {
        if (off >= data.size) throw StrictCborException(TokenErrorCode.ERR_CBOR_MALFORMED, "数据意外结束")
        return data[off++].toInt() and 0xff
    }

    private fun readBytes(n: Int): ByteArray {
        if (n < 0 || remaining() < n) throw StrictCborException(TokenErrorCode.ERR_CBOR_MALFORMED, "数据意外结束")
        val res = data.copyOfRange(off, off + n)
        off += n
        return res
    }

    private fun readLength(info: Int): Long {
        return when {
            info < 24 -> info.toLong()
            info == 24 -> readByte().toLong()
            info == 25 -> {
                val b = readBytes(2)
                ((b[0].toInt() and 0xff shl 8) or (b[1].toInt() and 0xff)).toLong()
            }
            info == 26 -> {
                val b = readBytes(4)
                ByteBuffer.wrap(b).order(ByteOrder.BIG_ENDIAN).int.toLong() and 0xffffffffL
            }
            info == 27 -> {
                val b = readBytes(8)
                val v = ByteBuffer.wrap(b).order(ByteOrder.BIG_ENDIAN).long
                if (v < 0) throw StrictCborException(TokenErrorCode.ERR_CBOR_MALFORMED, "长度超出范围")
                v
            }
            info == 31 -> throw StrictCborException(TokenErrorCode.ERR_CBOR_MALFORMED, "不允许不定长 CBOR")
            else -> throw StrictCborException(TokenErrorCode.ERR_CBOR_MALFORMED, "使用了保留长度标识 $info")
        }
    }

    fun readTopLevelTokenMap(): Map<String, Any?> {
        val first = readByte()
        val major = first shr 5
        val info = first and 0x1f

        if (major != 5) {
            throw StrictCborException(TokenErrorCode.ERR_NOT_MAP, "顶层 CBOR 必须为映射（类型 5），实际为 $major")
        }
        if (info == 31) {
            throw StrictCborException(TokenErrorCode.ERR_CBOR_MALFORMED, "不允许不定长映射")
        }

        val numPairs = readLength(info)
        if (numPairs > 32) {
            throw StrictCborException(TokenErrorCode.ERR_CBOR_MALFORMED, "映射条目过多")
        }

        val result = mutableMapOf<String, Any?>()
        val seenExactKeys = mutableSetOf<String>()

        for (i in 0 until numPairs) {
            val kHdr = readByte()
            val kMajor = kHdr shr 5
            val kInfo = kHdr and 0x1f
            if (kMajor != 3) {
                throw StrictCborException(TokenErrorCode.ERR_CBOR_MALFORMED, "映射键必须为文本字符串")
            }
            val kLen = readLength(kInfo)
            if (kLen > 128) throw StrictCborException(TokenErrorCode.ERR_CBOR_MALFORMED, "映射键长度超出限制")
            val kStr = String(readBytes(kLen.toInt()), Charsets.UTF_8)

            if (seenExactKeys.contains(kStr)) {
                throw StrictCborException(TokenErrorCode.ERR_DUPLICATE_KEY, "映射键重复：$kStr")
            }
            seenExactKeys.add(kStr)

            // Same order as Go's parseStrictTokenMap: an unknown field is
            // reported before its value is decoded. (A key with invalid UTF-8
            // decodes with U+FFFD and is unknown, as it is in Go.)
            if (!TokenParser.ALLOWED_CANONICAL_FIELDS.contains(kStr)) {
                throw StrictCborException(TokenErrorCode.ERR_UNKNOWN_FIELD, "连接令牌字段未知或使用了别名：$kStr")
            }

            val v = readStrictValue(0)
            result[kStr] = v
        }

        if (remaining() > 0) {
            throw StrictCborException(TokenErrorCode.ERR_TRAILING_DATA, "CBOR 映射后多出 ${remaining()} 字节")
        }

        return result
    }

    /**
     * RFC 8949 text strings are UTF-8. String(bytes, UTF_8) would silently
     * substitute U+FFFD, so a token Go rejects could be accepted here.
     */
    private fun decodeUtf8Strict(bytes: ByteArray, what: String): String =
        try {
            Charsets.UTF_8.newDecoder()
                .onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT)
                .decode(ByteBuffer.wrap(bytes))
                .toString()
        } catch (e: CharacterCodingException) {
            throw StrictCborException(TokenErrorCode.ERR_CBOR_MALFORMED, "$what 不是有效 UTF-8")
        }

    private fun readStrictValue(depth: Int): Any? {
        if (depth > 16) throw StrictCborException(TokenErrorCode.ERR_CBOR_MALFORMED, "嵌套层数超出限制")

        val hdr = readByte()
        val major = hdr shr 5
        val info = hdr and 0x1f

        if (info == 31) throw StrictCborException(TokenErrorCode.ERR_CBOR_MALFORMED, "不允许不定长条目")

        return when (major) {
            0 -> {
                if (info == 27) {
                    val bits = ByteBuffer.wrap(readBytes(8)).order(ByteOrder.BIG_ENDIAN).long
                    // Go retains uint64 values until field validation. Do not
                    // turn a field-range error into a malformed-CBOR error.
                    if (bits < 0) bits.toULong() else bits
                } else {
                    readLength(info)
                }
            }
            1 -> {
                val v = readLength(info)
                -1 - v
            }
            2 -> {
                val len = readLength(info)
                if (len > 65536) throw StrictCborException(TokenErrorCode.ERR_CBOR_MALFORMED, "字节字符串过长")
                readBytes(len.toInt())
            }
            3 -> {
                val len = readLength(info)
                if (len > 65536) throw StrictCborException(TokenErrorCode.ERR_CBOR_MALFORMED, "文本字符串过长")
                decodeUtf8Strict(readBytes(len.toInt()), "CBOR text string")
            }
            4 -> {
                val numItems = readLength(info)
                if (numItems > 256) throw StrictCborException(TokenErrorCode.ERR_CBOR_MALFORMED, "列表过大")
                val list = ArrayList<Any?>(numItems.toInt())
                for (i in 0 until numItems) {
                    list.add(readStrictValue(depth + 1))
                }
                list
            }
            5 -> {
                val numPairs = readLength(info)
                if (numPairs > 256) throw StrictCborException(TokenErrorCode.ERR_CBOR_MALFORMED, "嵌套映射过大")
                val map = mutableMapOf<String, Any?>()
                val seen = mutableSetOf<String>()
                for (i in 0 until numPairs) {
                    val kHdr = readByte()
                    val kMajor = kHdr shr 5
                    val kInfo = kHdr and 0x1f
                    if (kMajor != 3) throw StrictCborException(TokenErrorCode.ERR_CBOR_MALFORMED, "嵌套映射键必须为文本字符串")
                    val kLen = readLength(kInfo)
                    if (kLen > remaining().toLong()) throw StrictCborException(TokenErrorCode.ERR_CBOR_MALFORMED, "嵌套映射键长度超过 CBOR 剩余字节数")
                    val kStr = decodeUtf8Strict(readBytes(kLen.toInt()), "nested map key")
                    // Go reports nested duplicates as malformed CBOR (only
                    // top-level duplicates have their own code); match it.
                    if (seen.contains(kStr)) throw StrictCborException(TokenErrorCode.ERR_CBOR_MALFORMED, "嵌套映射键重复：$kStr")
                    seen.add(kStr)
                    map[kStr] = readStrictValue(depth + 1)
                }
                map
            }
            7 -> {
                when (info) {
                    20 -> false
                    21 -> true
                    22 -> null
                    25, 26, 27 -> throw StrictCborException(TokenErrorCode.ERR_CBOR_MALFORMED, "不允许浮点数")
                    else -> throw StrictCborException(TokenErrorCode.ERR_CBOR_MALFORMED, "不支持的简单值：$info")
                }
            }
            else -> throw StrictCborException(TokenErrorCode.ERR_CBOR_MALFORMED, "不支持的主类型：$major")
        }
    }
}
