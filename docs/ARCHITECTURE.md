# Architecture

How Drone Nav is structured and why.

---

## The one rule

**`domain/` must not import anything from `dji.v5.*`.** The DJI SDK is a detail confined to
`data/dji/`. This is what makes the mock possible and the domain testable, and it is the single most
important thing to be able to explain about this codebase.

---

## Layers

```
ui/           Compose screens + ViewModels (telemetry, control, planner, settings)
domain/       Pure Kotlin: models, DroneRepository interface, mission math, safety rules
data/
  dji/        DjiDroneRepository, KeyManager listeners, VirtualStick, Simulator, registration
  mock/       MockDroneRepository — simulated physics, deterministic and testable
di/           Single place where the repository implementation is chosen
```

## Data flow

```
Compose UI  ←—StateFlow—  ViewModel  ←—Flow—  DroneRepository  ←—  { Mock | Dji }
```

Concretely (Step 05): `DashboardScreen` collects `TelemetryViewModel.uiState` via
`collectAsStateWithLifecycle`. The ViewModel `combine`s the repository's `telemetry`, `flightState`
and `connection` Flows (plus a transient message channel) into one `DashboardUiState` and exposes it
with `stateIn(..., WhileSubscribed(5s))`. Commands (`takeOff`/`land`) run in `viewModelScope` and
surface `CommandResult.Failure` messages via a snackbar. The UI depends only on the domain interface —
it cannot tell mock from DJI.

## Why the repository abstraction exists

MSDK V5 needs arm64 hardware + a connected aircraft, so a swappable data source is the only practical
way to develop and test without a drone. The same UI + domain logic can run against either source.

The boundary is enforced at the **build level**, not just by convention: `domain/` is a separate
pure-Kotlin/JVM Gradle module (`:domain`) that depends only on `kotlinx-coroutines-core`. Neither
`android.*` nor `dji.v5.*` is on its classpath, so it is *impossible* to import them there. This is
what keeps the domain unit-testable off-device and makes the mock possible.

## Module / package map

- **`:domain`** (pure Kotlin/JVM) — `com.studio71.drone_nav.domain`
  - `model/` — value types: `GpsFix`, `Altitude`, `Attitude`, `Velocity`, `Telemetry`, `FlightState`,
    `ConnectionState`, `Waypoint`, `Mission`, `StickCommand`, `CommandResult`/`CommandError`.
  - `MissionMath` — haversine leg/total distance + duration estimate (unit-tested).
  - `SafetyPolicy`/`SafetyLimits` — centralized guardrails (altitude, distance-from-home,
    min-sat/min-battery takeoff checks, connection-loss hover signal, hard command timeout).
  - `DroneRepository` — the single interface all state/commands flow through.
- **`:app`** (Android) — `com.studio71.drone_nav`
  - `MainActivity`, `DroneNavApp` (DI init), `ui/` (Compose + theme).
  - `ui/telemetry/` — `TelemetryViewModel`, `DashboardScreen`, `AttitudeIndicator` (artificial
    horizon + compass).
  - `ui/control/` — virtual-stick controls (joysticks + pulses).
  - `ui/planner/` — map planner + waypoint editor + mission stats + mission-execution progress.
  - `mission/` — `MissionExecutor` (simplified waypoint follower over `DroneRepository`).
  - `data/mock/` — `MockDroneRepository`; `data/mission/` — local JSON `MissionStore`.
  - `di/` — `ServiceLocator`/`AppContainer`.
  - `data/dji/` — registration, telemetry keys, simulator, takeoff/land, virtual stick.

`:app` depends on `:domain` (never the reverse).

## Threading model

- **One switch point.** `di/AppContainer` builds the concrete `DroneRepository`. `RepositorySwitch`
  holds the active one as a `StateFlow<DroneRepository>` and swaps it at runtime; the choice persists
  via `SettingsStore`. `TelemetryViewModel` `flatMapLatest`es over the active repository, so switching
  sources rebinds every collector automatically. A source is only built when `isSourceAvailable` is
  true, so a missing DJI implementation/hardware can never crash the switch.
- **App scope.** `AppContainer.appScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)` owns
  long-lived background work (the mock's physics loop, later the DJI listeners). Cancelled only with
  the process.
- **Mock cadence.** `MockDroneRepository` runs a `while (isActive) { delay(tick); step(dt); emit }`
  loop at ~10 Hz. It advances the model by a **fixed `dt` = tick** (not wall-clock), so behaviour is
  reproducible. State is exposed as `StateFlow`s.
- **Determinism / testability.** The scope, tick interval and time source are injected. Unit tests
  pass `runTest`'s `backgroundScope` + virtual time, so a full takeoff→move→land cycle runs in
  milliseconds with no real delays.
- **No data races.** Physics numbers are mutated only inside the loop; commands hand off via
  `StateFlow` (flight state) and `@Volatile` fields (latest stick, virtual-stick flag).
- **Mission execution cadence.** `MissionExecutor` runs at a fixed cadence (100 ms) and sends
  velocity-mode stick commands until each waypoint is within threshold, then advances. Abort is
  cooperative and always available; it sends neutral sticks and releases virtual-stick control.


