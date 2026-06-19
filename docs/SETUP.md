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
2. In the developer center, create a **Mobile SDK** app. Set the **package name** to
   `com.studio71.drone_nav` (must match `applicationId`).
3. Copy the generated **App Key** into `DRONE_DJI_API_KEY` in `local.properties`.

The key is injected into the manifest at build time via the `${DJI_API_KEY}` placeholder on the
`com.dji.sdk.API_KEY` meta-data, and mirrored to `BuildConfig.DJI_API_KEY`.

## 3b. Getting a Google Maps key (mission planner)

1. Create/select a Google Cloud project.
2. Enable **Maps SDK for Android**.
3. Create an API key restricted to your Android app's package/SHA-1.
4. Put it in `GMAP_API_KEY` in `local.properties`.

## 4. `local.properties`

Copy `local.properties.example` to `local.properties` and set:

- `sdk.dir` — your Android SDK path.
- `DRONE_DJI_API_KEY` — your DJI app key (leave blank for mock-only mode).
- `GMAP_API_KEY` — Google Maps Android SDK key for the mission planner (Step 12).

`local.properties` is git-ignored; never commit it.

If `GMAP_API_KEY` is empty, the app still builds/runs and mission planning still works, but map tiles
are blank.

## 5. Device requirements (DJI mode)

- MSDK V5 requires an **arm64-v8a physical device** — it does **not** run on the emulator.
- A physically connected DJI aircraft + remote controller is required even to use the simulator.
- `minSdk`: currently **24** (a common MSDK V5 floor). The exact requirement is verified against the
  SDK in Step 02 and this value updated if needed.

## 6. Android permissions

Declared in `app/src/main/AndroidManifest.xml`. Why each is needed:

| Permission | Why |
|---|---|
| `INTERNET` | SDK registration contacts DJI servers; the aircraft video/telemetry link uses IP. |
| `ACCESS_NETWORK_STATE` | SDK checks connectivity before registration/network calls. |
| `ACCESS_WIFI_STATE` / `CHANGE_WIFI_STATE` | Some aircraft/RC links run over Wi-Fi; SDK inspects/configures it. |
| `ACCESS_COARSE_LOCATION` / `ACCESS_FINE_LOCATION` | Aircraft reports GPS; app shows position and geofences it. Also required for Wi-Fi/BT scanning of the RC link on older Android. |
| `BLUETOOTH` / `BLUETOOTH_ADMIN` (maxSdk 30) | Legacy Bluetooth for RCs that connect over BT (API ≤ 30). |
| `BLUETOOTH_CONNECT` / `BLUETOOTH_SCAN` | Runtime Bluetooth permissions for API 31+. |
| `WAKE_LOCK` | Keep the CPU awake during a flight session so telemetry/streaming isn't suspended. |

USB features (`android.hardware.usb.host`, `usb.accessory`, both `required="false"`) let the remote
controller connect over USB while keeping the app installable on devices without USB host support.

> Core network/location permissions are also declared by the SDK's own manifest and merged in; we
> declare the ones the app itself relies on so runtime-permission requests (Step 06+) are explicit.
> Storage/audio permissions from the DJI *sample* are intentionally omitted — this prototype does not
> record media.

## 7. Enabling the on-aircraft simulator

The MSDK simulator runs **on the aircraft**: it simulates flight physics, GPS and telemetry so the
drone will not take off, but a real aircraft + controller must still be connected.

In the app: **Settings → Aircraft simulator** → set a start latitude/longitude and satellite count →
**Enable**. A green **SIMULATOR ACTIVE** banner appears on the dashboard while it runs; **Disable**
turns it off. The controls only appear when the DJI SDK path is available (arm64 + key + aircraft).

## 8. Mock vs simulator vs real flight

| Mode | Hardware needed | What is simulated |
|---|---|---|
| Mock | None (any phone/emulator) | Everything — the whole drone (`MockDroneRepository`) |
| Aircraft simulator | Real aircraft + RC (arm64) | Flight physics/GPS **on the aircraft**; telemetry is real via Keys API |
| Real flight | Real aircraft + RC (arm64) | Nothing |

**Mock ≠ simulator.** Mock needs no hardware and is for development/demos/tests. The simulator needs a
real connected aircraft and is a crash-avoidance tool for testing real SDK control safely indoors.

## 9. Safety limits (Step 14)

The centralized domain safety policy (`domain/SafetyPolicy`) currently enforces:

- max altitude AGL: `120 m`
- max distance from home: `250 m`
- minimum satellites before takeoff: `10`
- minimum battery before takeoff: `20%`
- hard command timeout: `5000 ms`
- connection-loss behavior: stop sending sticks, send neutral, hover

These defaults are intentionally conservative for prototype demos; tune them with care when testing on
real hardware.

