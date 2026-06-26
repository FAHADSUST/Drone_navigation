# `tools/mavlink-spike/` — MAVLink/UDP connectivity spike (step P01)

A tiny **JVM console** harness (no Android) that proves the MAVLink pipe to PX4 SITL works
**before** any app code exists. It:

1. opens a UDP socket to SITL,
2. streams a **GCS heartbeat at 1 Hz** ("send first" — PX4 won't stream back until it hears you),
3. decodes every inbound frame and prints each **message type with its rate**,
4. announces **target-system discovery** on the first vehicle heartbeat.

It is a **standalone Gradle project** — deliberately *not* included in the Android app's build
(`settings.gradle.kts` at the repo root does not reference it), so it can never affect the app.

Library: **mavlink-kotlin** (`com.divpundir.mavlink`) — see `docs/DECISIONS.md` ADR-0008 for why.

## Run it

Start PX4 SITL first (see [`docs/PX4-SETUP.md`](../../docs/PX4-SETUP.md)), then:

```bash
# from tools/mavlink-spike/
./gradlew run --args="client 127.0.0.1 14550"      # Linux/macOS/WSL2
```

```powershell
# Windows PowerShell
.\gradlew.bat run --args="client 127.0.0.1 14550"
```

### CLI

```
mavlink-spike [client <host> <port> | server <port>] [--interval <ms>]
```

| Argument | Default | Meaning |
|---|---|---|
| `client <host> <port>` | `127.0.0.1 14550` | Send to / receive from a fixed peer (connects to PX4's GCS or offboard port). |
| `server <port>` | — | Bind and **listen**; learn the peer from its first packet (MAVSDK-style `udpin`). |
| `--interval <ms>` | `2000` | How often to print the rate report. |

**Which to use with SITL?** Try `client 127.0.0.1 14550` first (the GCS link). If nothing arrives,
PX4's port may differ by version — run `mavlink status` in the `pxh>` console and try `14540`
(offboard/API link) or `server` mode. Record what works in `docs/PX4-SETUP.md`.

## Connect semantics (verified during P01)

- **Client mode** connects to the peer and **fails fast** if nothing is listening (loopback returns
  ICMP *port unreachable*, surfaced as `IOException`). Good when SITL is already up.
- **Server mode** binds, then **blocks in `connect()` until the first inbound datagram** (it must learn
  the remote address before it can reply). Good for "listen and wait for SITL".

## Example output (loopback self-test, no SITL)

Running a `server` instance and pointing a `client` instance at it proves the full
encode → UDP → decode → rate-report path end-to-end:

```
Socket open. Streaming GCS heartbeats at 1 Hz; waiting for inbound MAVLink…
---- 18:38:20   total=1 ----
  Heartbeat                         1.0 Hz  (1)
---- 18:38:22   total=4 ----
  Heartbeat                         2.0 Hz  (2)
```

Against a live SITL you additionally see `>> Discovered MAVLink system: sysId=1 …` and a spread of
telemetry messages (`Attitude`, `GlobalPositionInt`, `SysStatus`, `GpsRawInt`, …) at their stream
rates.

