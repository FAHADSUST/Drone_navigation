package com.studio71.drone_nav.data.px4.transport

/**
 * Where the app's MAVLink UDP socket should talk to a PX4 SITL (or a MAVLink router forwarding to a
 * real vehicle). See `docs/PX4-SETUP.md` for the emulator/WSL2 connectivity notes and the ports.
 *
 * - From the **Android emulator**, the host machine is reachable at `10.0.2.2` (so SITL on the same
 *   host is `10.0.2.2:14550`).
 * - `14550` is PX4's default GCS link; `14540` is the offboard/API link. Confirm with `mavlink status`.
 */
data class Px4TransportConfig(
    val host: String = DEFAULT_HOST,
    val port: Int = DEFAULT_PORT,
) {
    companion object {
        /** Android emulator → host loopback. */
        const val DEFAULT_HOST = "10.0.2.2"

        /** PX4 SITL default GCS link. */
        const val DEFAULT_PORT = 14550
    }
}

