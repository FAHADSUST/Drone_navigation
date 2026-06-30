# MAVLink protocol notes

The protocol cheat-sheet for the PX4 backend. **Every** MAVLink message and command the app uses is
recorded here with its purpose, key fields, **units**, and **timing rules** — in the same commit that
introduces it. If it isn't here, the code shouldn't be sending or relying on it.

> Library: **mavlink-kotlin** (`com.divpundir.mavlink`), common dialect. Messages are generated typed
> classes (e.g. `Heartbeat`); enums are wrapped in `MavEnumValue`, bitmasks in `MavBitmaskValue`,
> and integer fields use Kotlin **unsigned** types (`UByte`/`UShort`/`UInt`).

---

## Conventions used in this file

- **Frame:** MAVLink v1 vs v2 — v2 adds message-truncation, 24-bit message IDs, and signing. PX4 speaks
  v2; we send v1 heartbeats (accepted fine) and decode whatever arrives.
- **System / component IDs:** every MAVLink node has a `system id` (which vehicle/GCS) and a
  `component id` (which subsystem). A **GCS** conventionally uses system id **255**. The **autopilot**
  is component id **1** (`MAV_COMP_ID_AUTOPILOT1`).
- **Units:** MAVLink is strict and unforgiving about units — degrees vs radians, mm vs m, `1e7`-scaled
  integers for lat/lon. Each message below states them explicitly; mismatches are a classic bug source.

---

## Connection / transport (P01)

- **Transport:** UDP. PX4 SITL exposes a GCS link (default UDP `14550`) and an offboard/API link
  (default `14540`); see `docs/PX4-SETUP.md` and confirm with `mavlink status`.
- **"Send first" rule:** many MAVLink/UDP endpoints (PX4 included) only learn your return address from
  an **inbound** packet, and PX4 gates telemetry streaming on having heard a GCS. So a client **must
  send a heartbeat before it will reliably receive** a stream. This is a protocol/timing rule, not an
  implementation quirk.
- **Client vs server socket (verified in the P01 spike):**
  - *Client* connects to a fixed peer and fails fast if it's absent.
  - *Server* binds and waits for the first inbound datagram to learn the peer, then replies.

### Android transport (P02)

`data/px4/transport/Px4MavlinkTransport` is the app-side implementation. It:

- opens a **UDP client** connection to the configured `host:port` (emulator default `10.0.2.2:14550`);
- streams the 1 Hz GCS heartbeat and exposes every inbound frame as a `SharedFlow<MavlinkMessage>`;
- learns the vehicle's **system id** from its first non-GCS heartbeat (`targetSystem`);
- derives `ConnectionState` from the **heartbeat-timeout rule** via `HeartbeatConnectionMonitor`:
  `Connecting` → `Connected` on the first vehicle heartbeat → `Disconnected` after **3 s** with none.
- **Auto-reconnects:** the outbound heartbeat send doubles as a liveness probe — when SITL stops, the
  send throws (peer unreachable), the session ends, state goes `Disconnected`, and the transport
  retries. Restarting SITL brings it back to `Connected`.

The timeout logic is injected with a clock so it's unit-tested with virtual time
(`HeartbeatConnectionMonitorTest`) — no socket required.

---

## `HEARTBEAT` (id 0) — P01

The keystone message. Every MAVLink node broadcasts it at **~1 Hz**; its presence/absence is how each
side decides the link is alive, and its fields advertise what the sender is.

**Direction here:** the app/spike *sends* a GCS heartbeat at 1 Hz and *receives* the vehicle's.

| Field | Type | Meaning / units |
|---|---|---|
| `type` | enum `MAV_TYPE` | What the sender is. We send `MAV_TYPE_GCS`; PX4 quad reports `MAV_TYPE_QUADROTOR`. |
| `autopilot` | enum `MAV_AUTOPILOT` | Autopilot family. A GCS sends `MAV_AUTOPILOT_INVALID` (it isn't one); PX4 sends `MAV_AUTOPILOT_PX4`. |
| `base_mode` | bitmask `MAV_MODE_FLAG` | High-level mode flags. **`SAFETY_ARMED` (0x80) is the armed bit** — the primary way to read armed/disarmed from a heartbeat. `CUSTOM_MODE_ENABLED` says `custom_mode` is meaningful. |
| `custom_mode` | uint32 | Autopilot-specific mode. For PX4 this encodes the **flight mode** (main mode + sub mode); decoded in a later step. |
| `system_status` | enum `MAV_STATE` | `STANDBY`, `ACTIVE`, `CRITICAL`, … We send `MAV_STATE_ACTIVE`. |
| `mavlink_version` | uint8 | Protocol version of the sender (`3` = v2-capable). |

**Timing rules**
- Send at **1 Hz** (PX4/QGC expect roughly this). Substantially slower and peers may declare the link
  dead.
- **Heartbeat timeout:** if no heartbeat arrives for ~a few seconds (commonly 3–5 missed), treat the
  connection as **lost**. The Android transport (P02) will drive `ConnectionState` off exactly this.

**Why the GCS heartbeat matters beyond keep-alive:** because of the "send first" rule, our outbound
heartbeat is what makes PX4 start (and keep) streaming telemetry to us.

**Mapping to the domain:** heartbeat presence/timeout → `ConnectionState`
(Connecting/Connected/Disconnected). The `SAFETY_ARMED` bit and `custom_mode` will feed `FlightState`
in P05. No new domain model is needed for the heartbeat itself.

---

<!-- Add new messages/commands above this line, newest-first within their step. -->

