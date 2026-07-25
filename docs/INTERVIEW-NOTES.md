# Interview Notes

Q&A style notes to discuss this prototype confidently in a technical interview.

## 1) What is the key architectural idea?

**Answer:** A strict `DroneRepository` boundary. Every state stream and command goes through one
interface in `domain/`, with three implementations:

- `MockDroneRepository` (no hardware, deterministic simulation)
- `DjiDroneRepository` (real MSDK V5 integration)
- `Px4DroneRepository` (real PX4 integration over MAVLink/UDP, hardware-free against PX4 SITL)

This keeps the app runnable/testable without aircraft hardware and keeps `domain/` free of both
`dji.v5.*` and MAVLink imports.

## 2) Why is the mock repository so important for DJI work?

**Answer:** MSDK V5 requires an arm64 physical device and a connected aircraft, even for the on-aircraft
simulator. Without a mock source, most app development and CI testing would block on hardware.
The mock unlocks UI/domain development, reproducible tests, and demoability.

## 3) How is runtime source switching handled?

**Answer:** `RepositorySwitch` exposes the currently-active repository as `StateFlow<DroneRepository>`.
ViewModels `flatMapLatest` over that flow, so changing source at runtime rebinds collectors
automatically. The selected source persists via `SettingsStore`.

## 4) How is DJI registration modeled?

**Answer:** `DjiSdkRegistrar` wraps `SDKManager.init(...)`/`registerApp()` and exposes SDK state as a
DJI-free flow (`SdkState`). It degrades to mock mode when prerequisites are missing (no key, non-arm64,
or native install failure), avoiding crashes.

## 5) How does telemetry work in MSDK V5?

**Answer:** Through the Keys API (`KeyManager`). Each telemetry field is a key subscription mapped into
`Telemetry`. All listeners share one holder object and are torn down with `cancelListen(holder)` to
avoid leaks.

## 6) How are takeoff/landing implemented?

**Answer:** As one-shot action keys (`KeyStartTakeoff`, `KeyStartAutoLanding`) via
`KeyManager.performAction(...)`, guarded by domain `FlightRules` so invalid transitions are rejected
before SDK calls.

## 7) Why these virtual-stick control modes?

**Answer:**

- Roll/Pitch: `VELOCITY`
- Yaw: `ANGULAR_VELOCITY`
- Vertical: `VELOCITY`
- Frame: `BODY`

Neutral sticks then mean zero commanded velocity (hover-like behavior), and velocity commands map
naturally to mission execution.

## 8) What is the mission planner math?

**Answer:** Domain `MissionMath` computes haversine leg distance, total distance, duration estimate, and
initial bearing. This logic is pure Kotlin and unit-tested against known coordinate pairs.

## 9) How does mission execution work right now?

**Answer:** `MissionExecutor` is a **simplified closed-loop controller**: for each waypoint it computes
bearing + distance, sends velocity-mode stick commands at fixed cadence, and advances once within
threshold. It always offers Abort -> neutral sticks -> disable virtual stick (hover behavior).

## 10) Why not use DJI native waypoint missions yet?

**Answer:** Deliberate scope choice (ADR-0004). The simplified controller keeps logic visible and
explainable in interviews and runs against the mock for repeatable tests. Production flight systems
should prefer DJI native waypoint missions for robustness.

## 11) What safety layer exists?

**Answer:** Domain `SafetyPolicy` with configurable `SafetyLimits`:

- max altitude AGL
- max distance from home
- min satellites for takeoff
- min battery for takeoff
- command timeout
- connection-loss hover behavior

The same policy is applied in mock, DJI, PX4, and mission execution paths.

## 11a) How does the PX4/MAVLink backend prove the abstraction?

**Answer:** `Px4DroneRepository` is a *second real* flight-stack integration that shares the exact same
`DroneRepository` interface, ViewModels, and UI as mock/DJI. Unlike DJI it needs no proprietary SDK and
no aircraft — it speaks MAVLink over UDP and flies **PX4 SITL**, so telemetry, arm/takeoff/land,
offboard control, and mission upload/run are all exercisable end-to-end on a laptop. PX4-specific
mechanics stay confined to `data/px4/`: `COMMAND_ACK`-mapped results, streamed
`SET_POSITION_TARGET_LOCAL_NED` setpoints (stream-before-mode, stop-stream-as-failsafe), the MAVLink
mission handshake, and abort→Hold (`DO_SET_MODE` AUTO.LOITER). The one real leak this surfaced was in
autonomy ownership (native missions), handled via the optional `NativeMissionRunner` capability rather
than by bloating the base contract.

## 12) What are the known limitations?

- No hardware validation included in this repo run for DJI flight behaviors.
- The PX4 backend is unit-tested over a fake MAVLink transport; a live PX4 SITL end-to-end run is not
  captured in this repo run.
- `isRtkFixed` is currently not derived from a dedicated RTK key.
- Mission execution (app-guided path) is prototype-grade (not a full guidance/control stack).
- No native DJI waypoint mission implementation yet (PX4 does have native missions via MAVLink).
- No production telemetry/command persistence or analytics pipeline.

## 13) If you had two more weeks, what would you do next?

1. Capture a live PX4 SITL end-to-end run (telemetry → arm/takeoff → offboard → mission → abort).
2. Add DJI native waypoint mission path and compare behavior against the prototype controller.
3. Add richer safety rules (battery-under-load model, geofence polygons, preflight checklist UI).
4. Add integration tests around source switching and command timeout/failsafe behavior.
5. Capture real hardware verification videos and benchmark telemetry/control latency.

