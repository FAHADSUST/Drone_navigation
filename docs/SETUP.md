# Setup

How to build and run Drone Nav in **mock mode** (no hardware) and **DJI mode** (real aircraft).

---

## 1. Prerequisites

- **JDK 17** (required to run AGP 9 / Gradle 9.3.1).
- **Android Studio** with an Android SDK exposing **platform 37** (installed automatically on first build).
- Toolchain: Kotlin 2.2.20, AGP 9.1.1, Gradle 9.3.1, Compose BOM 2025.09.01.

## 2. Mock mode (no hardware, no API key)

```bash
cp local.properties.example local.properties   # set sdk.dir
./gradlew :app:assembleDebug
```

The app builds and runs entirely on the mock repository; `DRONE_DJI_API_KEY` may be left blank.

## 3. Getting a DJI API key

1. Create a DJI developer account at https://developer.dji.com/
2. TBD — register an app, obtain the app key.

## 4. `local.properties`

Copy `local.properties.example` to `local.properties` and set:

- `sdk.dir` — your Android SDK path.
- `DRONE_DJI_API_KEY` — your DJI app key (leave blank for mock-only mode).

`local.properties` is git-ignored; never commit it.

## 5. Device requirements (DJI mode)

- MSDK V5 requires an **arm64-v8a physical device** — it does **not** run on the emulator.
- A physically connected DJI aircraft + remote controller is required even to use the simulator.
- `minSdk`: currently **24** (a common MSDK V5 floor). The exact requirement is verified against the
  SDK in Step 02 and this value updated if needed.

## 6. Android permissions

Every permission and why it is needed. TBD (Step 02).

## 7. Enabling the on-aircraft simulator

The MSDK simulator runs **on the aircraft**: it simulates flight physics, GPS and telemetry so the
drone will not take off, but a real aircraft + controller must still be connected. TBD (Step 09).

## 8. Mock vs simulator vs real flight

| Mode | Hardware needed | What is simulated |
|---|---|---|
| Mock | None | Everything (app-side model) |
| Aircraft simulator | Real aircraft + RC | Flight physics/GPS on the aircraft |
| Real flight | Real aircraft + RC | Nothing |

TBD — details in Step 09.

