package com.studio71.drone_nav.data.px4.transport

import com.divpundir.mavlink.api.MavMessage
import com.studio71.drone_nav.domain.model.ConnectionState
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow

/**
 * The MAVLink link, abstracted so the repository can be unit-tested with a fake (no real socket).
 * Production implementation is [Px4MavlinkTransport]; tests supply an in-memory double.
 */
interface MavlinkTransport {
    /** Every inbound MAVLink frame. */
    val messages: SharedFlow<MavlinkMessage>

    /** Connection state derived from heartbeat liveness. */
    val connectionState: StateFlow<ConnectionState>

    /** The vehicle's MAVLink system id, learned from its first heartbeat (null until discovered). */
    val targetSystem: StateFlow<UByte?>

    /** Open the link and start streaming. Idempotent. */
    fun start()

    /** Close the link and stop streaming. */
    fun stop()

    /**
     * Send one MAVLink message (as v1) to the vehicle. Returns `false` if there is no open connection.
     * Used for outbound commands (P05+); the periodic heartbeat is sent internally.
     */
    suspend fun <T : MavMessage<T>> send(message: T): Boolean
}

