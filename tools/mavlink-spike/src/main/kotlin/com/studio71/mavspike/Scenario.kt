package com.studio71.mavspike

import com.divpundir.mavlink.api.MavBitmaskValue
import com.divpundir.mavlink.api.MavEnumValue
import com.divpundir.mavlink.api.MavFrame
import com.divpundir.mavlink.api.MavMessage
import com.divpundir.mavlink.connection.udp.UdpClientMavConnection
import com.divpundir.mavlink.definitions.common.CommandAck
import com.divpundir.mavlink.definitions.common.CommandLong
import com.divpundir.mavlink.definitions.common.CommonDialect
import com.divpundir.mavlink.definitions.common.GpsRawInt
import com.divpundir.mavlink.definitions.common.MavCmd
import com.divpundir.mavlink.definitions.common.MavMissionResult
import com.divpundir.mavlink.definitions.common.MavMissionType
import com.divpundir.mavlink.definitions.common.MavResult
import com.divpundir.mavlink.definitions.common.MissionAck
import com.divpundir.mavlink.definitions.common.MissionCount
import com.divpundir.mavlink.definitions.common.MissionCurrent
import com.divpundir.mavlink.definitions.common.MissionItemInt
import com.divpundir.mavlink.definitions.common.MissionRequest
import com.divpundir.mavlink.definitions.common.MissionRequestInt
import com.divpundir.mavlink.definitions.common.MissionState
import com.divpundir.mavlink.definitions.common.PositionTargetTypemask
import com.divpundir.mavlink.definitions.common.SetPositionTargetLocalNed
import com.divpundir.mavlink.definitions.common.SysStatus
import com.divpundir.mavlink.definitions.common.MavFrame as MavFrameEnum
import com.divpundir.mavlink.definitions.minimal.Heartbeat
import com.divpundir.mavlink.definitions.minimal.MavAutopilot
import com.divpundir.mavlink.definitions.minimal.MavModeFlag
import com.divpundir.mavlink.definitions.minimal.MavState
import com.divpundir.mavlink.definitions.minimal.MavType
import com.divpundir.mavlink.definitions.standard.GlobalPositionInt
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.mapNotNull
import kotlinx.coroutines.flow.onSubscription
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import java.io.IOException
import java.time.LocalTime
import java.time.format.DateTimeFormatter

/**
 * Headless **end-to-end flight scenario** against a live PX4 (SITL or a MAVLink-routed vehicle).
 *
 * This is the "capture a live run" harness: it drives the *same* MAVLink exchange the Android app's
 * `data/px4/` backend performs — arm → takeoff → offboard maneuver → mission upload/start →
 * abort→hold → land — and prints a timestamped transcript with a per-phase PASS/FAIL summary.
 *
 * It deliberately mirrors the production message construction (`Px4Commander`, `Px4OffboardController`,
 * `Px4MissionRunner`) so a green run here is strong evidence the app's PX4 path flies for real, without
 * needing the Android emulator in the loop.
 *
 * Message/units references live in `docs/MAVLINK-NOTES.md`; the run procedure in `docs/PX4-SETUP.md`.
 */
class Scenario(
    private val host: String,
    private val port: Int,
    private val opts: Options,
) {
    data class Options(
        val takeoffAltMeters: Double = 5.0,
        val offboardSeconds: Long = 4,
        val runMission: Boolean = true,
        val missionObserveSeconds: Long = 10,
        val discoverTimeoutMs: Long = 20_000,
        val readyTimeoutMs: Long = 40_000,
        val commandTimeoutMs: Long = 6_000,
        val missionTimeoutMs: Long = 8_000,
        val climbTimeoutMs: Long = 30_000,
        val landTimeoutMs: Long = 60_000,
    )

    // --- our (GCS) identity on the link; vehicle target is discovered from its heartbeat. ---
    private val gcsSystem: UByte = 255u
    private val gcsComponent: UByte = 190u // MAV_COMP_ID_MISSIONPLANNER
    private val autopilotComponent: UByte = 1u
    private var vehicleSystem: UByte = 1u

    private val connection = UdpClientMavConnection(host, port, CommonDialect)

    // Hot stream of every inbound frame; a small buffer lets brief await gaps tolerate bursts.
    private val frames = MutableSharedFlow<MavFrame<out MavMessage<*>>>(
        extraBufferCapacity = 512,
        onBufferOverflow = BufferOverflow.DROP_OLDEST,
    )

    // Latest telemetry snapshots (updated by the receive loop).
    @Volatile private var lastPos: GlobalPositionInt? = null
    @Volatile private var lastArmed: Boolean = false
    @Volatile private var lastBattery: Int = -1
    @Volatile private var lastSats: Int = -1

    // Offboard setpoint streaming (20 Hz), controlled by [streaming] + [setpoint].
    @Volatile private var streaming = false
    @Volatile private var setpoint = Setpoint(0f, 0f, 0f, 0f)

    private val results = LinkedHashMap<String, Boolean>()
    private val tsFmt = DateTimeFormatter.ofPattern("HH:mm:ss.SSS")

    private data class Setpoint(val vx: Float, val vy: Float, val vz: Float, val yawRate: Float)

    private fun log(msg: String) = println("${LocalTime.now().format(tsFmt)}  $msg")

    private fun phase(name: String) {
        println()
        log("── $name ".padEnd(64, '─'))
    }

    private fun record(step: String, ok: Boolean): Boolean {
        results[step] = ok
        return ok
    }

    /** Runs the scenario. Returns true if every *critical* phase passed. */
    suspend fun run(): Boolean = coroutineScope {
        println("=".repeat(72))
        println(" mavlink-spike SCENARIO — live PX4 end-to-end flight over MAVLink")
        println(" target : udp://$host:$port   (GCS sysid=$gcsSystem comp=$gcsComponent)")
        println("=".repeat(72))

        try {
            connection.connect()
        } catch (e: IOException) {
            System.err.println("!! Could not open UDP socket to $host:$port — ${e.message}")
            System.err.println("   Is PX4 SITL running and reachable? See docs/PX4-SETUP.md.")
            return@coroutineScope false
        }

        // Background: 1 Hz GCS heartbeat (PX4 only streams back once it has heard us).
        val heartbeatJob = launch(Dispatchers.IO) {
            val hb = Heartbeat {
                type = MavEnumValue.of(MavType.GCS)
                autopilot = MavEnumValue.of(MavAutopilot.INVALID)
                systemStatus = MavEnumValue.of(MavState.ACTIVE)
                mavlinkVersion = 3u
            }
            while (isActive) {
                send(hb)
                delay(1000)
            }
        }

        // Background: decode inbound frames, publish them, and keep telemetry snapshots current.
        val receiveJob = launch(Dispatchers.IO) {
            while (isActive) {
                val frame = try {
                    connection.next()
                } catch (e: IOException) {
                    break // socket closed during teardown
                }
                frames.tryEmit(frame)
                when (val m = frame.message) {
                    is GlobalPositionInt -> lastPos = m
                    is Heartbeat -> if (frame.systemId == vehicleSystem) {
                        lastArmed = MavModeFlag.SAFETY_ARMED in m.baseMode.flags
                    }
                    is SysStatus -> lastBattery = m.batteryRemaining.toInt()
                    is GpsRawInt -> lastSats = m.satellitesVisible.toInt().let { if (it == 255) -1 else it }
                }
            }
        }

        // Background: 20 Hz offboard setpoint stream (only emits while [streaming] is true).
        val streamJob = launch(Dispatchers.IO) {
            while (isActive) {
                if (streaming) send(setpointMsg(setpoint))
                delay(50)
            }
        }

        var overall = false
        try {
            overall = flyScenario()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            log("!! Scenario aborted by exception: ${e.message}")
        } finally {
            // Safety net: if we somehow leave the vehicle armed, try to land it.
            if (lastArmed) {
                log("Safety: vehicle still armed — commanding LAND.")
                streaming = false
                runCatchingCommand("SAFETY LAND", MavCmd.NAV_LAND)
            }
            heartbeatJob.cancel()
            streamJob.cancel()
            connection.close() // unblocks receiveJob's next()
            receiveJob.cancel()
        }

        printSummary(overall)
        overall
    }

    private suspend fun flyScenario(): Boolean {
        // ---- PHASE 1: discover the vehicle ------------------------------------------------------
        phase("PHASE 1  DISCOVER")
        log("Waiting for a vehicle HEARTBEAT (streaming GCS heartbeat at 1 Hz)…")
        val sys = awaitFrame(opts.discoverTimeoutMs) { f ->
            (f.message as? Heartbeat)?.let { if (f.systemId.toInt() != gcsSystem.toInt()) f.systemId else null }
        }
        if (sys == null) {
            log("   ✗ No vehicle heartbeat — is SITL up on $host:$port? (try 14540 / server mode)")
            return record("discover", false)
        }
        vehicleSystem = sys
        record("discover", true)
        log("   ✓ Discovered vehicle: sysId=$vehicleSystem")

        // ---- PHASE 2: wait for a position/home fix ---------------------------------------------
        phase("PHASE 2  READY (GPS / home)")
        val home = awaitFrame(opts.readyTimeoutMs) { f ->
            (f.message as? GlobalPositionInt)?.takeIf { it.lat != 0 || it.lon != 0 }
        }
        if (home == null) {
            log("   ✗ No GPS/home fix within ${opts.readyTimeoutMs} ms (EKF not converged?).")
            return record("ready", false)
        }
        record("ready", true)
        log(
            "   ✓ Home fix: lat=${"%.7f".format(home.lat / 1e7)} lon=${"%.7f".format(home.lon / 1e7)} " +
                "battery=${if (lastBattery < 0) "?" else "$lastBattery%"} sats=${if (lastSats < 0) "?" else "$lastSats"}",
        )

        // ---- PHASE 3: arm ----------------------------------------------------------------------
        phase("PHASE 3  ARM")
        if (!command("ARM", MavCmd.COMPONENT_ARM_DISARM, p1 = 1f)) return record("arm", false)
        record("arm", true)

        // ---- PHASE 4: auto take-off ------------------------------------------------------------
        phase("PHASE 4  TAKEOFF → ${opts.takeoffAltMeters} m AGL")
        if (!command("TAKEOFF", MavCmd.NAV_TAKEOFF, p7 = Float.NaN)) return record("takeoff", false)
        record("takeoff", true)
        val reached = awaitFrame(opts.climbTimeoutMs) { f ->
            (f.message as? GlobalPositionInt)?.let { it.relativeAlt / 1000.0 }?.takeIf { it >= opts.takeoffAltMeters - 0.5 }
        }
        if (reached != null) log("   ✓ Reached ${"%.1f".format(reached)} m AGL")
        else log("   ~ Did not confirm target altitude in time (informational).")

        // ---- PHASE 5: offboard maneuver --------------------------------------------------------
        phase("PHASE 5  OFFBOARD (velocity setpoints)")
        setpoint = Setpoint(0f, 0f, 0f, 0f)
        streaming = true
        log("Warming up setpoint stream before requesting Offboard mode…")
        delay(1200) // > PX4's ~2 Hz minimum; app uses a 500 ms warm-up burst
        val altBefore = lastPos?.let { it.relativeAlt / 1000.0 }
        if (!command("SET_MODE Offboard", MavCmd.DO_SET_MODE, p1 = 1f, p2 = MAIN_MODE_OFFBOARD)) {
            streaming = false
            return record("offboard", false)
        }
        record("offboard", true)
        log("   ✓ Offboard engaged — commanding a gentle climb for ${opts.offboardSeconds}s (vz=-0.5 m/s).")
        setpoint = Setpoint(0f, 0f, -0.5f, 0f) // NED: negative z = up
        delay(opts.offboardSeconds * 1000)
        setpoint = Setpoint(0f, 0f, 0f, 0f) // hover
        val altAfter = lastPos?.let { it.relativeAlt / 1000.0 }
        if (altBefore != null && altAfter != null) {
            log("   climb: ${"%.1f".format(altBefore)} m → ${"%.1f".format(altAfter)} m AGL")
        }

        // ---- PHASE 6: mission upload + start ---------------------------------------------------
        if (opts.runMission) {
            phase("PHASE 6  MISSION (upload + start + progress)")
            val items = missionItems(home.lat, home.lon, opts.takeoffAltMeters.toFloat())
            log("Uploading ${items.size}-item mission (TAKEOFF → WAYPOINT → RTL)…")
            val uploaded = uploadMission(items)
            record("mission_upload", uploaded)
            if (uploaded) {
                log("   ✓ MISSION_ACK ACCEPTED")
                val started = command("MISSION_START", MavCmd.MISSION_START, p1 = 0f, p2 = items.lastIndex.toFloat())
                record("mission_start", started)
                if (started) {
                    streaming = false // now in AUTO.MISSION; stop feeding offboard setpoints
                    observeMission(opts.missionObserveSeconds)
                }
            } else {
                log("   ✗ Mission upload failed.")
            }
        } else {
            log("(mission phase skipped by --no-mission)")
        }
        streaming = false

        // ---- PHASE 7: abort → hold -------------------------------------------------------------
        phase("PHASE 7  ABORT → HOLD (AUTO.LOITER)")
        val held = command("SET_MODE Hold", MavCmd.DO_SET_MODE, p1 = 1f, p2 = MAIN_MODE_AUTO, p3 = SUB_MODE_AUTO_LOITER)
        record("hold", held)

        // ---- PHASE 8: land + disarm ------------------------------------------------------------
        phase("PHASE 8  LAND")
        if (!command("LAND", MavCmd.NAV_LAND)) return record("land", false)
        record("land", true)
        log("Waiting for touchdown + auto-disarm…")
        val disarmed = withTimeoutOrNull(opts.landTimeoutMs) {
            frames.mapNotNull { it.message as? Heartbeat }
                .filter { MavModeFlag.SAFETY_ARMED !in it.baseMode.flags }
                .first()
            true
        } ?: false
        if (disarmed) log("   ✓ Disarmed on touchdown.") else log("   ~ Did not confirm disarm in time (informational).")

        // Critical phases must all be green.
        return listOf(
            "discover", "ready", "arm", "takeoff", "offboard", "hold", "land",
        ).all { results[it] == true } && (!opts.runMission || (results["mission_upload"] == true && results["mission_start"] == true))
    }

    // --- MAVLink mission upload handshake (mirrors Px4MissionRunner) -----------------------------

    private suspend fun uploadMission(items: List<MissionItemInt>): Boolean {
        val count = MissionCount {
            targetSystem = vehicleSystem
            targetComponent = autopilotComponent
            this.count = items.size.toUShort()
            missionType = MavEnumValue.of(MavMissionType.MISSION)
        }
        send(count)

        val sent = mutableSetOf<Int>()
        while (sent.size < items.size) {
            val seq = awaitFrame(opts.missionTimeoutMs) { f ->
                when (val m = f.message) {
                    is MissionRequestInt -> m.seq.toInt().takeIf { m.missionType.entry == MavMissionType.MISSION }
                    is MissionRequest -> m.seq.toInt().takeIf { m.missionType.entry == MavMissionType.MISSION }
                    else -> null
                }
            }
            if (seq == null) {
                log("   ✗ Timed out waiting for MISSION_REQUEST.")
                return false
            }
            if (seq !in items.indices) {
                log("   ✗ PX4 requested invalid mission seq=$seq.")
                return false
            }
            send(items[seq])
            sent += seq
        }

        val ack = awaitFrame(opts.missionTimeoutMs) { f ->
            (f.message as? MissionAck)?.takeIf { it.missionType.entry == MavMissionType.MISSION }
        }
        return ack?.type?.entry == MavMissionResult.MAV_MISSION_ACCEPTED
    }

    private suspend fun observeMission(seconds: Long) {
        log("Observing MISSION_CURRENT for ${seconds}s…")
        withTimeoutOrNull(seconds * 1000) {
            frames.mapNotNull { it.message as? MissionCurrent }.collectWhileActive { m ->
                val state = m.missionState.entry
                log("   seq=${m.seq} total=${m.total} state=$state")
                state == MissionState.COMPLETE
            }
        }
    }

    // --- command / setpoint construction (mirrors Px4Commander / Px4OffboardController) ----------

    private suspend fun command(
        label: String,
        cmd: MavCmd,
        p1: Float = 0f,
        p2: Float = 0f,
        p3: Float = 0f,
        p4: Float = 0f,
        p5: Float = 0f,
        p6: Float = 0f,
        p7: Float = 0f,
    ): Boolean {
        val msg = CommandLong {
            targetSystem = vehicleSystem
            targetComponent = autopilotComponent
            command = MavEnumValue.of(cmd)
            confirmation = 0u
            param1 = p1; param2 = p2; param3 = p3; param4 = p4
            param5 = p5; param6 = p6; param7 = p7
        }
        // Subscribe before sending so the ACK can't be missed in the send/receive race.
        val result = withTimeoutOrNull(opts.commandTimeoutMs) {
            frames.onSubscription { send(msg) }
                .mapNotNull { it.message as? CommandAck }
                .filter { it.command.entry == cmd }
                .first()
                .result.entry
        }
        return when (result) {
            MavResult.ACCEPTED, MavResult.IN_PROGRESS -> {
                log("   ✓ $label — ACK $result"); true
            }
            null -> {
                log("   ✗ $label — no ACK within ${opts.commandTimeoutMs} ms"); false
            }
            else -> {
                log("   ✗ $label — rejected: $result"); false
            }
        }
    }

    private suspend fun runCatchingCommand(label: String, cmd: MavCmd) =
        try {
            command(label, cmd)
        } catch (e: Exception) {
            log("   ! $label failed during teardown: ${e.message}"); false
        }

    private fun setpointMsg(s: Setpoint): SetPositionTargetLocalNed = SetPositionTargetLocalNed {
        targetSystem = vehicleSystem
        targetComponent = autopilotComponent
        coordinateFrame = MavEnumValue.of(MavFrameEnum.BODY_NED)
        typeMask = VELOCITY_YAWRATE_MASK
        vx = s.vx; vy = s.vy; vz = s.vz
        yawRate = s.yawRate
    }

    private fun missionItems(homeLatE7: Int, homeLonE7: Int, alt: Float): List<MissionItemInt> {
        fun item(seq: Int, cmd: MavCmd, latE7: Int, lonE7: Int, z: Float) = MissionItemInt {
            targetSystem = vehicleSystem
            targetComponent = autopilotComponent
            this.seq = seq.toUShort()
            frame = MavEnumValue.of(MavFrameEnum.GLOBAL_RELATIVE_ALT_INT)
            command = MavEnumValue.of(cmd)
            current = if (seq == 0) 1u else 0u
            autocontinue = 1u
            x = latE7; y = lonE7; this.z = z
            missionType = MavEnumValue.of(MavMissionType.MISSION)
        }
        // ~30 m north: 1 deg latitude ≈ 111_320 m → 30 m ≈ 0.00027 deg → ×1e7 ≈ 2700.
        val northE7 = 2700
        return listOf(
            item(0, MavCmd.NAV_TAKEOFF, homeLatE7, homeLonE7, alt),
            item(1, MavCmd.NAV_WAYPOINT, homeLatE7 + northE7, homeLonE7, alt),
            item(2, MavCmd.NAV_RETURN_TO_LAUNCH, 0, 0, 0f),
        )
    }

    // --- helpers --------------------------------------------------------------------------------

    private fun <T : MavMessage<T>> send(message: T) {
        try {
            connection.sendV1(gcsSystem, gcsComponent, message)
        } catch (e: IOException) {
            System.err.println("send failed (${message::class.simpleName}): ${e.message}")
        }
    }

    private suspend fun <T> awaitFrame(
        timeoutMs: Long,
        transform: (MavFrame<out MavMessage<*>>) -> T?,
    ): T? = withTimeoutOrNull(timeoutMs) { frames.mapNotNull(transform).first() }

    private fun printSummary(overall: Boolean) {
        println()
        println("=".repeat(72))
        println(" SCENARIO SUMMARY")
        println("-".repeat(72))
        results.forEach { (step, ok) -> println("  ${if (ok) "PASS" else "FAIL"}  $step") }
        println("-".repeat(72))
        println("  OVERALL: ${if (overall) "PASS ✅" else "FAIL ❌"}")
        println("=".repeat(72))
    }

    companion object {
        // PX4 custom flight-mode encodings for DO_SET_MODE (see Px4OffboardController).
        private const val MAIN_MODE_OFFBOARD = 6f
        private const val MAIN_MODE_AUTO = 4f
        private const val SUB_MODE_AUTO_LOITER = 3f

        // Velocity + yaw-rate only (ignore position, acceleration, absolute yaw).
        private val VELOCITY_YAWRATE_MASK: MavBitmaskValue<PositionTargetTypemask> = MavBitmaskValue.of(
            PositionTargetTypemask.X_IGNORE,
            PositionTargetTypemask.Y_IGNORE,
            PositionTargetTypemask.Z_IGNORE,
            PositionTargetTypemask.AX_IGNORE,
            PositionTargetTypemask.AY_IGNORE,
            PositionTargetTypemask.AZ_IGNORE,
            PositionTargetTypemask.YAW_IGNORE,
        )
    }
}

/** Collect until [stop] returns true (or the flow ends). Small helper for bounded observation. */
private suspend fun <T> kotlinx.coroutines.flow.Flow<T>.collectWhileActive(stop: (T) -> Boolean) {
    try {
        collect { if (stop(it)) throw StopCollect }
    } catch (_: StopCollect) {
        // normal, bounded stop
    }
}

private object StopCollect : Exception() {
    private fun readResolve(): Any = StopCollect
}

