# Decisions (ADRs)

Short architecture decision records. One entry per significant choice:
**decision → alternatives considered → rationale.**

---

## ADR-0001 — Swappable `DroneRepository` as the core abstraction

- **Status:** Accepted (Step 00, implemented from Step 03).
- **Decision:** All drone state/commands flow through a single `DroneRepository` interface with
  `MockDroneRepository` and `DjiDroneRepository` implementations.
- **Alternatives considered:** Call the DJI SDK directly from ViewModels; wrap only parts of it.
- **Rationale:** MSDK V5 requires arm64 hardware + a connected aircraft even for its simulator, so a
  swappable data source is the only way to develop, demo, and unit-test with no hardware. It also
  keeps `domain/` free of `dji.v5.*` imports.

## ADR-0002 — Build configuration for MSDK V5 compatibility

- **Status:** Accepted (Step 01).
- **Decision:** Jetpack Compose + Material 3; Kotlin 2.2.20 via AGP 9's built-in Kotlin support (no
  separate `kotlin-android` plugin); `compileSdk`/`targetSdk` 37; `minSdk` 24; `abiFilters "arm64-v8a"`;
  `multiDexEnabled true`.
- **Alternatives considered:** Keep the View/XML scaffold; apply the standalone Kotlin Gradle plugin;
  support all ABIs.
- **Rationale:** Compose pairs cleanly with the MVVM + StateFlow design. AGP 9 bundles Kotlin, so
  applying `kotlin-android` is now an error. `arm64-v8a` and multidex are set now because MSDK V5 only
  runs on arm64 devices and its method count needs multidex — cheaper to bake in early. `minSdk` 24 is
  provisional and reconciled with the SDK in Step 02.

## ADR-0003 — Dependency injection approach (Hilt vs service locator)

- **Status:** Accepted (Step 04).
- **Decision:** A hand-rolled service locator (`di/ServiceLocator` + `di/AppContainer`) with a single
  `createRepository(DataSource)` switch point, instead of Hilt.
- **Alternatives considered:** Hilt (+KSP), Koin.
- **Rationale:** On bleeding-edge AGP 9 / Kotlin 2.2, adding an annotation processor is a version-
  compatibility risk for little gain in a small prototype. A service locator keeps DI to one tiny,
  easily-explained place — which is exactly the mock↔DJI switch the project is about. If the app grew,
  Hilt would be the natural next step; the single switch point makes that migration mechanical.

## ADR-0004 — Simplified mission controller vs native waypoint mission API

- **Status:** Accepted (Step 13).
- **Decision:** Execute missions in-app with a simplified controller (`MissionExecutor`) that computes
  bearing + distance to each waypoint and drives virtual-stick velocity commands at fixed cadence,
  with an always-available Abort → hover.
- **Alternatives considered:** Use DJI's native waypoint-mission API immediately.
- **Rationale:** The simplified controller keeps mission behavior in app-owned code that's easy to
  inspect, explain, and unit-test against the mock. This is a deliberate prototype scope choice for
  interview clarity, not an oversight. Production systems should prefer the SDK's native mission API
  for robustness, firmware integration, and validated edge-case handling.

## ADR-0005 — Mission planner data model and persistence

- **Status:** Accepted (Step 12).
- **Decision:** Store missions as WGS84 waypoint lists (`Mission`/`Waypoint`) and compute distances in
  `domain/` with haversine (`MissionMath`). Persist missions as local JSON (`MissionStore`) keyed by
  mission name in app-private storage.
- **Alternatives considered:** Use projected local metres everywhere; use Room/SQL; use kotlinx
  serialization plugin across modules.
- **Rationale:** WGS84 lat/lon is the native coordinate language of maps and DJI telemetry, so it keeps
  planner data interoperable. Haversine in `domain/` is deterministic and unit-testable. A simple JSON
  file keeps step-12 scope small and inspectable while still proving save/load behavior end-to-end.

## ADR-0006 — Centralized safety policy in the domain layer

- **Status:** Accepted (Step 14).
- **Decision:** Put all operational safety checks in `domain/SafetyPolicy` with configurable
  `SafetyLimits`: max altitude, max distance from home, minimum satellites before takeoff, minimum
  battery before takeoff, connection-loss hover behavior, and hard command timeout.
- **Alternatives considered:** Keep safety checks ad-hoc inside each repository/feature.
- **Rationale:** One policy shared by mock, DJI, and mission execution removes backend drift and makes
  safety behavior unit-testable off-device. Repositories stay as adapters that apply the same rules.

## ADR-0007 — Add a second flight-control backend (PX4 / MAVLink) behind the same `DroneRepository`

- **Status:** Accepted (Step P00; implementation begins P01+).
- **Decision:** Implement the existing `DroneRepository` interface a **third** time against **PX4**
  firmware over the **MAVLink** protocol, alongside `MockDroneRepository` and `DjiDroneRepository`.
  MAVLink stays confined to `data/px4/`; `domain/` must gain **no** MAVLink imports, mirroring the
  DJI boundary. Development targets **PX4 SITL** (Gazebo) so the whole track is hardware-free.
- **Alternatives considered:** (a) A second, PX4-specific interface — rejected: it would defeat the
  purpose of proving the abstraction. (b) MAVSDK's high-level API as the "backend interface" —
  deferred to the P01 library evaluation.
- **Rationale:** Re-implementing the *same* interface against an independent stack is the strongest
  possible test of the abstraction: wherever the ViewModels/dashboard/planner need changes, that is a
  concrete DJI-specific **leak** worth documenting. PX4 SITL removes the hardware/emulator limits that
  constrain the DJI path, so this backend can always be demoed live.
- **Abstraction-leak log (to be filled as they're found):**
  - **P03 — none.** All PX4 telemetry (position, altitude, attitude, velocity, GPS fix, battery)
    decoded cleanly into the existing `Telemetry`/`GpsFix`/`Altitude`/`Attitude`/`Velocity` models with
    **no domain change** — the only adaptation was unit/frame conversion inside `data/px4/`. First real
    leak candidates still expected around arming (P05) and offboard streaming-rate semantics (P06).
  - **P04 — one minor UI leak (cosmetic, in debug settings only).** The **telemetry dashboard and
    `TelemetryViewModel` needed no change** — they bind to the `DroneRepository` interface via
    `RepositorySwitch`, so selecting PX4 lit up the unchanged dashboard with live SITL data. The one
    place that had baked in a DJI assumption was the settings source-picker label:
    `if (candidate == DataSource.MOCK) "Mock" else "DJI aircraft"` assumed exactly `{MOCK, DJI}` and
    would have mislabelled PX4 as "DJI aircraft". **Fix:** replaced with an exhaustive `when`. The
    enum-exhaustive `when`s in `AppContainer` (`createRepository`/`isSourceAvailable`) and
    `SettingsViewModel.subtitle` are compile-enforced extension points, not leaks — adding a source is
    supposed to touch exactly those. Net: the core abstraction held; the only real leak was a two-way
    label assumption in the debug UI.
  - **P05 — one domain change (documented leak): `FlightState.Armed` added.** The original `FlightState`
    was modelled on DJI, which **hides arming**, so it had no armed-on-ground state. PX4 exposes arming
    as an explicit, safety-critical step, so the domain gained `Armed` (purely additive — mock and DJI
    never enter it; their `when`s are statements, so nothing broke; the dashboard renders `FlightState`
    generically, so no UI change). Also: `FlightRules.canTakeOff` now allows `Armed`, and
    `CommandError.SdkError`'s doc was generalised from "DJI implementation only" to "DJI or PX4" (a
    stale-comment leak). This is exactly the kind of finding the track is meant to surface: re-modelling
    against PX4 revealed a DJI-shaped hole in the shared state machine.
  - **P06 — none.** The existing `StickCommand` and the **on-screen joystick UI drove PX4 offboard
    unchanged** — the same normalised `[-1,1]` axes map to streamed body-frame velocity setpoints. The
    PX4-specific parts (stream-before-mode, the ~2 Hz minimum rate, `MAV_FRAME_BODY_NED`, and
    stream-stop-as-failsafe) are all confined to `data/px4/offboard/`. So the control abstraction held;
    the protocol differences stayed a detail of the backend, exactly as intended.
  - **P07 — one planner-layer leak.** `DroneRepository` intentionally had no mission upload/start API
    (it was shaped around manual commands + telemetry), so the planner could only run the in-app
    `MissionExecutor`. PX4 mission protocol needs a distinct flow (upload handshakes + stack-reported
    progress), so the planner now checks an optional `NativeMissionRunner` capability and uses it when
    present. This is a real finding: the original abstraction covered command-level control well, but it
    did not model autonomy ownership (app-guided vs flight-stack-guided).
  - **P08 — the domain abstraction held, but tests exposed one lifecycle bug.** Applying the shared
    domain safety rules to PX4 (takeoff battery/satellite checks, stick altitude/distance checks,
    explicit connection-loss handling during offboard) needed only backend-internal changes in
    `data/px4/`: safety policy stayed shared in `domain/`, while PX4-specific rejection/abort mechanics
    remained protocol details. Writing the offboard safety tests surfaced a real coroutine-scope leak:
    `Px4DroneRepository` built its `repoScope` from a parent-less `SupervisorJob()`, so the 20 Hz
    offboard setpoint-streaming loop was **not** a child of the injected scope and outlived parent
    cancellation. Fixed by parenting the job to the injected scope (`SupervisorJob(scope…​[Job])`), so
    structured-concurrency teardown now also stops the stream loop (`dispose()` still cancels it too).

## ADR-0008 — MAVLink library choice: mavlink-kotlin

- **Status:** Accepted (Step P01).
- **Decision:** Use **`com.divpundir.mavlink` (mavlink-kotlin)** `1.2.15` for the PX4 backend.
- **Alternatives considered:**

  | Library | Language / style | Raw message access | UDP built in | Weight | Notes |
  |---|---|---|---|---|---|
  | **mavlink-kotlin** (`com.divpundir.mavlink`) | Kotlin-native, coroutine-friendly, unsigned types | ✅ full (`MavFrame` / typed `MavMessage`) | ✅ `connection-udp` (`UdpClient`/`UdpServer`) | light (pure JVM/KMP, no native) | Generated typed messages + explicit `sendV1/V2`; matches the app's Kotlin/coroutines/Flow stack. |
  | dronefleet (`io.dronefleet.mavlink`) | Mature Java | ✅ full | ⚠️ stream-based; wrap a `DatagramSocket` yourself | light | Solid, but Java-idiomatic and you hand-roll UDP framing. |
  | MAVSDK-Java | High-level plugin API | ❌ hides raw messages | via bundled `mavsdk_server` | heavy (ships a **native binary** per ABI) | Great for apps that want "takeoff()" not messages — the opposite of this track's goal, and awkward to bundle in an APK. |

- **Rationale:** The track's explicit aim is to *see the protocol*, so a high-level SDK (MAVSDK) that
  hides raw messages is disqualified despite its convenience. Between the two raw-access libraries,
  mavlink-kotlin is the lightest fit for this codebase: Kotlin-native with `suspend`/Flow ergonomics,
  first-class unsigned types (MAVLink is full of `uint8`/`uint16`), generated typed message classes,
  **and a ready-made `connection-udp` module** — so no native binary and no hand-rolled UDP framing.
  Verified concretely in P01: the spike compiles against `1.2.15` and a loopback run decodes real
  heartbeats over UDP.
- **Follow-ups / risks:** message send methods are inline-value-class based (`sendV1(UByte, UByte, T)`),
  so the `data/px4/` layer will wrap them behind the domain-facing repository. If a future need for
  MAVSDK's higher-level mission/offboard helpers appears, it can sit *behind* the same
  `DroneRepository` without disturbing the domain.

## ADR-0009 — Two autonomy paths: app-guided executor and stack-native mission protocol

- **Status:** Accepted (Step P07).
- **Decision:** Keep the existing app-guided `MissionExecutor` path over `DroneRepository` for broad
  backend coverage, and add an **optional** `NativeMissionRunner` capability for backends that can
  upload/start missions natively (PX4 MAVLink mission protocol).
- **Alternatives considered:**
  1. Expand `DroneRepository` with mission-upload/start/abort APIs for every backend.
  2. Keep only `MissionExecutor` and never expose stack-native missions.
- **Rationale:** The two autonomy ownership models are materially different and both worth preserving:
  app-guided execution is transparent and backend-agnostic; stack-native execution is how PX4 missions
  are flown in production. Making native mission optional avoids forcing impossible promises on backends
  that don't support it while still letting the planner use the stronger path when present.

<!-- Add new ADRs above this line -->
