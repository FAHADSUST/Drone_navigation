package com.studio71.drone_nav.data.px4.transport

import com.studio71.drone_nav.domain.model.ConnectionState
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive

/**
 * Turns a stream of heartbeat events into a [ConnectionState], using MAVLink's **heartbeat-timeout**
 * rule: a link is "up" only while heartbeats keep arriving; miss them for [timeoutMs] and it is
 * declared lost.
 *
 * This is the one piece of the transport worth unit-testing off-device, so the time source is
 * injectable: tests pass a virtual clock, production passes `System::currentTimeMillis`.
 *
 * State transitions:
 * - starts `Connecting` (socket may be open, but no vehicle heartbeat heard yet)
 * - [onHeartbeat] → `Connected`
 * - no heartbeat for > [timeoutMs] while `Connected` → `Disconnected`
 * - [onConnecting] / [onDisconnected] let the transport drive socket-level events explicitly.
 */
class HeartbeatConnectionMonitor(
    private val timeoutMs: Long,
    private val checkIntervalMs: Long = (timeoutMs / 2).coerceAtLeast(1),
    private val now: () -> Long = System::currentTimeMillis,
) {
    private val _state = MutableStateFlow(ConnectionState.Connecting)
    val state: StateFlow<ConnectionState> = _state.asStateFlow()

    @Volatile
    private var lastBeatAt: Long? = null

    /** A vehicle heartbeat arrived. */
    fun onHeartbeat() {
        lastBeatAt = now()
        _state.value = ConnectionState.Connected
    }

    /** Socket (re)opened; waiting for the first vehicle heartbeat. */
    fun onConnecting() {
        lastBeatAt = null
        _state.value = ConnectionState.Connecting
    }

    /** Socket closed / session ended. */
    fun onDisconnected() {
        lastBeatAt = null
        _state.value = ConnectionState.Disconnected
    }

    /**
     * Timeout watchdog. Runs until the calling coroutine is cancelled. Poll-based (rather than a
     * per-heartbeat timer) so it stays trivially testable with virtual time.
     */
    suspend fun run() {
        while (currentCoroutineContext().isActive) {
            val last = lastBeatAt
            if (last != null &&
                _state.value == ConnectionState.Connected &&
                now() - last > timeoutMs
            ) {
                _state.value = ConnectionState.Disconnected
                lastBeatAt = null
            }
            delay(checkIntervalMs)
        }
    }
}

