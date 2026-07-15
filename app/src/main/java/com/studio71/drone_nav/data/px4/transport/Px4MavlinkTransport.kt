package com.studio71.drone_nav.data.px4.transport

import com.divpundir.mavlink.api.MavDialect
import com.divpundir.mavlink.api.MavEnumValue
import com.divpundir.mavlink.api.MavFrame
import com.divpundir.mavlink.api.MavMessage
import com.divpundir.mavlink.connection.MavConnection
import com.divpundir.mavlink.connection.udp.UdpClientMavConnection
import com.divpundir.mavlink.definitions.common.CommonDialect
import com.divpundir.mavlink.definitions.minimal.Heartbeat
import com.divpundir.mavlink.definitions.minimal.MavAutopilot
import com.divpundir.mavlink.definitions.minimal.MavState
import com.divpundir.mavlink.definitions.minimal.MavType
import com.studio71.drone_nav.domain.model.ConnectionState
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.IOException

/** A decoded MAVLink frame (message + its source system/component id). */
typealias MavlinkMessage = MavFrame<out MavMessage<*>>

/**
 * Coroutine-based MAVLink-over-UDP transport for the PX4 backend. This is the PX4 analogue of DJI's
 * SDK connection: it owns the socket and turns raw bytes into a [Flow] of typed MAVLink frames.
 *
 * Responsibilities (step P02):
 * - open a UDP socket to a PX4 SITL / MAVLink router ([Px4TransportConfig]);
 * - stream a **GCS heartbeat at 1 Hz** — PX4 only streams telemetry back once it has heard us
 *   ("send first", see docs/MAVLINK-NOTES.md);
 * - expose every inbound frame as [messages];
 * - discover the vehicle's system id from its first heartbeat ([targetSystem]);
 * - expose a [connectionState] driven by the **heartbeat-timeout** rule;
 * - auto-reconnect, so restarting SITL re-establishes the link.
 *
 * MAVLink is confined to this package — nothing here leaks into `domain/` or the UI, which only ever
 * see [ConnectionState] and (from P03) the existing domain models.
 */
class Px4MavlinkTransport(
    private val config: Px4TransportConfig,
    private val scope: CoroutineScope,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val dialect: MavDialect = CommonDialect,
    heartbeatTimeoutMs: Long = DEFAULT_HEARTBEAT_TIMEOUT_MS,
    private val reconnectDelayMs: Long = DEFAULT_RECONNECT_DELAY_MS,
    private val now: () -> Long = System::currentTimeMillis,
) : MavlinkTransport {
    private val monitor = HeartbeatConnectionMonitor(timeoutMs = heartbeatTimeoutMs, now = now)

    /** Connection state, derived from heartbeat liveness. */
    override val connectionState: StateFlow<ConnectionState> = monitor.state

    private val _messages = MutableSharedFlow<MavlinkMessage>(
        extraBufferCapacity = 256,
        onBufferOverflow = BufferOverflow.DROP_OLDEST,
    )

    /** Every inbound MAVLink frame. Hot; late collectors see messages from the point they subscribe. */
    override val messages: SharedFlow<MavlinkMessage> = _messages.asSharedFlow()

    private val _targetSystem = MutableStateFlow<UByte?>(null)

    /** The vehicle's MAVLink system id, learned from its first heartbeat (null until discovered). */
    override val targetSystem: StateFlow<UByte?> = _targetSystem.asStateFlow()

    private var supervisor: Job? = null

    // The live connection, kept so stop() can close the socket to unblock the blocking receive call.
    @Volatile
    private var activeConnection: MavConnection? = null

    /** Open the link and start streaming. Idempotent. */
    override fun start() {
        if (supervisor != null) return
        supervisor = scope.launch {
            launch { monitor.run() }
            while (isActive) {
                runSessionOnce()
                delay(reconnectDelayMs) // brief backoff before reconnecting
            }
        }
    }

    /** Close the link and stop streaming. */
    override fun stop() {
        val s = supervisor
        supervisor = null
        runCatching { activeConnection?.close() } // unblock any in-flight blocking next()
        s?.cancel()
        monitor.onDisconnected()
    }

    /** Send one message (v1) to the vehicle. Returns false if there is no open connection. */
    override suspend fun <T : MavMessage<T>> send(message: T): Boolean = withContext(ioDispatcher) {
        val connection = activeConnection ?: return@withContext false
        try {
            connection.sendV1(GCS_SYSTEM_ID, GCS_COMPONENT_ID, message)
            true
        } catch (_: IOException) {
            false
        }
    }

    /** One connect→stream→teardown cycle. Returns when the session ends (error or cancellation). */
    private suspend fun runSessionOnce() = withContext(ioDispatcher) {
        val connection = UdpClientMavConnection(config.host, config.port, dialect)
        monitor.onConnecting()
        try {
            connection.connect()
        } catch (_: IOException) {
            monitor.onDisconnected()
            return@withContext
        }
        activeConnection = connection
        try {
            coroutineScope {
                // Outbound: 1 Hz GCS heartbeat. If sending fails (peer gone), it throws and ends the
                // session, which is exactly the liveness signal we want.
                launch {
                    while (isActive) {
                        connection.sendV1(GCS_SYSTEM_ID, GCS_COMPONENT_ID, GCS_HEARTBEAT)
                        delay(HEARTBEAT_INTERVAL_MS)
                    }
                }
                // Inbound: decode frames until the socket errors or we're cancelled.
                while (isActive) {
                    val frame = connection.next()
                    _messages.tryEmit(frame)
                    val message = frame.message
                    if (message is Heartbeat && frame.systemId != GCS_SYSTEM_ID) {
                        _targetSystem.value = frame.systemId
                        monitor.onHeartbeat()
                    }
                }
            }
        } catch (_: IOException) {
            // Session ended (SITL stopped, network error). Fall through to reconnect.
        } finally {
            activeConnection = null
            monitor.onDisconnected()
            runCatching { connection.close() }
        }
    }

    companion object {
        /** GCS system id convention. */
        val GCS_SYSTEM_ID: UByte = 255u

        /** MAV_COMP_ID_ALL / unspecified. */
        val GCS_COMPONENT_ID: UByte = 0u

        const val HEARTBEAT_INTERVAL_MS = 1_000L
        const val DEFAULT_HEARTBEAT_TIMEOUT_MS = 3_000L
        const val DEFAULT_RECONNECT_DELAY_MS = 2_000L

        /** The GCS heartbeat we stream at 1 Hz. */
        val GCS_HEARTBEAT: Heartbeat = Heartbeat {
            type = MavEnumValue.of(MavType.GCS)
            autopilot = MavEnumValue.of(MavAutopilot.INVALID)
            systemStatus = MavEnumValue.of(MavState.ACTIVE)
            mavlinkVersion = 3u
        }
    }
}

