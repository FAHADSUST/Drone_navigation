package com.studio71.mavspike

import com.divpundir.mavlink.api.MavEnumValue
import com.divpundir.mavlink.connection.MavConnection
import com.divpundir.mavlink.connection.udp.UdpClientMavConnection
import com.divpundir.mavlink.connection.udp.UdpServerMavConnection
import com.divpundir.mavlink.definitions.common.CommonDialect
import com.divpundir.mavlink.definitions.minimal.Heartbeat
import com.divpundir.mavlink.definitions.minimal.MavAutopilot
import com.divpundir.mavlink.definitions.minimal.MavState
import com.divpundir.mavlink.definitions.minimal.MavType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import java.io.IOException
import java.time.LocalTime
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong

// --- MAVLink identity of this harness ---------------------------------------------------------
// A GCS conventionally uses system id 255. Component 0 = "all/unspecified" is fine for a heartbeat.
// (const val doesn't support unsigned types, so these are plain vals.)
private val GCS_SYSTEM_ID: UByte = 255u
private val GCS_COMPONENT_ID: UByte = 0u

// The GCS heartbeat we stream at 1 Hz. PX4 only starts streaming telemetry back to an endpoint
// once it has heard from it — so "send first" is mandatory, not optional (see docs/MAVLINK-NOTES.md).
private val gcsHeartbeat: Heartbeat = Heartbeat {
    type = MavEnumValue.of(MavType.GCS)
    autopilot = MavEnumValue.of(MavAutopilot.INVALID) // a GCS is not an autopilot
    systemStatus = MavEnumValue.of(MavState.ACTIVE)
    mavlinkVersion = 3u // MAVLink v2-capable
}

private enum class Mode { CLIENT, SERVER }private data class Config(
    val mode: Mode,
    val host: String,
    val port: Int,
    val reportIntervalMs: Long,
) {
    companion object {
        fun parse(args: Array<String>): Config {
            // Usage: [client <host> <port> | server <port>] [--interval <ms>]
            var mode = Mode.CLIENT
            var host = "127.0.0.1"
            var port = 14550
            var interval = 2000L

            val positional = args.filterNot { it.startsWith("--") }
            if (positional.isNotEmpty()) {
                when (positional[0].lowercase()) {
                    "client" -> {
                        mode = Mode.CLIENT
                        positional.getOrNull(1)?.let { host = it }
                        positional.getOrNull(2)?.toIntOrNull()?.let { port = it }
                    }
                    "server" -> {
                        mode = Mode.SERVER
                        positional.getOrNull(1)?.toIntOrNull()?.let { port = it }
                    }
                    else -> {}
                }
            }
            val idx = args.indexOf("--interval")
            if (idx >= 0) args.getOrNull(idx + 1)?.toLongOrNull()?.let { interval = it }

            return Config(mode, host, port, interval)
        }
    }
}

/** Returns the value following `--flag` in [args], or null if the flag is absent / has no value. */
private fun flagValue(args: Array<String>, flag: String): String? {
    val i = args.indexOf(flag)
    return if (i >= 0) args.getOrNull(i + 1) else null
}

fun main(args: Array<String>) = runBlocking {
    // `scenario` mode runs a full end-to-end flight (arm→takeoff→offboard→mission→abort→land)
    // and prints a PASS/FAIL transcript. Everything else is the connectivity probe below.
    if (args.firstOrNull()?.lowercase() == "scenario") {
        val positional = args.filterNot { it.startsWith("--") }
        val host = positional.getOrNull(1) ?: "127.0.0.1"
        val port = positional.getOrNull(2)?.toIntOrNull() ?: 14550
        val opts = Scenario.Options(
            takeoffAltMeters = flagValue(args, "--takeoff-alt")?.toDoubleOrNull() ?: 5.0,
            offboardSeconds = flagValue(args, "--offboard-secs")?.toLongOrNull() ?: 4,
            runMission = !args.contains("--no-mission"),
            missionObserveSeconds = flagValue(args, "--mission-secs")?.toLongOrNull() ?: 10,
        )
        val ok = Scenario(host, port, opts).run()
        if (!ok) kotlin.system.exitProcess(1)
        return@runBlocking
    }

    val cfg = Config.parse(args)

    println("=".repeat(72))
    println(" mavlink-spike — PX4 SITL connectivity probe (mavlink-kotlin, common dialect)")
    println("=".repeat(72))
    when (cfg.mode) {
        Mode.CLIENT -> println(" mode   : UDP CLIENT  → sends to ${cfg.host}:${cfg.port}")
        Mode.SERVER -> println(" mode   : UDP SERVER  ← listens on :${cfg.port}")
    }
    println(" report : every ${cfg.reportIntervalMs} ms")
    println(" tip    : if you see no telemetry, PX4's port may differ — run 'mavlink status'")
    println("          in the pxh> console and try 14540 (offboard) or server mode.")
    println("-".repeat(72))

    val connection: MavConnection = when (cfg.mode) {
        Mode.CLIENT -> UdpClientMavConnection(cfg.host, cfg.port, CommonDialect)
        Mode.SERVER -> UdpServerMavConnection(cfg.port, CommonDialect)
    }

    try {
        connection.connect()
    } catch (e: IOException) {
        System.err.println("Failed to open UDP socket: ${e.message}")
        return@runBlocking
    }
    println("Socket open. Streaming GCS heartbeats at 1 Hz; waiting for inbound MAVLink…")

    val counts = ConcurrentHashMap<String, AtomicLong>()
    val discovered = ConcurrentHashMap.newKeySet<Int>()
    val totalIn = AtomicLong(0)

    // 1 Hz GCS heartbeat — the "send first" requirement.
    val heartbeatJob = launch(Dispatchers.IO) {
        while (isActive) {
            try {
                connection.sendV1(GCS_SYSTEM_ID, GCS_COMPONENT_ID, gcsHeartbeat)
            } catch (e: IOException) {
                System.err.println("heartbeat send failed: ${e.message}")
            }
            delay(1000)
        }
    }

    // Periodic rate report: message type → messages/second observed in the last interval.
    val reporterJob = launch {
        val seconds = cfg.reportIntervalMs / 1000.0
        while (isActive) {
            delay(cfg.reportIntervalMs)
            val snapshot = counts
                .mapValues { it.value.getAndSet(0) }
                .filterValues { it > 0 }
            println("---- ${LocalTime.now().withNano(0)}   total=${totalIn.get()} ----")
            if (snapshot.isEmpty()) {
                println("  (no inbound messages this interval — check ports / that SITL is running)")
            } else {
                snapshot.entries
                    .sortedByDescending { it.value }
                    .forEach { (name, n) ->
                        println("  %-30s %6.1f Hz  (%d)".format(name, n / seconds, n))
                    }
            }
        }
    }

    // Receive loop: decode every inbound frame, count it, and announce target-system discovery.
    val receiveJob = launch(Dispatchers.IO) {
        while (isActive) {
            val frame = try {
                connection.next()
            } catch (e: IOException) {
                System.err.println("receive failed: ${e.message}")
                break
            }
            val msg = frame.message
            val name = msg::class.simpleName ?: "Unknown"
            counts.computeIfAbsent(name) { AtomicLong(0) }.incrementAndGet()
            totalIn.incrementAndGet()

            if (msg is Heartbeat) {
                val sysId = frame.systemId.toInt()
                if (sysId != GCS_SYSTEM_ID.toInt() && discovered.add(sysId)) {
                    println(
                        ">> Discovered MAVLink system: sysId=$sysId compId=${frame.componentId} " +
                            "type=${msg.type.entry} autopilot=${msg.autopilot.entry} " +
                            "state=${msg.systemStatus.entry}"
                    )
                }
            }
        }
    }

    receiveJob.join()
    heartbeatJob.cancel()
    reporterJob.cancel()
    connection.close()
}

