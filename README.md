# Drone Nav

A portfolio-grade Android prototype for planning and flying drone missions, built to be
**fully runnable, demoable, and testable with zero drone hardware**. It targets two real flight
stacks — **DJI MSDK V5** and **PX4 over MAVLink** — behind a single domain boundary.

> **Status:** ✅ Prototype complete through Step 15 (DJI track) and Step P08 (PX4/MAVLink track).

---

## Why this project exists

The DJI Mobile SDK (MSDK) V5 has two hard limitations:

1. Its flight **simulator runs on the aircraft itself** — it simulates flight physics/GPS/telemetry
   but still requires a physically connected DJI aircraft + remote controller.
2. MSDK V5 does **not** run on the Android emulator and needs an **arm64-v8a physical device**.

To develop, demo, and test without any of that, every piece of drone state and every command goes
through a single `DroneRepository` interface with three implementations:

| Implementation | Runs on | Purpose |
|---|---|---|
| `MockDroneRepository` | Any Android device, no hardware, no API key | App/UI development, demos, unit tests |
| `DjiDroneRepository` | arm64 device + DJI aircraft | Real DJI SDK integration, aircraft simulator, real flight |
| `Px4DroneRepository` | Any Android device + a reachable PX4 endpoint | Real flight-stack integration over MAVLink, hardware-free against **PX4 SITL** |

The `Px4DroneRepository` is a second *real* integration that — unlike DJI — needs **no proprietary SDK
and no aircraft**: it speaks MAVLink over UDP and can fly the open-source **PX4 SITL** simulator, so the
full command/telemetry/mission/offboard path is exercisable end-to-end on a laptop. This is the
strongest evidence that the `DroneRepository` abstraction genuinely isolates flight-stack specifics.

The implementation is chosen in **one place** (DI/factory) and is switchable at runtime from a debug
settings screen.

---

## Quick start (mock mode — no hardware needed)

```bash
git clone <this-repo>
cp local.properties.example local.properties   # set sdk.dir; keys can stay blank for mock mode
./gradlew :app:assembleDebug                    # or open in Android Studio and Run
```

The app launches to a Compose screen and (from Step 05) shows live mock telemetry. No DJI API key or
aircraft is required for mock mode.

**Toolchain:** Kotlin 2.2.20, AGP 9.1.1, Gradle 9.3.1, Compose BOM 2025.09.01, `compileSdk`/`targetSdk` 37,
`minSdk` 24 (JDK 17 to run Gradle).

## Hardware / DJI mode

For real DJI integration, use an **arm64-v8a physical Android device** with a connected aircraft + RC.
The app supports runtime source switching in Settings:

- `Mock` — no hardware required (works on emulator/phone)
- `DJI` — real SDK path (registration, telemetry, simulator, takeoff/land, virtual stick)
- `PX4` — real MAVLink path against PX4 (see below); no DJI SDK or aircraft required

Full setup is documented in `docs/SETUP.md`.

## PX4 / MAVLink mode (no aircraft, no SDK)

The `PX4` source connects to any MAVLink endpoint over UDP — typically **PX4 SITL** running on your
machine. Point Settings at the SITL host/port (defaults target the Android-emulator → host loopback,
`10.0.2.2:14550`) and the app streams real telemetry, arms/takes off/lands, flies offboard "virtual
stick", and uploads/runs missions — all through the same UI as mock and DJI.

Setup and a one-command SITL launcher live in `docs/PX4-SETUP.md`; the MAVLink message/command mapping
is documented in `docs/MAVLINK-NOTES.md`.

To verify the whole flight path hardware-free, `tools/mavlink-spike/` has a **headless end-to-end
scenario** (`./gradlew run --args="scenario <host> <port>"`) that flies discover → arm → takeoff →
offboard → mission → abort→hold → land against a live SITL and prints a PASS/FAIL transcript — see
`docs/PX4-SETUP.md` §8.

---

## Screenshots

Mock-mode telemetry dashboard:

![Telemetry dashboard](docs/media/dashboard.svg)

Mission planner + waypoint editing:

![Mission planner](docs/media/planner.svg)

Virtual-stick control screen:

![Control screen](docs/media/control.svg)

Mission execution progress + abort:

![Mission execution](docs/media/mission-progress.svg)

---

## Feature status

| Feature | Mock | Hardware verified |
|---|---|---|
| Compose skeleton | ✅ | n/a |
| DJI SDK wired (build survives SDK) | ✅ | n/a |
| Domain layer + `DroneRepository` | ✅ (unit-tested) | n/a |
| Mock drone + DI switch point | ✅ (unit-tested) | n/a |
| Telemetry dashboard | ✅ | Not hardware-validated in this repo run |
| DJI registration + mock fallback | ✅ | Not hardware-validated in this repo run |
| Runtime source switch + MOCK MODE indicator | ✅ (unit-tested) | n/a |
| DJI telemetry via Keys API | ✅ (compiles, leak-free) | Not hardware-validated in this repo run |
| Aircraft simulator control | ✅ | Not hardware-validated in this repo run |
| Takeoff / land (state-machine guarded) | ✅ (rules unit-tested) | Not hardware-validated in this repo run |
| Virtual stick control (joysticks) | ✅ (works on mock) | Not hardware-validated in this repo run |
| Mission planner (map + persistence + mission math) | ✅ (domain math unit-tested) | n/a |
| Mission execution (simplified controller) | ✅ (mock end-to-end tested) | Not hardware-validated in this repo run |
| Safety layer (limits + timeout + connection-loss hover) | ✅ (domain policy unit-tested) | Not hardware-validated in this repo run |

### PX4 / MAVLink backend (Steps P00–P08)

Runs hardware-free against **PX4 SITL**; every row is exercised by unit tests over a fake MAVLink
transport, and the path is designed to run end-to-end against a live SITL.

| Feature | Status |
|---|---|
| MAVLink UDP transport + heartbeat-driven connection state (P02) | ✅ (unit-tested) |
| Telemetry decode into shared domain `Telemetry` (P03) | ✅ (unit-tested) |
| `Px4DroneRepository` as third runtime-switchable DI source (P04) | ✅ (unit-tested) |
| Arm → takeoff / land with `COMMAND_ACK` mapping (P05) | ✅ (unit-tested) |
| Offboard control ("virtual stick") via streamed setpoints (P06) | ✅ (unit-tested) |
| Native mission upload + run via MAVLink mission protocol (P07) | ✅ (unit-tested) |
| Safety + failsafe parity (prechecks, stick limits, abort→hold) (P08) | ✅ (unit-tested) |

---

## Documentation

- [`docs/SETUP.md`](docs/SETUP.md) — DJI account, API key, device requirements, simulator
- [`docs/PX4-SETUP.md`](docs/PX4-SETUP.md) — PX4 SITL setup + one-command launcher for the MAVLink backend
- [`docs/ARCHITECTURE.md`](docs/ARCHITECTURE.md) — layers, data flow, threading, why the repository abstraction
- [`docs/DJI-SDK-NOTES.md`](docs/DJI-SDK-NOTES.md) — every verified SDK API + source links
- [`docs/MAVLINK-NOTES.md`](docs/MAVLINK-NOTES.md) — MAVLink message/command mapping for the PX4 backend
- [`docs/DECISIONS.md`](docs/DECISIONS.md) — architecture decision records
- [`docs/GLOSSARY.md`](docs/GLOSSARY.md) — drone terms in plain language
- [`docs/INTERVIEW-NOTES.md`](docs/INTERVIEW-NOTES.md) — Q&A notes for technical interviews
- [`CHANGELOG.md`](CHANGELOG.md) — per-step history

---

## License / attribution

This project is licensed under the **MIT License** — free to use, modify, and
distribute for both **personal and commercial** purposes, provided the copyright
notice is retained. See [`LICENSE`](LICENSE) for the full text.

© 2026 FAHADSUST

