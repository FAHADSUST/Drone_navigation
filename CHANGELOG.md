# Changelog

Human-readable history, one entry per build step. Newest first.

The project follows a strict **one commit per step** workflow (see the build plan). Each entry notes
what changed and the drone-domain concept it introduced, if any.

## Step P10 — Headless PX4 SITL end-to-end scenario harness
- Added a `scenario` mode to the standalone `tools/mavlink-spike/` JVM tool that flies a full
  end-to-end run against a live PX4 (SITL or MAVLink-routed vehicle) and prints a timestamped PASS/FAIL
  transcript: discover → arm → takeoff → offboard maneuver → mission upload/start → abort→hold → land.
- The harness mirrors the app's exact MAVLink construction (`Px4Commander`, `Px4OffboardController`,
  `Px4MissionRunner`): `COMMAND_LONG`/`COMMAND_ACK` with `onSubscription` send (race-free acks),
  `SET_POSITION_TARGET_LOCAL_NED` offboard streaming (stream-before-mode, BODY_NED velocity+yaw-rate),
  the `MISSION_COUNT`→`MISSION_REQUEST(_INT)`→`MISSION_ITEM_INT`→`MISSION_ACK` handshake + `MISSION_START`,
  and abort→Hold via `DO_SET_MODE` AUTO.LOITER. It also includes a safety-land net on teardown.
- Runnable with `./gradlew run --args="scenario <host> <port>"` (flags: `--takeoff-alt`,
  `--offboard-secs`, `--mission-secs`, `--no-mission`); exits non-zero if any critical phase fails.
- Verified here: the tool compiles and runs; against a closed port it prints the header and fails
  gracefully with a clear "no socket" message and exit code 1. Producing the **green** transcript
  requires a running PX4 SITL (WSL2 + PX4 build) — the exact procedure and expected transcript are in
  `docs/PX4-SETUP.md` §8 and `tools/mavlink-spike/README.md`.
- Docs updated: `docs/PX4-SETUP.md` (new §8 runbook), `tools/mavlink-spike/README.md` (scenario CLI),
  and `README.md` (pointer). Standalone tool only — the Android app build is untouched.
- **Concept introduced:** hardware-free *integration-level* verification — exercising the real PX4
  command/telemetry/mission/offboard path end-to-end against SITL, complementing the unit tests.

## Step P09 — PX4 track documentation finalization
- Brought the PX4/MAVLink backend into the top-level docs, closing out the PX4 track the same way
  Step 15 closed the DJI track.
- `README.md`: intro and status now name both flight stacks; the implementations table lists the
  third `Px4DroneRepository` (hardware-free against PX4 SITL); added a "PX4 / MAVLink mode" quick-start
  section, a PX4 (P00–P08) feature-status table, and links to `docs/PX4-SETUP.md` / `docs/MAVLINK-NOTES.md`.
- `docs/INTERVIEW-NOTES.md`: the architecture answer now lists three `DroneRepository` implementations;
  added Q11a (how the PX4 backend proves the abstraction) and refreshed limitations / next-steps.
- Docs-only step: no production or test code changed; the full unit suite remains green from P08.
- **Concept introduced:** none — this is a documentation/closeout pass making the two real flight-stack
  integrations (DJI + PX4) discoverable and interview-ready.

## Step P08 — Safety and failsafe parity
- Applied shared domain safety policy to PX4 repository: `takeOff()` now enforces
  `SafetyPolicy.takeOffViolation` (minimum satellites + battery) before arming; `sendStick()` now
  enforces `SafetyPolicy.stickViolation` (altitude/distance constraints) and explicitly reports
  connection-loss as `NotConnected`.
- Added PX4 home-point capture (first valid GPS fix) so distance-from-home stick limits can be enforced
  consistently with other backends.
- Kept PX4-specific failure surfacing explicit: command/mode rejections still flow through ACK-mapped
  `CommandResult.Failure`, and mission abort remains `DO_SET_MODE` AUTO.LOITER (hold).
- Fixed a coroutine-scope leak found while writing the offboard safety tests: `Px4DroneRepository`
  created `repoScope` from a parent-less `SupervisorJob()`, so the offboard setpoint-streaming loop was
  not a child of the injected scope and outlived parent cancellation (it hung `runTest` teardown).
  The job is now parented to the injected scope; `dispose()` still cancels it explicitly.
- Expanded tests:
  - `Px4DroneRepositoryTest`: low battery/satellite takeoff blocks, pre-arm denial surfaced,
    altitude-limit stick block, connection-loss during offboard.
  - `Px4MissionRunnerTest`: abort mission switches to hold mode and clears active progress.
- Docs updated in the same commit: `docs/MAVLINK-NOTES.md` (P08 safety/failsafe section),
  `docs/DECISIONS.md` (P08 leak log: the discovered-and-fixed offboard scope leak), and
  `docs/GLOSSARY.md` (already consistent).
- **Concept introduced:** safety parity across backends — shared domain rules + PX4-specific failsafe
  semantics without leaking MAVLink details into `domain/`.

## Step P07 — Mission upload and execution (MAVLink mission protocol)
- Added optional capability `mission/NativeMissionRunner` and `MissionProgress` so backends with
  flight-stack-native missions can expose upload/start/abort + stack-reported progress without forcing
  this into the base `DroneRepository` contract.
- Implemented `data/px4/mission/Px4MissionRunner`: mission upload handshake
  `MISSION_COUNT` → `MISSION_REQUEST(_INT)` / `MISSION_ITEM_INT` transfer → terminal `MISSION_ACK`,
  then mission start via `MAV_CMD_MISSION_START`. Handles request retries/out-of-order seq, and surfaces
  upload/ack timeouts and rejections as honest `CommandResult` failures.
- Wired `Px4DroneRepository` to implement `NativeMissionRunner` by delegation. Abort now maps to
  **Hold** (`DO_SET_MODE` AUTO.LOITER), preserving the always-available "Abort → hold" behavior.
- Planner integration: `MissionPlannerViewModel` now detects `NativeMissionRunner` at runtime and uses
  native mission flow when present; otherwise it keeps the legacy `MissionExecutor` path unchanged.
  Progress is driven from PX4 `MISSION_CURRENT` / `MISSION_ITEM_REACHED` reports.
- Tests: `Px4MissionRunnerTest` (4) validates upload/start happy path, denial handling, request-timeout,
  and mission-progress state updates from status messages. Full unit suite + `assembleDebug` green.
- Docs: expanded `docs/MAVLINK-NOTES.md` with mission-protocol messages/fields/timing and updated
  `docs/DECISIONS.md` (ADR-0009 + P07 abstraction leak note) and `docs/GLOSSARY.md`.
- **Concept introduced:** flight-stack-owned autonomy via the MAVLink mission protocol, contrasted with
  app-owned closed-loop waypoint following.

## Step P06 — Offboard control (virtual-stick equivalent)
- Added `data/px4/offboard/Px4OffboardController`: maps the existing `StickCommand` to streamed
  `SET_POSITION_TARGET_LOCAL_NED` **velocity + yaw-rate** setpoints in `MAV_FRAME_BODY_NED` (body FRD),
  streamed at ~20 Hz. `enableVirtualStick()` streams a warm-up burst **then** requests Offboard via
  `DO_SET_MODE`; `disableVirtualStick()` zeroes setpoints, switches to Hold (AUTO.LOITER), and stops
  streaming; `sendStick()` updates the streamed setpoint. Losing the link stops the stream → PX4
  offboard failsafe.
- Wired all three into `Px4DroneRepository`; the **same on-screen joysticks are reused unchanged** (no
  UI/ViewModel change — recorded as "no leak" in ADR-0007). Added `Px4Commander.setMode` (DO_SET_MODE).
- Tests (`Px4OffboardControllerTest`, 5, no live connection): stick→velocity mapping, BODY_NED frame +
  velocity/yaw-rate type-mask, stream-then-enter-offboard on ACCEPTED, rejection leaves it disabled,
  and connection loss disables offboard. Full suite + `assembleDebug` green.
- Docs: `docs/MAVLINK-NOTES.md` (SET_POSITION_TARGET_LOCAL_NED, DO_SET_MODE, the streaming/rate/frame
  rules, offboard-vs-DJI table); `docs/GLOSSARY.md` (offboard, setpoint).
- **Concept introduced:** offboard control — streamed setpoints with a hard **stream-before-mode** and
  **minimum-rate** requirement, where stopping the stream is itself the failsafe.

## Step P05 — Arming, takeoff and landing
- Implemented `takeOff()` (arm → `NAV_TAKEOFF`) and `land()` (`NAV_LAND`) on `Px4DroneRepository` via a
  new `Px4Commander` that sends `COMMAND_LONG` and awaits the matching `COMMAND_ACK`, mapping
  `MAV_RESULT` to `CommandResult` — successes, concrete rejection reasons (e.g. pre-arm `DENIED`), and
  timeouts all surface; never a silent no-op. The ack is subscribed **before** send to avoid the race.
- Modelled PX4 **arming explicitly**: added `FlightState.Armed` (documented as an abstraction leak in
  ADR-0007 — DJI hides arming, so the DJI-shaped domain lacked this state). `Px4FlightStateTracker`
  derives flight state from `HEARTBEAT` (SAFETY_ARMED bit) + `EXTENDED_SYS_STATE` (landed state).
- Added `MavlinkTransport.send`, and decoder helpers `isArmed`/`landedState`. `FlightRules.canTakeOff`
  now allows `Armed`; `CommandError.SdkError` doc generalised to DJI-or-PX4.
- Tests (no live connection): `Px4CommanderTest` (5 — accepted/denied/timeout/wrong-ack/no-system),
  `Px4FlightStateTrackerTest` (3 — full progression, armed-on-ground, disconnect reset), a HEARTBEAT
  armed-bit fixture test, and `FlightRulesTest` `Armed` cases. Full suite + `assembleDebug` green.
- Docs: `docs/MAVLINK-NOTES.md` (COMMAND_LONG/ACK, ARM_DISARM/NAV_TAKEOFF/NAV_LAND, EXTENDED_SYS_STATE,
  arming-vs-DJI table); `docs/GLOSSARY.md` (arming, flight mode).
- **Concept introduced:** arming — PX4's explicit, pre-arm-checked step before flight — and the
  command/acknowledgement protocol (`COMMAND_LONG` → `COMMAND_ACK`).

## Step P04 — Px4DroneRepository wired in
- Added `data/px4/Px4DroneRepository`: the **third** `DroneRepository` implementation, wiring the
  MAVLink transport to `Px4TelemetryAssembler` (inbound frames → domain `Telemetry`) and passing the
  heartbeat-driven `ConnectionState` straight through. Flight commands return an honest "not yet"
  failure (arming/takeoff in P05, offboard in P06).
- Extracted a small `MavlinkTransport` interface so the repository is unit-tested with an in-memory
  fake — no socket (`Px4DroneRepositoryTest`, 5 tests: starts transport, folds telemetry, mirrors
  connection→flight state, honest command failures, dispose stops transport).
- Registered PX4 as the third DI source: `DataSource.PX4`, `AppContainer.createRepository`/
  `isSourceAvailable` (always available — no hardware), and a runtime radio row in Settings. Selecting
  it binds the **unchanged** telemetry dashboard to live SITL data.
- **Abstraction-leak finding (ADR-0007):** the dashboard/ViewModel needed **no change**; the only leak
  was a cosmetic `if (candidate == MOCK) … else "DJI aircraft"` label in the settings picker that
  assumed exactly `{MOCK, DJI}` — generalised to an exhaustive `when`.
- Full unit suite + `assembleDebug` green; Mock and DJI untouched; `domain/` still MAVLink-free.
- **Concept introduced:** the payoff of the swappable `DroneRepository` — a whole new flight stack
  drives the existing UI by satisfying one interface.

## Step P03 — Telemetry decode into existing domain models
- Added `data/px4/telemetry/`: `MavTelemetryDecoder` (pure per-message mappers) + `Px4TelemetryAssembler`
  (folds the message stream into one `Telemetry` snapshot). Decodes `GLOBAL_POSITION_INT` (position,
  AGL/MSL altitude, NED velocity), `ATTITUDE` (radians → degrees, yaw normalised), `GPS_RAW_INT`
  (satellites + RTK-fixed), and `SYS_STATUS` (battery %).
- **No new domain model was needed** — everything maps into the existing `Telemetry`/`GpsFix`/
  `Altitude`/`Attitude`/`Velocity`. Recorded as a "no leak" finding in ADR-0007.
- Unit-tested from **recorded byte fixtures** (`MavTelemetryDecoderTest`, 6 tests): raw payload hex is
  decoded via the library and asserted against expected domain values (units/frames), with no live
  connection. Fixtures generated by a reproducible helper (`tools/mavlink-spike/Fixtures.kt`).
- Documented every field's **unit and coordinate frame** in `docs/MAVLINK-NOTES.md`; added NED/ENU and
  scaled-integer entries to `docs/GLOSSARY.md`.
- **Concept introduced:** MAVLink's scaled-integer encodings (degE7/mm/cm/s) and the NED (Down-positive)
  vs the domain's up-positive frame — decode is unit conversion, and the frame sign flip matters.

## Step P02 — Android transport layer
- Added `data/px4/transport/`: `Px4MavlinkTransport`, a coroutine/Flow MAVLink-over-UDP transport that
  opens a UDP client to SITL, streams a **1 Hz GCS heartbeat** ("send first"), exposes inbound frames
  as `SharedFlow<MavlinkMessage>`, discovers the vehicle's system id, and auto-reconnects.
- `ConnectionState` is derived from the **heartbeat-timeout** rule by `HeartbeatConnectionMonitor`
  (Connecting → Connected on first heartbeat → Disconnected after 3 s of silence). The monitor's clock
  is injectable, so it's unit-tested with virtual time (`HeartbeatConnectionMonitorTest`, 3 tests) —
  no socket needed.
- Debug settings gained a **PX4 (MAVLink SITL)** section: editable host/port (persisted in
  `SettingsStore`, default `10.0.2.2:14550`) and a Connect/Disconnect control with a live connection
  status readout, wired through `AppContainer.startPx4ConnectionTest`/`stopPx4ConnectionTest`.
- Added mavlink-kotlin deps to the app (`api`/`definitions`/`connection-udp`, ADR-0008); confirmed the
  KMP artifacts resolve for Android and the app compiles. MAVLink stays confined to `data/px4/`.
- `domain/` unchanged (no MAVLink imports); Mock and DJI backends untouched; full unit-test suite green.
- Docs: extended `docs/MAVLINK-NOTES.md` (Android transport + heartbeat-timeout state rule) and
  `docs/PX4-SETUP.md` (app connection config: emulator `10.0.2.2:14550`, Connect/Disconnect flow).
- **Concept introduced:** connection state as a function of heartbeat liveness, and the reconnecting
  UDP transport that turns raw MAVLink bytes into a Flow the rest of the app can consume.

## Step P01 — Library choice + connectivity spike
- Chose **mavlink-kotlin** (`com.divpundir.mavlink` `1.2.15`) as the MAVLink library (ADR-0008):
  lightest option with **raw** typed-message access, Kotlin-native coroutines/unsigned types, and a
  ready-made `connection-udp` module — vs dronefleet (Java, hand-rolled UDP) and MAVSDK (heavy, native
  binary, hides raw messages).
- Added `tools/mavlink-spike/`: a standalone **JVM console** harness (not part of the Android build)
  that opens a UDP socket to SITL, streams a **GCS heartbeat at 1 Hz** ("send first"), decodes every
  inbound frame, prints each **message type with its rate**, and announces target-system discovery.
  Supports `client`/`server` UDP modes.
- **Verified in this environment:** the spike compiles against `1.2.15`, and a loopback self-test
  (server + client instances) decodes real MAVLink heartbeats over UDP and rate-reports them at ~1 Hz.
  Connect semantics confirmed: client fails fast without a peer; server blocks until the first packet.
  A **live SITL** stream still needs the Linux SITL build (not run on the Windows host).
- Added `docs/MAVLINK-NOTES.md` (protocol cheat-sheet) documenting `HEARTBEAT` (fields, units, 1 Hz /
  timeout rules, the "send first" rule) and the UDP transport semantics. Extended `docs/GLOSSARY.md`
  with *heartbeat*.
- **Concept introduced:** the heartbeat — MAVLink's keep-alive and identity beacon; the basis for
  connection state and the reason a GCS must transmit before it receives.

## Step P00 — PX4 SITL environment (no app code)
- Started the **second flight-control backend** track: PX4 firmware over the MAVLink protocol,
  targeting the same `DroneRepository` interface as Mock/DJI (ADR-0007). No app code yet.
- Added `tools/px4/` helper scripts: `setup.sh` (recursive PX4-Autopilot clone + platform toolchain
  install) and `run_sitl.sh` (launches `make px4_sitl gz_x500` with a configurable simulated home
  position via `PX4_HOME_LAT/LON/ALT`), plus `tools/px4/README.md`.
- Added `docs/PX4-SETUP.md`: zero-to-autonomous-mission guide — WSL2/Linux/macOS setup, launching
  SITL (with the current `gz_x500` new-Gazebo target and how to verify targets), `pxh> commander
  takeoff/land`, connecting QGroundControl and flying a waypoint mission autonomously, the UDP ports
  SITL exposes (14550 GCS / 14540 offboard-API / 4560 sim bridge) with a `mavlink status` verification
  step, Windows↔WSL2↔emulator connectivity notes, and troubleshooting.
- Extended `docs/GLOSSARY.md` with MAVLink, SITL, HITL, GCS and PX4 home position.
- **Honesty note:** SITL wasn't run live on the Windows host (SITL needs the Linux build); ports/targets
  are PX4's documented defaults with an explicit "observe with `mavlink status` and record" step.
- **Concept introduced:** SITL — running real open-source flight firmware with no hardware, speaking
  MAVLink over UDP; the hardware-free counterpart to DJI's on-aircraft simulator.

## Step 15 — Polish and final docs
- Finalized `README.md`: hardware/mock guidance, screenshot assets, and cleaned feature matrix with
  explicit hardware-validation status wording.
- Added `docs/INTERVIEW-NOTES.md` with Q&A talking points covering architecture choices, DJI concepts,
  safety design, known limitations, and next-step roadmap.
- Completed remaining glossary/architecture/setup notes and aligned ADRs/changelog/docs with the final
  prototype state.
- **Concept introduced:** interview-ready articulation — the project is now documented as a coherent,
  honest prototype with clear scope boundaries.

## Step 14 — Safety layer
- Added centralized `domain/SafetyPolicy` + `SafetyLimits` covering: max altitude, max
  distance-from-home, minimum satellites before takeoff, minimum battery before takeoff,
  connection-loss hover behavior, and hard command timeout.
- Wired safety checks into both repositories (`MockDroneRepository`, `DjiDroneRepository`) and mission
  execution (`MissionExecutor`) so behavior is consistent in mock and DJI modes.
- Added `HomePoint` model and used DJI `KeyHomeLocation` (with first-location fallback) for
  distance-from-home checks.
- Added domain tests (`SafetyPolicyTest`) proving each rule blocks the unsafe command and timeout/
  connection-loss behavior works as designed.
- **Concept introduced:** domain-owned operational safety guardrails enforced uniformly across backends.

## Step 13 — Mission execution (prototype)
- Added `mission/MissionExecutor`: a simplified waypoint follower that, for each waypoint, computes
  bearing + distance and sends virtual-stick velocity commands on a fixed cadence until within
  threshold, then advances to the next leg.
- Planner UI now starts execution, shows live progress (current leg, distance-to-target, remaining
  distance), and exposes an always-available **Abort → hover** action.
- Added `MissionExecutorTest` proving a multi-waypoint mission runs end-to-end against
  `MockDroneRepository`.
- Marked this honestly as a prototype and documented the scope decision: production systems should use
  the SDK's native waypoint mission API.
- **Concept introduced:** closed-loop mission guidance (bearing/distance steering) over the
  `DroneRepository` abstraction.

## Step 12 — Mission planner (Google Maps)
- Added `domain/MissionMath` (haversine leg distance, total distance, estimated duration) with 8
  unit tests against known coordinate pairs.
- Added `ui/planner/`: Google Maps planner where tapping adds waypoints, polylines draw the path,
  each waypoint has editable altitude, rows are draggable to reorder, and rows can be deleted.
- Added local JSON persistence (`data/mission/MissionStore`) with Save/Load by mission name.
- Added Google Maps API key plumbing (`GMAP_API_KEY` in `local.properties` → manifest placeholder),
  while keeping the app runnable when the key is missing (blank tiles + visible notice).
- **Concept introduced:** coordinates and mission geometry — WGS84 lat/lon storage plus haversine
  distance in the domain; planner UI maps that geometry into leg/total/duration feedback.

## Step 11 — Virtual stick control
- `DjiDroneRepository` enables advanced virtual stick and pushes `VirtualStickFlightControlParam` at a
  fixed ~15 Hz from one dedicated coroutine; on release/`dispose()` it zeroes the sticks and disables
  control (holds position, no runaway sender).
- **Control modes chosen & documented:** roll/pitch = VELOCITY, yaw = ANGULAR_VELOCITY, vertical =
  VELOCITY, BODY frame — so neutral means hover and velocity maps to Step 13.
- New `ui/control/`: two self-centring on-screen `Joystick`s (yaw/throttle + roll/pitch) and discrete
  Move/Rotate pulse buttons; a third in-app screen reachable from the dashboard. Works on the mock too.
- All virtual-stick APIs/enums verified against 5.15.0 via `javap`.
- **Concept introduced:** virtual stick and its control modes (velocity vs angle, etc.).

## Step 10 — Takeoff and landing
- New domain `FlightRules` state machine (canTakeOff/canLand + violation helpers), unit-tested and used
  by **both** the mock and DJI repos so invalid transitions are impossible regardless of backend.
- `DjiDroneRepository.takeOff()/land()` are one-shot action commands via
  `KeyManager.performAction(KeyStartTakeoff / KeyStartAutoLanding)`, bridged to `suspend` with
  `suspendCancellableCoroutine`; `KeyIsInLandingMode` drives the `Landing` state. Failures surface as
  snackbar messages — never silent.
- Mock refactored to use the same `FlightRules` guards. Verified all keys/callbacks against 5.15.0.
- **Concept introduced:** guarding real flight commands with a state machine; DJI takeoff/land are
  *action keys* performed through the same Keys API.

## Step 09 — Aircraft simulator control
- `DjiSimulatorController` wraps MSDK V5 `SimulatorManager` (enable/disable with a start
  location + satellite count, isEnabled, state listener), exposing an SDK-free `SimulatorStatus` flow.
- Settings → "Aircraft simulator" section (lat/lon/satellite inputs + Enable/Disable), and a prominent
  green **SIMULATOR ACTIVE** banner on the dashboard. Controls gated to DJI-capable runs.
- Docs clearly distinguish mock (no hardware) from the on-aircraft simulator (real hardware, simulated
  flight) in GLOSSARY/SETUP/DJI-SDK-NOTES. Every API verified against 5.15.0 with `javap`.
- **Concept introduced:** the on-aircraft simulator — real aircraft, simulated flight physics; a
  crash-avoidance tool distinct from mock mode.

## Step 08 — DJI telemetry via the Keys API
- `DjiDroneRepository` subscribes `KeyManager` to the aircraft location/altitude/velocity/attitude,
  satellite-count, battery, is-flying and connection keys and maps each into the domain models.
  Same dashboard, real data.
- Leak-free teardown: all subscriptions share one holder, released with a single
  `cancelListen(holder)` in `dispose()`. `RepositorySwitch` disposes a `DisposableRepository` when
  switching away; a unit test proves it. DJI is now a real, selectable source (still gated by
  arm64 + key).
- Every key name/type verified against the 5.15.0 artifacts with `javap` (the real names live in the
  obfuscated base classes `co_z`/`co_s`); recorded in `docs/DJI-SDK-NOTES.md`.
- **Concept introduced:** *keys as observable drone state* — the defining MSDK V5 API pattern. Also
  the NED→up-positive velocity conversion.

## Step 07 — Debug settings screen
- `RepositorySwitch` holds the active `DroneRepository` as a `StateFlow`; `TelemetryViewModel`
  `flatMapLatest`es over it, so switching the data source **rebinds the dashboard live**.
- Settings screen: pick Mock vs DJI at runtime (DJI disabled until it's actually available), persisted
  via `SettingsStore` (SharedPreferences). A persistent red **MOCK MODE** banner on the dashboard and
  in Settings means a demo can never be mistaken for real flight.
- `AppContainer` now exposes `activeRepository`/`dataSource`/`setDataSource` and guards switches with
  `isSourceAvailable` so a missing DJI implementation/hardware can never crash the app.
- Tests (4): switching rebuilds the active repo, caches instances, rejects unavailable sources, and a
  `flatMapLatest` collector rebinds.
- **Concept introduced:** none new; reinforces the swappable-source design (safe mock/real toggle).

## Step 06 — DJI registration layer
- `data/dji/DjiSdkRegistrar` wraps `SDKManager.init(...)` + `registerApp()` and exposes the
  registration/product-connection lifecycle as a DJI-free `Flow<SdkState>`.
- `DroneNavApp.attachBaseContext` installs the native bootstrap (`com.cySdkyc.clx.Helper.install`)
  **only** when a key is present and the device is arm64, wrapped in try/catch.
- `DjiEnvironment` centralises the "can DJI run?" rules; no key / not arm64 → visible
  `SdkState.Unavailable` and the app stays in mock mode. Dashboard shows an SDK/mode notice.
- Every API verified against the 5.15.0 artifacts (`javap`) and the official sample; recorded in
  `docs/DJI-SDK-NOTES.md`.
- **Concept introduced:** SDK registration — the drone won't talk to the app until the app key is
  validated with DJI; product connect/disconnect is a separate event from registration.

## Step 05 — Telemetry dashboard UI
- `TelemetryViewModel` combines the repository's `telemetry`/`flightState`/`connection` Flows into a
  single `DashboardUiState` `StateFlow`.
- `DashboardScreen` (Compose/Material 3): connection + flight-state banner, GPS (lat/lon, satellites,
  RTK, battery), altitude (AGL/MSL) and horizontal/vertical speed, plus an artificial-horizon and a
  compass drawn with Canvas. Take-off/Land buttons make the telemetry visibly move; command failures
  show in a snackbar.
- Runs entirely on the mock — no hardware needed. `MainActivity` now shows the dashboard.
- **Concept introduced:** reading telemetry as observable state — the UI binds to the same
  `DroneRepository` interface that DJI will implement later.

## Step 04 — Mock repository + DI
- `MockDroneRepository`: a deterministic simulated drone — take-off climbs to a target altitude,
  virtual-stick commands integrate into position/attitude, telemetry emits at ~10 Hz from a coroutine.
  Scope, tick interval and time source are injected for reproducible tests.
- Hand-rolled DI (ADR-0003): `di/ServiceLocator` + `di/AppContainer` with one `createRepository(DataSource)`
  switch point; `DroneNavApp` initialises it. The DJI branch is a loud `error()` until Step 08.
- Tests (5): full takeoff→move→land cycle, ordered flight-state transitions (Turbine), and rejected
  invalid commands (land on ground, stick before enable, takeoff while airborne).
- **Concept introduced:** mock mode — the app now "flies" with zero hardware, and the domain is
  exercised end-to-end in unit tests.

## Step 03 — Domain layer
- New pure-Kotlin/JVM module `:domain` (only `kotlinx-coroutines-core`). No `android.*`/`dji.v5.*` on
  its classpath, so the boundary is enforced by the build, not just convention.
- Models: `GpsFix`, `Altitude`, `Attitude`, `Velocity`, `Telemetry`, `FlightState`, `ConnectionState`,
  `Waypoint`, `Mission`, `StickCommand`, `CommandResult`/`CommandError`.
- `DroneRepository` interface: `telemetry`/`flightState`/`connection` as `Flow`s and `suspend`
  commands (`takeOff`, `land`, `enableVirtualStick`, `disableVirtualStick`, `sendStick`) returning
  `CommandResult`.
- Unit tests (5) for the value objects; `./gradlew test` green. `:app` now depends on `:domain`.
- **Concept introduced:** the drone domain vocabulary — telemetry, attitude, AGL/MSL, RTK, flight
  state, waypoints, virtual stick (all defined in `docs/GLOSSARY.md`).

## Step 02 — DJI SDK dependencies wired in
- Added MSDK V5 `5.15.0` artifacts (`aircraft` impl, `aircraft-provided` compileOnly, `networkImp`
  runtimeOnly) — version and coordinates verified against Maven Central and the official sample.
- Manifest: DJI permissions (network, location, bluetooth, wake lock), USB host/accessory features,
  and the `com.dji.sdk.API_KEY` meta-data fed by the git-ignored `local.properties`
  (`${DJI_API_KEY}` placeholder + `BuildConfig.DJI_API_KEY`).
- `packaging` block with the SDK's required `doNotStrip`/`pickFirst` native libs and
  `useLegacyPackaging = true` (AGP 9 replacement for `extractNativeLibs`).
- **No SDK code is called** — this step only proves the build survives the SDK. App launches unchanged.
- **Concept introduced:** the DJI app key and the three-artifact SDK layout; secrets stay out of git.

## Step 01 — Gradle + Compose skeleton
- Converted the Android Studio View-based scaffold to Jetpack Compose + Material 3.
- Version catalog (`libs.versions.toml`): Kotlin 2.2.20, Compose BOM 2025.09.01, Activity/Lifecycle Compose.
- AGP 9 provides Kotlin support built in, so only the Compose compiler plugin is applied.
- `compileSdk`/`targetSdk` 37, `minSdk` 24 (MSDK V5 floor to be verified in Step 02),
  `abiFilters "arm64-v8a"`, `multiDexEnabled` — the constraints MSDK V5 will need later.
- Added `MainActivity` + a Compose "Hello" screen and a Material 3 theme; moved adaptive icons to
  `mipmap-anydpi-v26`.
- **Concept introduced:** none (drone domain starts in Step 03); this step is pure scaffolding.

## Step 00 — Repository skeleton
- Initialised git repository.
- Hardened `.gitignore` (Android + `local.properties` + secrets).
- Added `local.properties.example` documenting `sdk.dir` and `DRONE_DJI_API_KEY`.
- Created documentation skeletons: `README.md`, `CHANGELOG.md`, and `docs/` (`SETUP.md`,
  `ARCHITECTURE.md`, `DJI-SDK-NOTES.md`, `DECISIONS.md`, `GLOSSARY.md`).
- **Concept introduced:** the mock-vs-hardware split that makes the whole app runnable without a drone.

<!-- Add new steps above this line -->
