package com.tailcat.vpn.service

import com.tailcat.golib.engine.Engine
import org.json.JSONObject

/**
 * gomobile implementation of [NativeExitNode]. Thin on purpose: it turns Go's
 * checked exceptions into IllegalStateException with the Go message, and
 * nothing here logs the token or device keys.
 */
class TunnelExitNode : NativeExitNode {

    override val availability: EngineAvailability by lazy { inspectAvailability() }

    override fun start(config: ExitNodeConfig): String {
        check(availability.isAvailable) { availability.message }
        return call("startExitNode") { Engine.startExitNode(configJson(config)) }
            ?.takeIf { it.isNotBlank() }
            ?: error("共享引擎未返回连接码")
    }

    override fun statsJson(): String =
        call("exitNodeStatsJSON") { Engine.exitNodeStatsJSON() } ?: error("共享引擎未返回状态")

    override fun approve(deviceKey: String) = call("exitNodeApprove") { Engine.exitNodeApprove(deviceKey) }

    override fun deny(deviceKey: String) = call("exitNodeDeny") { Engine.exitNodeDeny(deviceKey) }

    override fun revoke(deviceKey: String): Boolean = call("exitNodeRevoke") { Engine.exitNodeRevoke(deviceKey) }

    override fun stop() {
        if (!availability.isAvailable) return
        call("stopExitNode") { Engine.stopExitNode() }
    }

    private fun inspectAvailability(): EngineAvailability {
        if (runCatching { Engine.touch() }.isFailure) {
            return EngineAvailability(false, "此版本未安装原生引擎")
        }
        // A side-effect-free probe: an AAR without the exports throws a
        // LinkageError; one that has them answers (here, with "never started").
        return try {
            Engine.exitNodeStatsJSON()
            EngineAvailability(true, "共享引擎已就绪")
        } catch (_: LinkageError) {
            EngineAvailability(false, "此版本的原生引擎不支持共享网络")
        } catch (_: Exception) {
            EngineAvailability(true, "共享引擎已就绪")
        }
    }

    private inline fun <T> call(name: String, block: () -> T): T = try {
        block()
    } catch (error: LinkageError) {
        throw IllegalStateException("原生引擎缺少 $name", error)
    } catch (error: Exception) {
        throw IllegalStateException(error.message ?: "共享引擎操作失败", error)
    }

    companion object {
        /** The JSON the native `startExitNode` expects; unknown fields are rejected there. */
        fun configJson(config: ExitNodeConfig): String = JSONObject()
            .apply {
                val ttl = config.ttlSeconds
                if (ttl == null) put("noExpiry", true) else put("ttlSeconds", ttl)
            }
            .put(
                "admission",
                when (config.admission) {
                    ExitNodeAdmission.APPROVAL -> "approval"
                    ExitNodeAdmission.OPEN -> "open"
                }
            )
            .apply {
                config.relay?.let { relay ->
                    put(
                        "relay",
                        JSONObject()
                            .put("hostname", relay.host)
                            .put("derpPort", relay.derpPort)
                            .put("stunPort", relay.stunPort)
                    )
                }
            }
            .toString()
    }
}
