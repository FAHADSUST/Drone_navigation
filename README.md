# Drone Nav

A portfolio-grade Android prototype for planning and flying DJI drone missions, built to be
**fully runnable, demoable, and testable with zero drone hardware**.

> **Status:** 🚧 Under construction — Step 00 (repository skeleton). See `CHANGELOG.md` for progress.

---

## Why this project exists

The DJI Mobile SDK (MSDK) V5 has two hard limitations:

1. Its flight **simulator runs on the aircraft itself** — it simulates flight physics/GPS/telemetry
   but still requires a physically connected DJI aircraft + remote controller.
2. MSDK V5 does **not** run on the Android emulator and needs an **arm64-v8a physical device**.

To develop, demo, and test without any of that, every piece of drone state and every command goes
through a single `DroneRepository` interface with two implementations:

| Implementation | Runs on | Purpose |
|---|---|---|
| `MockDroneRepository` | Any Android device, no hardware, no API key | App/UI development, demos, unit tests |
| `DjiDroneRepository` | arm64 device + DJI aircraft | Real SDK integration, aircraft simulator, real flight |

The implementation is chosen in **one place** (DI/factory) and is switchable at runtime from a debug
settings screen.

---

## Quick start (mock mode — no hardware needed)

```bash
git clone <this-repo>
cp local.properties.example local.properties   # set sdk.dir; DRONE_DJI_API_KEY can stay blank
./gradlew :app:assembleDebug                    # or open in Android Studio and Run
```

The app launches to a Compose screen and (from Step 05) shows live mock telemetry. No DJI API key or
aircraft is required for mock mode.

**Toolchain:** Kotlin 2.2.20, AGP 9.1.1, Gradle 9.3.1, Compose BOM 2025.09.01, `compileSdk`/`targetSdk` 37,
`minSdk` 24 (JDK 17 to run Gradle).

## Hardware / DJI mode

TBD — filled in Step 06+. See `docs/SETUP.md`.

---

## Screenshots

TBD — added in Step 15.

---

## Feature status

| Feature | Mock | Hardware verified |
|---|---|---|
| Compose skeleton | ✅ | n/a |
| DJI SDK wired (build only) | ✅ | n/a |
| Domain layer + `DroneRepository` | ✅ (unit-tested) | n/a |
| Mock drone + DI switch point | ✅ (unit-tested) | n/a |
| Telemetry dashboard | ✅ | TBD |
| DJI registration + mock fallback | ✅ | TBD |
| Runtime source switch + MOCK MODE indicator | ✅ (unit-tested) | n/a |
| DJI telemetry via Keys API | ✅ (compiles, leak-free) | TBD (needs aircraft) |
| Aircraft simulator control | ✅ | TBD (needs aircraft) |
| Takeoff / land (state-machine guarded) | ✅ (unit-tested rules) | TBD (needs aircraft) |
| Virtual stick control (joysticks) | ✅ (works on mock) | TBD (needs aircraft) |
| Registration | TBD | TBD |
| Takeoff / land | TBD | TBD |
| Virtual stick control | TBD | TBD |
| Mission planner (maps) | TBD | TBD |
| Mission execution | TBD | TBD |
| Safety layer | TBD | TBD |

---

## Documentation

- [`docs/SETUP.md`](docs/SETUP.md) — DJI account, API key, device requirements, simulator
- [`docs/ARCHITECTURE.md`](docs/ARCHITECTURE.md) — layers, data flow, threading, why the repository abstraction
- [`docs/DJI-SDK-NOTES.md`](docs/DJI-SDK-NOTES.md) — every verified SDK API + source links
- [`docs/DECISIONS.md`](docs/DECISIONS.md) — architecture decision records
- [`docs/GLOSSARY.md`](docs/GLOSSARY.md) — drone terms in plain language
- [`CHANGELOG.md`](CHANGELOG.md) — per-step history

---

## License / attribution

TBD.

