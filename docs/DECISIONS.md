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
- **Abstraction-leak log (to be filled as they're found):** _none recorded yet — first candidates
  expected around arming (P05) and offboard streaming-rate semantics (P06)._

<!-- Add new ADRs above this line -->

