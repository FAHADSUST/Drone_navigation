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

TBD — filled in Step 01.

## Hardware / DJI mode

TBD — filled in Step 06+. See `docs/SETUP.md`.

---

## Screenshots

TBD — added in Step 15.

---

## Feature status

| Feature | Mock | Hardware verified |
|---|---|---|
| Telemetry dashboard | TBD | TBD |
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

