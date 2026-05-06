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

TBD — expanded in Step 03/04. Short version: MSDK V5 needs arm64 hardware + a connected aircraft,
so a swappable data source is the only way to develop and test without a drone.

## Threading model

TBD — coroutines/Flow, dispatcher choices, telemetry cadence, virtual-stick cadence. (Step 04+)

## Module / package map

Single Gradle module (`:app`) for now; packages mirror the target layers under
`com.studio71.drone_nav`:

- `MainActivity` — Compose entry point.
- `ui/` — Compose screens (`HelloScreen`) and `ui/theme/` (Material 3 theme). ViewModels added from Step 05.
- `domain/`, `data/dji/`, `data/mock/`, `di/` — created in Steps 03–07.

TBD — expanded as packages are created.

