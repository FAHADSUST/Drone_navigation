# PX4 SITL setup — from zero to an autonomous mission

This guide gets you a **hardware-free** PX4 flight stack running and flying an autonomous mission,
first from QGroundControl (this step, **P00**), and later from the app (steps P02+).

> **Scope of P00:** environment + reference ground station only. No app code, no MAVLink library
> yet. The goal is that anyone can go **from zero to an autonomous QGroundControl mission**, so that
> later steps have a known-good target to talk to.

---

## 0. Why this exists (the one-paragraph version)

The DJI backend needs a physical arm64 aircraft even to use its simulator. PX4 is the opposite:
**PX4-Autopilot** is open-source flight-control firmware, and **SITL** ("Software In The Loop") runs
that exact firmware as a plain process on your laptop, wired to a physics simulator (Gazebo). It
speaks **MAVLink** over UDP — the same protocol a real PX4 vehicle uses. So you can develop, demo and
fly missions with **no hardware and no emulator restrictions**. See the Glossary for SITL / GCS /
MAVLink definitions.

---

## 1. Platform: Linux, macOS, or Windows + WSL2

PX4 SITL builds on **Linux or macOS only**. This repo is developed on **Windows**, so the assumed
setup is:

```
┌─────────────────────────── Windows host ───────────────────────────┐
│                                                                     │
│   Android emulator (the app)          WSL2 Ubuntu                   │
│        └── MAVLink/UDP ─────────────────►  PX4 SITL + Gazebo        │
│                                            QGroundControl (or on    │
│                                            Windows side)            │
└─────────────────────────────────────────────────────────────────────┘
```

If you have a native Linux box, ignore the WSL2-specific notes and everything is simpler
(everything is on one host, `127.0.0.1`).

### Installing WSL2 (Windows only)

```powershell
wsl --install -d Ubuntu     # then reboot if prompted
wsl --update
```

Use **WSL2** (not WSL1) — check with `wsl -l -v`. WSL2 gives you a real Linux kernel, which the
simulator needs.

---

## 2. Install PX4 + toolchain

Inside WSL2 / Linux / macOS:

```bash
cd tools/px4          # from this repo, or copy the scripts out
./setup.sh
```

`setup.sh` performs the official steps:

```bash
git clone https://github.com/PX4/PX4-Autopilot.git --recursive
bash PX4-Autopilot/Tools/setup/ubuntu.sh     # macOS: Tools/setup/macos.sh
```

The clone is **recursive** on purpose — PX4 pulls a lot of submodules (mavlink, gz-sim assets, etc.),
and a non-recursive clone will fail to build. The setup script installs the compiler toolchain and
the Gazebo simulator dependencies. Budget **several GB** and **15–30 min**. Log out / restart the
shell afterwards so the new `dialout` group and PATH changes take effect.

---

## 3. Launch SITL

```bash
cd tools/px4
./run_sitl.sh          # runs: make px4_sitl gz_x500  (in the PX4 checkout)
```

### Which simulator target?

PX4's simulator targets **have changed across versions** — this is a common source of stale tutorials:

| Target | Simulator | Status |
|---|---|---|
| `gz_x500` | **new Gazebo** (`gz-sim`, formerly Ignition) | Current default for PX4 v1.14+/main |
| `gazebo-classic_iris` | Gazebo **Classic** | Older; being phased out |
| `jmavsim_iris` | jMAVSim (lightweight Java sim) | Legacy, still handy for quick checks |

We use **`gz_x500`** (the x500 quadcopter in new Gazebo). Confirm the exact target list for *your*
checkout with:

```bash
cd ~/PX4-Autopilot
make px4_sitl list_config_targets
```

The first build is slow (compiling the firmware). When it finishes you get the **`pxh>`** console and
a Gazebo window with the drone on the ground.

### Console smoke test

From the `pxh>` prompt:

```text
pxh> commander takeoff     # arms and climbs to the takeoff altitude
pxh> commander land        # descends and disarms
```

You should see the drone move in Gazebo. `commander` is PX4's high-level command shell; `takeoff`
implicitly **arms** the vehicle first (arming is explained fully in step P05).

---

## 4. Set the simulated home position

PX4 SITL reads the home position from environment variables **before** `make`:

```bash
export PX4_HOME_LAT=47.397742     # degrees
export PX4_HOME_LON=8.545594      # degrees
export PX4_HOME_ALT=488.0         # metres MSL
./run_sitl.sh
```

- The **default** home is Zurich (`47.397742, 8.545594, 488.0`) — PX4's long-standing built-in
  default, which is why so many PX4 tutorials show a drone in Switzerland.
- Set these to match wherever your mission planner draws waypoints, so the app's map and the
  simulated GPS agree.
- "Home position" is the reference origin the flight controller records at arm/takeoff; it's also
  where **Return-to-Launch** goes. (See Glossary → *home position*.)

---

## 5. Connect QGroundControl (the reference GCS)

**QGroundControl (QGC)** is the reference ground station. We use it in this track as an **oracle**:
if the app disagrees with QGC about telemetry, mode or mission progress, the app is wrong.

1. Download QGC (AppImage on Linux, `.exe`/`.dmg` on Windows/macOS) from
   <https://qgroundcontrol.com/downloads/>.
2. Start SITL **first**, then start QGC. QGC listens on **UDP 14550** and PX4 SITL streams telemetry
   there by default, so it **auto-connects** — you should see the vehicle, a live HUD, and a map.
3. **WSL2 note:** if QGC runs on the **Windows** side while SITL runs in WSL2, auto-discovery may not
   cross the WSL2 network boundary. Easiest fix: **run QGC inside WSL2** too (WSLg shows the GUI), so
   everything is on one host. Cross-boundary connectivity is covered in §7 and finalised in step P02.

### Fly an autonomous mission in QGC

1. Switch to **Plan** view.
2. Click on the map to drop **waypoints**; set an altitude per waypoint. Add a Takeoff item at the
   start and (optionally) a Land/RTL at the end.
3. Click **Upload** — QGC sends the mission to PX4 via the **MAVLink mission protocol**
   (count → items → ack). This is the exact protocol the app will implement in step P07.
4. Back in **Fly** view, click **Start Mission**. The **flight stack executes the mission itself** —
   the GCS only monitors. Watch the drone fly the route in Gazebo and the progress advance in QGC.

**This is the P00 "done" bar:** you have flown an autonomous mission end-to-end with zero app code.

---

## 6. UDP ports PX4 SITL exposes

MAVLink over UDP is how everything connects. PX4's **official Simulation docs** describe these ports;
they are the ones the app and the P01 spike will target:

| Port | Transport | Purpose |
|---|---|---|
| **14550** | UDP | **GCS link** — QGroundControl listens here; PX4 SITL streams telemetry to it. |
| **14540** | UDP | **Offboard / onboard API link** — for MAVSDK, MAVROS, and *our app's offboard control* (step P06). |
| **4560** | TCP | **Simulator bridge** — PX4 ↔ Gazebo (sensor/actuator data). Not MAVLink; you never connect the app here. |

> **Verify on your machine — do not trust this table blindly.** Port assignments can differ by PX4
> version and by how many MAVLink instances the startup script spawns. From the `pxh>` console run:
>
> ```text
> pxh> mavlink status
> ```
>
> and read off the **local** and **remote** UDP ports for each MAVLink instance. Record what you
> actually observe here:
>
> ```
> (fill in after running `mavlink status` on your setup)
>   GCS instance      → local: 14550  remote: ____
>   Onboard/offboard  → local: 14540  remote: ____
> ```
>
> This "observe, then record" step is deliberately left open because **P00 was authored without a
> live SITL run on the Windows CI host** (SITL needs the Linux build). The numbers above are PX4's
> documented defaults; the `mavlink status` output is ground truth.

**Key mental model:** the GCS link (14550) and the API/offboard link (14540) are *separate MAVLink
streams*. QGC talks on one; a program doing offboard control typically talks on the other so it does
not fight the GCS. The app will make this choice explicit in P02/P06.

---

## 7. Connectivity: getting packets to the app

Finalised in **step P02** (the Android transport); documented here so the environment picture is
complete.

- **Send first.** Many MAVLink/UDP endpoints only learn your return address from an **inbound**
  packet. The app must send a GCS **heartbeat** to PX4 before it will reliably receive a stream.
  (Heartbeat is introduced in P01.)
- **Android emulator → host:** the emulator reaches its host machine at the special address
  **`10.0.2.2`**. If SITL runs directly on the same Windows host that runs the emulator, the app
  targets `10.0.2.2:14550`.
- **Emulator (Windows) → SITL (WSL2):** the extra hop. Options, easiest first:
  1. **WSL2 mirrored networking** (Windows 11 22H2+): add to `C:\Users\<you>\.wslconfig`
     ```ini
     [wsl2]
     networkingMode=mirrored
     ```
     then `wsl --shutdown`. WSL2 now shares the host's network, so `localhost`/`10.0.2.2` reach SITL.
  2. **`netsh` port proxy** (older Windows): forward the host port into WSL2's IP
     (`wsl hostname -I` gives the WSL2 address):
     ```powershell
     netsh interface portproxy add v4tov4 listenport=14550 listenaddress=0.0.0.0 `
       connectport=14550 connectaddress=<WSL2-IP>
     ```
  3. **A MAVLink router** on the host (`mavlink-routerd` / `mav-p2p` / `mavp2p`) fanning the SITL
     stream out to fixed UDP endpoints — the robust option for a **physical Wi-Fi device**, which
     needs the stream forwarded to the phone's IP.
- **Physical device on Wi-Fi:** a MAVLink router/forwarder on the host is usually required (option 3);
  the device cannot use `10.0.2.2`.

The **exact working configuration** for this repo is recorded in §6/§7 as it is confirmed during P02.

### App connection config (P02)

The app connects as a MAVLink **UDP client**. Configure it in **Settings → PX4 (MAVLink SITL)**:

| Setup | Host | Port |
|---|---|---|
| Emulator + SITL on the same host (or WSL2 mirrored networking) | `10.0.2.2` | `14550` |
| SITL on a native Linux box, app on a device on the same LAN | that box's LAN IP (often via a MAVLink router) | `14550` |

The Settings panel has a **Connect / Disconnect** button and a live **Status** readout
(`Connecting` → `Connected` → `Disconnected`). Because the app **sends its heartbeat first**, PX4
starts streaming back and Status flips to **Connected**; stop SITL and it returns to **Disconnected**
within ~3 s (heartbeat timeout), then reconnects automatically when SITL restarts. If it never
reaches Connected, try port `14540` and re-check `mavlink status` (§6).

From **P04**, **PX4** also appears as a runtime **Data source** in Settings (alongside Mock and DJI).
Select it to bind the telemetry dashboard to live SITL data — the dashboard itself is unchanged; it
just observes whichever `DroneRepository` is active.

---

## 8. Capture a live end-to-end run (headless scenario)

Once SITL is up you can fly a **full end-to-end scenario over MAVLink** — no Android emulator required —
using the scenario mode of `tools/mavlink-spike/`. It drives the same exchange the app's `data/px4/`
backend performs and prints a timestamped PASS/FAIL transcript:

```
discover → arm → takeoff → offboard maneuver → mission upload/start → abort→hold → land
```

```bash
# 1. Terminal A (WSL2/Linux/macOS): start SITL
cd tools/px4 && ./run_sitl.sh            # wait for the 'pxh>' prompt + an EKF/GPS fix (~20–30 s)

# 2. Terminal B: run the scenario against the SITL GCS link
cd tools/mavlink-spike
./gradlew run --args="scenario 127.0.0.1 14550"
```

On Windows, SITL runs in **WSL2**; run the scenario from inside WSL2 (so `127.0.0.1` reaches SITL), or
from Windows PowerShell pointing at the WSL2 host IP / a MAVLink router:

```powershell
.\gradlew.bat run --args="scenario 127.0.0.1 14550"     # from within WSL2 shell semantics
```

Expected transcript shape (abridged) against a healthy SITL:

```
── PHASE 1  DISCOVER ───────────────────────────────────────────
   ✓ Discovered vehicle: sysId=1
── PHASE 3  ARM ────────────────────────────────────────────────
   ✓ ARM — ACK ACCEPTED
── PHASE 4  TAKEOFF → 5.0 m AGL ────────────────────────────────
   ✓ TAKEOFF — ACK ACCEPTED
   ✓ Reached 5.0 m AGL
── PHASE 5  OFFBOARD (velocity setpoints) ──────────────────────
   ✓ SET_MODE Offboard — ACK ACCEPTED
── PHASE 6  MISSION (upload + start + progress) ────────────────
   ✓ MISSION_ACK ACCEPTED
   ✓ MISSION_START — ACK ACCEPTED
── PHASE 7  ABORT → HOLD (AUTO.LOITER) ─────────────────────────
   ✓ SET_MODE Hold — ACK ACCEPTED
── PHASE 8  LAND ───────────────────────────────────────────────
   ✓ LAND — ACK ACCEPTED
   ✓ Disarmed on touchdown.

 OVERALL: PASS ✅
```

Flags (`--takeoff-alt`, `--offboard-secs`, `--mission-secs`, `--no-mission`) and the exact behavior are
documented in [`tools/mavlink-spike/README.md`](../tools/mavlink-spike/README.md). The process exits
non-zero if any critical phase fails, so it also works as a smoke check. If `commander takeoff` (or the
scenario's ARM/TAKEOFF) is rejected, the vehicle isn't ready to arm yet — wait for the GPS/EKF fix.

---

## 9. Troubleshooting

| Symptom | Likely cause / fix |
|---|---|
| `make` fails on submodules | Clone wasn't recursive. `git submodule update --init --recursive` in the PX4 dir. |
| Gazebo window never opens | Missing sim deps or no GPU/GL. Re-run `Tools/setup/ubuntu.sh`; on WSL2 ensure WSLg + updated GPU drivers. Try `HEADLESS=1 make px4_sitl gz_x500` to run without the GUI. |
| QGC shows "Disconnected" | Start SITL **before** QGC; check the firewall; if QGC is on Windows and SITL in WSL2, run QGC in WSL2 or use mirrored networking (§7). |
| `commander takeoff` rejected | Vehicle not ready to arm — GPS/EKF still converging. Wait for a GPS fix; watch `pxh>` warnings. Pre-arm checks are covered in P05/P08. |
| Wrong `make` target | Targets changed across versions. `make px4_sitl list_config_targets` and use `gz_x500`. |
| Drone drifts / won't hold | EKF not settled yet after start; give it ~20–30 s before commanding flight. |

---

## 10. References

- PX4 dev environment: <https://docs.px4.io/main/en/dev_setup/dev_env.html>
- PX4 new-Gazebo simulation: <https://docs.px4.io/main/en/sim_gazebo_gz/>
- PX4 simulation ports overview: <https://docs.px4.io/main/en/simulation/>
- QGroundControl: <https://docs.qgroundcontrol.com/>
- MAVLink protocol: <https://mavlink.io/en/>

