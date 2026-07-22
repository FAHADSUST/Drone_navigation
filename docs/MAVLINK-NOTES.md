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

## Telemetry messages (P03)

These four inbound messages are decoded and folded into the **existing** domain `Telemetry` by
`data/px4/telemetry/` — **no new domain model was needed**. Units and frames are the classic MAVLink
bug source, so they're spelled out here and enforced by fixture tests (`MavTelemetryDecoderTest`).

> **Golden rule:** MAVLink integer position/velocity fields are **scaled integers** (e.g. `degrees ×
> 1e7`, millimetres, cm/s). Decode = divide by the scale. Getting the scale wrong is silent and huge.

### `GLOBAL_POSITION_INT` (id 33) — fused position + velocity

The autopilot's best position/velocity estimate (EKF output), not raw GPS. This one message fills
position, both altitudes, and velocity.

| Field | Type | Unit / frame | Domain mapping |
|---|---|---|---|
| `lat` / `lon` | int32 | **degrees × 1e7** (WGS84) | `GpsFix.latitude/longitude` = `/1e7` |
| `alt` | int32 | **millimetres**, MSL | `Altitude.msl` = `/1000` |
| `relative_alt` | int32 | **millimetres**, above home | `Altitude.agl` = `/1000` |
| `vx` / `vy` / `vz` | int16 | **cm/s**, **NED** (x=North, y=East, z=**Down**) | `Velocity.north/east` = `/100`; `up` = `-vz/100` |
| `hdg` | uint16 | centidegrees (0–35999), 65535 = unknown | not mapped (yaw comes from `ATTITUDE`) |

**Frame note:** MAVLink velocity is **Down-positive** (NED); the domain is **up-positive**, so `up = -vz`.

### `ATTITUDE` (id 30) — orientation

| Field | Type | Unit / frame | Domain mapping |
|---|---|---|---|
| `roll` / `pitch` / `yaw` | float | **radians**, body NED aeronautical frame (roll +right, pitch +nose-up, yaw about the down axis, 0 = North) | `Attitude` in **degrees**; yaw normalised to `[0, 360)` |
| `rollspeed` / `pitchspeed` / `yawspeed` | float | rad/s | not mapped |

Radians → degrees via `Math.toDegrees`. Yaw is wrapped to `[0, 360)` so the compass reads 0 = North.

### `GPS_RAW_INT` (id 24) — raw GNSS receiver status

Used for **fix quality + satellite count** only; the fused position comes from `GLOBAL_POSITION_INT`.

| Field | Type | Unit / meaning | Domain mapping |
|---|---|---|---|
| `fix_type` | enum `GPS_FIX_TYPE` | 0/1 none, 2 = 2D, 3 = 3D, 4 = DGPS, 5 = RTK float, **6 = RTK fixed**, 7 static, 8 PPP | `GpsFix.isRtkFixed` = (`== RTK_FIXED`) |
| `satellites_visible` | uint8 | satellite count, **255 = unknown** | `GpsFix.satellites` (255 → 0) |
| `lat`/`lon`/`alt`, `eph`/`epv`, … | int32/uint16 | raw GNSS position + accuracy | not mapped (fused fields preferred) |

### `SYS_STATUS` (id 1) — system status incl. battery

| Field | Type | Unit / meaning | Domain mapping |
|---|---|---|---|
| `battery_remaining` | int8 | **percent** 0–100, **-1 = unknown** | `Telemetry.batteryPercent` (clamped 0–100; -1 → 0) |
| `voltage_battery` | uint16 | millivolts (65535 = unknown) | not mapped |
| `current_battery` | int16 | centiamps (-1 = unknown) | not mapped |
| `onboard_control_sensors_*` | bitmask | present/enabled/health of subsystems | not mapped (candidate for pre-arm checks, P08) |

### Assembly

MAVLink spreads telemetry across these messages arriving at **different rates** (attitude fast,
position a few Hz, `SYS_STATUS` ~1 Hz). `Px4TelemetryAssembler` keeps the latest of each field and
rebuilds one `Telemetry` snapshot on every message — the standard GCS "latest value wins" model.

## Commands & arming (P05)

PX4 requires **arming before flight** — an explicit, safety-critical step that DJI's SDK hides inside
its take-off action. This backend models it explicitly.

### Command transport: `COMMAND_LONG` (76) + `COMMAND_ACK` (77)

Commands go out as `COMMAND_LONG` and are confirmed by `COMMAND_ACK`. `Px4Commander` subscribes to the
ack stream **before** sending (closing the send/receive race), matches the ack by command id, and maps
`MAV_RESULT` to a domain `CommandResult`.

`COMMAND_LONG` key fields:

| Field | Meaning |
|---|---|
| `target_system` / `target_component` | Who: the vehicle system id (learned from `HEARTBEAT`) + autopilot component **1** (`MAV_COMP_ID_AUTOPILOT1`) |
| `command` | Which `MAV_CMD` |
| `confirmation` | 0 for the first transmission |
| `param1..7` | Command-specific (units per command) |

`COMMAND_ACK.result` (`MAV_RESULT`): `ACCEPTED`(0) / `IN_PROGRESS`(5) → success; `TEMPORARILY_REJECTED`(1)
/ `DENIED`(2) / `UNSUPPORTED`(3) / `FAILED`(4) → surfaced as failures with the reason. No ack within the
timeout → `Timeout` failure.

### `MAV_CMD_COMPONENT_ARM_DISARM` (400)

- **param1** = 1 arm, 0 disarm. (param2 = 21196 forces arm/disarm; not used here.)
- Arming runs PX4's **pre-arm checks** (GPS/EKF/sensors/battery). If they fail, PX4 returns
  `COMMAND_ACK` with `DENIED` — surfaced to the user, never silently swallowed.

### `MAV_CMD_NAV_TAKEOFF` (22)

- Auto take-off. **param7** = altitude; we send **NaN** to use the vehicle's default `MIS_TAKEOFF_ALT`,
  which avoids the AMSL-vs-relative ambiguity of a literal altitude in a `COMMAND_LONG` (no frame field).
- Sent **after** arming (matching MAVSDK's `arm()` → `takeoff()` sequence).

### `MAV_CMD_NAV_LAND` (21)

- Auto land at the current position. PX4 descends and **disarms on touchdown**.

### Arming / flight phase from telemetry

- **Armed** ← `HEARTBEAT.base_mode & MAV_MODE_FLAG_SAFETY_ARMED (0x80)`.
- **Flight phase** ← `EXTENDED_SYS_STATE` (245) `landed_state`: `ON_GROUND` / `TAKEOFF` / `IN_AIR` /
  `LANDING` (PX4 streams this at ~1 Hz on the GCS link).
- `Px4FlightStateTracker` folds them into the domain `FlightState`:
  connected & disarmed → `Ready`; armed on the ground → **`Armed`**; `TAKEOFF` → `TakingOff`;
  `IN_AIR` → `Flying`; `LANDING` → `Landing`. On disconnect it resets so no stale "flying" is shown.

### PX4 arming vs DJI (the concept DJI hides)

| | DJI MSDK | PX4 / MAVLink |
|---|---|---|
| Arming | Hidden inside `KeyStartTakeoff` (the SDK arms for you) | Explicit `COMPONENT_ARM_DISARM`; a distinct state |
| Take-off | One action key | Arm, **then** `NAV_TAKEOFF` (two commands) |
| Pre-arm checks | Handled on-aircraft | Reported via `COMMAND_ACK` `DENIED` — must be surfaced |
| Modelled as | `FlightState` with no armed state | `FlightState.Armed` added (documented leak, ADR-0007) |

## Offboard control (P06)

PX4's **offboard** mode is the equivalent of DJI's virtual stick: the app **streams setpoints** the
flight controller tracks. The app's `StickCommand` is mapped to streamed **velocity** setpoints.

### `SET_POSITION_TARGET_LOCAL_NED` (84) — streamed at ~20 Hz

| Field | Meaning / units |
|---|---|
| `target_system` / `target_component` | Vehicle + autopilot component **1** |
| `coordinate_frame` | **`MAV_FRAME_BODY_NED`** (8): body FRD — x=forward, y=right, z=down, relative to heading |
| `type_mask` | Bitmask of fields to **ignore**. We ignore position + acceleration + absolute yaw, leaving **velocity + yaw-rate** |
| `vx` / `vy` / `vz` | Velocity, **m/s**, in the chosen frame |
| `yaw_rate` | **rad/s** (clockwise +) |

`type_mask` = `X|Y|Z_IGNORE` (position) + `AX|AY|AZ_IGNORE` (accel) + `YAW_IGNORE` = **0x5C7**; so
`vx/vy/vz` and `yaw_rate` are the only active fields.

**Stick → setpoint (body frame):** `pitch → vx` (forward), `roll → vy` (right), `throttle → -vz`
(up-stick = climb, but Down is negative), `yaw → yaw_rate`. Full-scale: **5 m/s** horizontal,
**3 m/s** vertical, **1.5 rad/s** yaw. Releasing to neutral = zero velocity = **hover**.

### `MAV_CMD_DO_SET_MODE` (176) — switch PX4 flight mode

- **param1** = base_mode = `MAV_MODE_FLAG_CUSTOM_MODE_ENABLED` (1)
- **param2** = PX4 **main** mode; **param3** = sub mode.
- **Offboard** = main mode **6**. **Hold** = `AUTO` (4) / `LOITER` sub (3), used on release so the
  aircraft holds position.

### Protocol rules this backend obeys

1. **Stream before mode.** Setpoints must already be arriving (**> 2 Hz**) *before* `DO_SET_MODE`→
   Offboard, or PX4 refuses / immediately drops out. We stream a warm-up burst (~0.5 s) first.
2. **Keep streaming above the minimum rate.** ~20 Hz. **Stopping the stream triggers PX4's offboard
   failsafe** (Hold/RTL) — which is exactly the wanted behaviour on link loss.
3. **Release cleanly.** Zero the setpoints, switch to **Hold**, then stop streaming.

### Offboard vs DJI virtual stick

| | DJI virtual stick | PX4 offboard |
|---|---|---|
| Enable | `enableVirtualStick()` — one call | Stream setpoints, **then** `DO_SET_MODE`→Offboard |
| Rate requirement | SDK-managed cadence | App **must** stream > 2 Hz continuously |
| Stop behaviour | Send neutral / disable | **Stopping the stream = failsafe** |
| Frame | BODY | `MAV_FRAME_BODY_NED` (matched) |
| UI | joystick | **same joystick, reused unchanged** |

## Mission protocol (P07)

PX4 mission execution here is **flight-stack-owned autonomy**: the app uploads waypoints once, then PX4
flies and reports progress. This contrasts with `MissionExecutor` (app-guided closed-loop sticks).

### Upload handshake (MAVLink mission protocol)

1. App sends `MISSION_COUNT` with total item count.
2. PX4 requests each item via `MISSION_REQUEST_INT` (or legacy `MISSION_REQUEST`).
3. App replies with `MISSION_ITEM_INT` for the requested sequence.
4. PX4 sends terminal `MISSION_ACK` (`MAV_MISSION_ACCEPTED` on success).
5. App sends `MAV_CMD_MISSION_START` (as `COMMAND_LONG`) to begin execution.

`Px4MissionRunner` supports out-of-order/retried requests and enforces timeouts for request/ack waits.

### `MISSION_COUNT` (44)

| Field | Meaning |
|---|---|
| `target_system` / `target_component` | Vehicle + autopilot component 1 |
| `count` | Number of mission items (uint16) |
| `mission_type` | `MISSION` |

### `MISSION_REQUEST_INT` (51) / `MISSION_REQUEST` (40)

| Field | Meaning |
|---|---|
| `seq` | Requested item index (uint16) |
| `mission_type` | `MISSION` |

`MISSION_REQUEST` is deprecated in MAVLink but still handled for compatibility; response is still
`MISSION_ITEM_INT`.

### `MISSION_ITEM_INT` (73)

| Field | Unit / meaning |
|---|---|
| `seq` | Item index (uint16) |
| `frame` | `MAV_FRAME_GLOBAL_RELATIVE_ALT_INT` |
| `command` | First item `NAV_TAKEOFF`, remaining `NAV_WAYPOINT` |
| `x` / `y` | latitude/longitude as **degrees × 1e7** (int32) |
| `z` | altitude in metres (float), relative to home in this frame |
| `current` | 0 for all uploaded items |
| `autocontinue` | 1 |
| `mission_type` | `MISSION` |

### `MISSION_ACK` (47)

| Field | Meaning |
|---|---|
| `type` | `MAV_MISSION_RESULT` (`MAV_MISSION_ACCEPTED` success; others are failures) |
| `mission_type` | `MISSION` |

Timeout waiting for `MISSION_REQUEST*` or `MISSION_ACK` is surfaced as `CommandError.Timeout`.

### Start + progress

- Start command: `MAV_CMD_MISSION_START` (`COMMAND_LONG`) after successful upload.
- Progress messages:
  - `MISSION_CURRENT` (42): `seq`, `total`, `mission_state` (`ACTIVE`/`COMPLETE`/etc.)
  - `MISSION_ITEM_REACHED` (46): reached item `seq`
- Planner progress comes from these stack reports (`MissionProgress`), not app-side dead reckoning.

### Autonomy-model contrast (explicit)

- **P07 native mission:** upload once; PX4 executes; app monitors progress and can abort to Hold.
- **Step 13 executor:** app continuously computes and sends stick setpoints each cycle.

This is the core conceptual difference between flight-stack-owned and app-owned autonomy.

## Safety + failsafe parity (P08)

PX4 now applies the same domain safety policy as mock/DJI where it makes sense, plus PX4-specific
failure semantics:

- **Takeoff safety prechecks (`SafetyPolicy.takeOffViolation`)**
  - blocks if satellites `< minSatellitesForTakeoff`
  - blocks if battery `< minBatteryPercentForTakeoff`
  - these happen **before** arming command transmission.

- **Stick safety (`SafetyPolicy.stickViolation`)**
  - blocks climb input above max AGL
  - blocks horizontal stick beyond max distance-from-home once home is known
  - enforced on PX4 `sendStick()` just like other backends.

- **Connection loss during offboard**
  - repository explicitly returns `NotConnected` on stick send if link is not `Connected`
  - offboard stream loop stops on link loss, letting PX4 trigger its own offboard failsafe.

- **Rejected mode/command transitions**
  - `COMMAND_ACK` rejects (`DENIED`, `FAILED`, etc.) are surfaced as `CommandResult.Failure`
    with user-visible messages (never silent).
  - includes pre-arm check failures (`COMPONENT_ARM_DISARM` denied).

- **Always-available abort → hold**
  - native mission abort maps to `DO_SET_MODE` AUTO.LOITER (hold) and reports success/failure.

These rules are verified by PX4 unit tests (`Px4DroneRepositoryTest`, `Px4OffboardControllerTest`,
`Px4CommanderTest`, `Px4MissionRunnerTest`) and by domain `SafetyPolicyTest`.

<!-- Add new messages/commands above this line, newest-first within their step. -->
