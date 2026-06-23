# `tools/px4/` — PX4 SITL helper scripts

These scripts get a **hardware-free** PX4 flight stack running on your machine so the app
(and the MAVLink spike in `tools/mavlink-spike/`, added in step P01) has something to talk to.

> **Platform:** PX4 SITL builds on **Linux or macOS**. On Windows, run everything here inside
> **WSL2 (Ubuntu)**. See [`docs/PX4-SETUP.md`](../../docs/PX4-SETUP.md) for the full walkthrough,
> including the Windows↔WSL2↔Android-emulator networking notes.

## Scripts

| Script | What it does |
|---|---|
| `setup.sh` | Clones `PX4-Autopilot` (recursive) and runs the platform setup script that installs the toolchain + simulator dependencies. Run once. |
| `run_sitl.sh` | Launches SITL with the **new Gazebo** `gz_x500` quadcopter target, optionally seeding the simulated home position from `PX4_HOME_LAT/LON/ALT`. |

## Quick start (inside WSL2 / Linux / macOS)

```bash
# 1. Install toolchain + clone PX4 (only needed once; ~15–30 min, several GB)
./setup.sh

# 2. Launch the simulator (optionally set a custom home first)
export PX4_HOME_LAT=47.397742      # Zurich is PX4's default; override as you like
export PX4_HOME_LON=8.545594
export PX4_HOME_ALT=488.0
./run_sitl.sh
```

When SITL is up you get a `pxh>` console. Try:

```text
pxh> commander takeoff
pxh> commander land
```

QGroundControl, started on the **same machine**, auto-connects over UDP `14550`.

Everything else — ports, home position, QGC missions, troubleshooting — is in
[`docs/PX4-SETUP.md`](../../docs/PX4-SETUP.md).

