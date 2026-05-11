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

TBD — expanded per step.

## Why the repository abstraction exists

TBD — expanded in Step 04. Short version: MSDK V5 needs arm64 hardware + a connected aircraft, so a
swappable data source is the only way to develop and test without a drone.

The boundary is enforced at the **build level**, not just by convention: `domain/` is a separate
pure-Kotlin/JVM Gradle module (`:domain`) that depends only on `kotlinx-coroutines-core`. Neither
`android.*` nor `dji.v5.*` is on its classpath, so it is *impossible* to import them there. This is
what keeps the domain unit-testable off-device and makes the mock possible.

## Module / package map

- **`:domain`** (pure Kotlin/JVM) — `com.studio71.drone_nav.domain`
  - `model/` — value types: `GpsFix`, `Altitude`, `Attitude`, `Velocity`, `Telemetry`, `FlightState`,
    `ConnectionState`, `Waypoint`, `Mission`, `StickCommand`, `CommandResult`/`CommandError`.
  - `DroneRepository` — the single interface all state/commands flow through.
- **`:app`** (Android) — `com.studio71.drone_nav`
  - `MainActivity`, `ui/` (Compose + theme). `data/mock`, `data/dji`, `di/` added in Steps 04–08.

`:app` depends on `:domain` (never the reverse).

## Threading model

TBD — coroutines/Flow, dispatcher choices, telemetry cadence, virtual-stick cadence. (Step 04+)


