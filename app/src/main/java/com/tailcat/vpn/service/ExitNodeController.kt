package com.tailcat.vpn.service

import com.tailcat.vpn.core.exitnode.ExitNodeStats
import com.tailcat.vpn.core.model.TunnelState
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

enum class ExitNodeEnd { STOPPED, EXPIRED, FAILED }

sealed interface ExitNodeUiState {
    /** Nothing shared. */
    data object Idle : ExitNodeUiState

    data object Starting : ExitNodeUiState

    /** [token] is a credential held in memory only; it is never persisted or logged. */
    data class Sharing(val token: String, val stats: ExitNodeStats) : ExitNodeUiState

    data class Ended(val reason: ExitNodeEnd, val message: String) : ExitNodeUiState
}

/**
 * Lifecycle and policy for sharing this phone as an exit gateway.
 *
 * It owns nothing of the client tunnel. The only coupling is the interlock:
 * the two roles never run together, because with the client tunnel up the
 * node's own outbound dials would be captured by the VPN and loop back into
 * the phone. The interlock is a refusal on both sides ([start] here,
 * [startBlockReason] consulted by TunnelController), and [refresh] ends a
 * session if a race ever lets both run.
 *
 * Methods block on the native engine and must run off the main thread, except
 * [state] reads. There is no coroutine in here on purpose: callers drive
 * [refresh] on their own schedule, which also makes this testable directly.
 */
class ExitNodeController(
    private val engine: NativeExitNode,
    private val tunnelState: () -> TunnelState,
    private val nowSec: () -> Long = { System.currentTimeMillis() / 1000 },
    private val monoSec: () -> Long = { System.nanoTime() / 1_000_000_000L },
    private val interlockLock: Any = Any()
) {
    private val lock = Any()
    private var generation = 0L
    private var statsFailures = 0
    private var activeTtlSeconds: Long? = null
    private var startedMonoSec: Long = 0L

    private val _state = MutableStateFlow<ExitNodeUiState>(ExitNodeUiState.Idle)
    val state: StateFlow<ExitNodeUiState> = _state.asStateFlow()

    val availability: EngineAvailability get() = engine.availability

    /** True from the moment a start is accepted until the session ends. */
    val isActive: Boolean
        get() = _state.value.let { it is ExitNodeUiState.Starting || it is ExitNodeUiState.Sharing }

    /** For the client side of the interlock: why the VPN must not start now, or null. */
    fun startBlockReason(): String? =
        if (isActive) "请先停止共享再连接 VPN。共享网络和 VPN 不能同时运行。" else null

    /**
     * Starts a session. Returns a user-facing refusal, or null once sharing is
     * live. The token is then in [state].
     */
    fun start(config: ExitNodeConfig): String? {
        val gen: Long
        synchronized(interlockLock) {
            synchronized(lock) {
                if (!engine.availability.isAvailable) return engine.availability.message
                if (isActive) return "网络共享已在运行。"
                // Order matters: claiming the slot first means a VPN start that
                // checks startBlockReason() after this point is refused.
                if (tunnelState() != TunnelState.DISCONNECTED) {
                    return "请先断开 VPN。共享网络和 VPN 不能同时运行。"
                }
                gen = ++generation
                statsFailures = 0
                activeTtlSeconds = config.ttlSeconds
                startedMonoSec = monoSec()
                _state.value = ExitNodeUiState.Starting
            }
        }

        val token: String
        val stats: ExitNodeStats
        try {
            token = engine.start(config)
            stats = ExitNodeStats.parse(engine.statsJson())
        } catch (e: Exception) {
            val message = e.message?.takeIf { it.isNotBlank() } ?: "无法启动网络共享。"
            val shouldStop = synchronized(lock) {
                if (generation == gen) {
                    _state.value = ExitNodeUiState.Ended(ExitNodeEnd.FAILED, message)
                    true
                } else {
                    false
                }
            }
            if (shouldStop) runCatching { engine.stop() }
            return message
        }

        synchronized(lock) {
            if (generation != gen) {
                // Stopped while starting: discard the session we just built.
                runCatching { engine.stop() }
                return "网络共享已取消。"
            }
            _state.value = ExitNodeUiState.Sharing(token, stats)
        }
        return null
    }

    /** Polls the engine once. Called about once a second while sharing. */
    fun refresh() {
        val current = _state.value as? ExitNodeUiState.Sharing ?: return
        val stats = try {
            ExitNodeStats.parse(engine.statsJson())
        } catch (_: Exception) {
            // Never show stale numbers as live: after a few misses, say so.
            val failures = synchronized(lock) { ++statsFailures }
            if (failures >= MAX_STATS_FAILURES) {
                end(current, ExitNodeEnd.FAILED, "无法联系共享引擎，已停止共享。")
            }
            return
        }
        synchronized(lock) { statsFailures = 0 }

        val ttl = synchronized(lock) { activeTtlSeconds }
        val startMono = synchronized(lock) { startedMonoSec }
        when {
            tunnelState() != TunnelState.DISCONNECTED ->
                end(current, ExitNodeEnd.STOPPED, "VPN 已连接，因此已停止共享。")
            stats.isExpired || (ttl != null && monoSec() - startMono >= ttl) ->
                end(current, ExitNodeEnd.EXPIRED, "共享已到期，连接码已失效。")
            !stats.isRunning ->
                end(current, ExitNodeEnd.STOPPED, "共享已停止。")
            else -> synchronized(lock) {
                // Only publish for the session we polled.
                if (_state.value === current) _state.value = current.copy(stats = stats)
            }
        }
    }

    /** Ends the session and discards its keys. Safe to call in any state. */
    fun stop() {
        val wasActive: Boolean
        synchronized(lock) {
            wasActive = isActive
            generation++
            if (wasActive) _state.value = ExitNodeUiState.Ended(ExitNodeEnd.STOPPED, "共享已停止。")
        }
        // Outside the lock: native Close is bounded but not instant, and a
        // concurrent start() must be able to observe the new generation.
        runCatching { engine.stop() }
    }

    internal fun currentGeneration(): Long = synchronized(lock) { generation }

    /** Stops only if [expectedGen] is still the active session generation. */
    internal fun stopIfGeneration(expectedGen: Long) {
        synchronized(lock) {
            if (generation != expectedGen) return
            val wasActive = isActive
            generation++
            if (wasActive) _state.value = ExitNodeUiState.Ended(ExitNodeEnd.STOPPED, "共享已停止。")
        }
        runCatching { engine.stop() }
    }

    /**
     * Records a start that was refused before it began (the service uses this
     * so the user sees why) as an ended session. Does nothing if a session is
     * already in progress.
     */
    fun fail(message: String) {
        synchronized(lock) {
            if (_state.value is ExitNodeUiState.Idle || _state.value is ExitNodeUiState.Ended) {
                _state.value = ExitNodeUiState.Ended(ExitNodeEnd.FAILED, message)
            }
        }
    }

    /** Leaves the Ended screen. */
    fun acknowledgeEnded() {
        synchronized(lock) {
            if (_state.value is ExitNodeUiState.Ended) _state.value = ExitNodeUiState.Idle
        }
    }

    fun approve(deviceKey: String): String? = deviceAction { engine.approve(deviceKey) }
    fun deny(deviceKey: String): String? = deviceAction { engine.deny(deviceKey) }
    fun revoke(deviceKey: String): String? = deviceAction { engine.revoke(deviceKey) }

    private inline fun deviceAction(block: () -> Unit): String? {
        if (_state.value !is ExitNodeUiState.Sharing) return "网络共享未启动。"
        return try {
            block()
            refresh() // show the change now rather than on the next tick
            null
        } catch (e: Exception) {
            e.message?.takeIf { it.isNotBlank() } ?: "请求失败。"
        }
    }

    private fun end(from: ExitNodeUiState.Sharing, reason: ExitNodeEnd, message: String) {
        val ended = synchronized(lock) {
            if (_state.value !== from) {
                false
            } else {
                generation++
                _state.value = ExitNodeUiState.Ended(reason, message)
                true
            }
        }
        if (ended) runCatching { engine.stop() }
    }

    private companion object {
        const val MAX_STATS_FAILURES = 3
    }
}
