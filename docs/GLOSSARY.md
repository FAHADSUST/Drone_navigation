# Glossary

Drone terms in plain language. Entries are added in the same commit as the code that introduces them,
so this file grows as the project does.

## Telemetry
The live stream of measurements sent from the aircraft to the app: GPS position, altitude, speed,
attitude and battery. Modelled as `Telemetry`, emitted as a `Flow` by the `DroneRepository`.

## Attitude
The aircraft's orientation in space, given as three angles: **pitch** (nose up/down), **roll** (bank
left/right) and **yaw** (heading/rotation about the vertical axis). Modelled as `Attitude`.

## GPS fix / satellites
A GPS *fix* is a computed position. The number of **satellites** in view/used indicates how trustworthy
that fix is; flight controllers usually require a minimum satellite count before allowing takeoff.
Modelled as `GpsFix`.

## RTK
**Real-Time Kinematic** positioning. Uses carrier-phase GPS plus a correction source to reach
centimetre-level accuracy, versus the metre-level accuracy of ordinary GPS. `GpsFix.isRtkFixed` says
whether an RTK fix is currently active.

## AGL vs MSL
Two altitude references. **AGL** = *Above Ground Level* — height above the takeoff point/terrain
("how high above the ground am I"). **MSL** = *Mean Sea Level* — height above the global sea-level
datum. The same drone hovering at 30 m AGL on a hill has a much larger MSL value. Modelled as
`Altitude(agl, msl)`.

## Velocity (NED)
Speed split into components. We model **north/east/up** (a friendlier variant of the aviation "NED"
= North/East/Down frame). Horizontal speed is the north/east magnitude; vertical speed is the up
component (positive = climbing). Modelled as `Velocity`.

## Flight state
The aircraft's high-level mode: Disconnected → Ready → TakingOff → Flying → Landing → Landed. Used as
a state machine so invalid commands (e.g. "land" when already landed) are rejected. Modelled as
`FlightState`.

## Connection state
Separate from flight state: whether the app ↔ aircraft link is Disconnected / Connecting / Connected.
Modelled as `ConnectionState`.

## Waypoint
A single target location a mission flies to: latitude, longitude and target altitude. Modelled as
`Waypoint`. An ordered list of them is a `Mission`.

## Virtual stick
Driving the aircraft by sending stick inputs **programmatically** from the app, instead of a human
moving the physical sticks on the remote controller. Modelled as `StickCommand(pitch, roll, yaw,
throttle)`, normalised to [-1, 1]. **Control modes** (chosen in Step 11): roll/pitch and vertical are
*velocity* (m/s), yaw is *angular velocity* (deg/s), in the *body* frame — so releasing to neutral
means zero velocity and the aircraft hovers.

## Mock mode vs aircraft simulator
Two different "not-really-flying" concepts, easy to confuse:
- **Mock mode** — *no hardware at all*. The app itself simulates the drone (`MockDroneRepository`).
  For development, demos and tests on any phone/emulator.
- **Aircraft simulator** — a *real, connected aircraft* whose firmware simulates flight physics/GPS so
  it won't take off. Requires arm64 + SDK + a connected aircraft; telemetry is real (Keys API). A
  crash-avoidance tool, not a hardware-avoidance tool.

## Home point
The reference location the flight controller treats as "home" (usually the takeoff position, once
recorded with enough GPS quality). In this prototype it is also the origin for the max-distance
safety rule (distance-from-home limit).

## Geofence
A software boundary that limits where the aircraft may fly. Geofences can be circles, polygons, or
height limits. This prototype starts with a simple distance-from-home envelope.

## Failsafe
Automatic protective behavior when conditions become unsafe (e.g., connection loss). Here the
failsafe action is to stop sending control inputs, send neutral sticks, and hover.

## WGS84 lat/lon vs projected metres
Mission waypoints are stored as **WGS84 latitude/longitude** (degrees on a curved Earth). Great-circle
distance (haversine) is computed directly from those angles.

For local control and physics, it's often easier to use **projected local metres** (e.g. North/East in
a tangent plane). That's what the mock does internally. Converting lat/lon → metres is only accurate
over short distances, which is fine for small drone missions but not for large-scale mapping.

---

# PX4 / MAVLink track

Terms introduced by the second flight-control backend (PX4 firmware over the MAVLink protocol). Added
per step as the concepts appear.

## MAVLink
A lightweight **message protocol** for talking to drones/robots, made of small binary packets
(heartbeats, telemetry, commands) sent over a link such as UDP or serial. It is an **open standard**
(<https://mavlink.io>), unlike DJI's proprietary SDK. In this project MAVLink is confined to
`data/px4/`, exactly as DJI is confined to `data/dji/`. *(P00)*

## SITL
**Software In The Loop.** The real PX4 flight-control **firmware** run as an ordinary process on your
computer, wired to a physics simulator (Gazebo) instead of real motors/sensors. It speaks the same
MAVLink a real vehicle does, so the app can't tell the difference — but it needs **no hardware**.
Contrast with DJI's on-aircraft simulator, which still needs a real aircraft. *(P00)*

## HITL
**Hardware In The Loop.** Like SITL but the firmware runs on the **real flight-controller board**,
with the simulator feeding it simulated sensors. Closer to reality than SITL, but needs the hardware.
This project uses SITL only. *(P00)*

## GCS
**Ground Control Station** — the operator-side software that monitors and commands a vehicle over
MAVLink (mission planning, live telemetry, manual override). **QGroundControl** is the reference GCS
we compare the app against. The app itself acts as a lightweight GCS-style MAVLink client. *(P00)*

## Home position (PX4)
The reference location PX4 records when it arms/takes off; it is the origin for local-frame position
and the target for **Return-to-Launch**. In SITL it is seeded via `PX4_HOME_LAT/LON/ALT` (default:
Zurich). Same idea as the app's existing *home point*, now set explicitly in the simulator. *(P00)*

## Heartbeat
A small MAVLink message every node broadcasts at **~1 Hz** to say "I'm alive and here's what I am"
(vehicle type, autopilot, armed bit, flight mode, status). Its presence/absence defines whether the
link is up: miss a few in a row and the peer is declared **disconnected**. A GCS must *send* its own
heartbeat too — PX4 only streams telemetry once it has heard one ("send first"). Drives
`ConnectionState`. *(P01)*

## NED / ENU
Two conventions for a local tangent-plane coordinate frame. **NED** = North-East-**Down** (z points
into the ground; used by MAVLink/PX4 for velocity and local position). **ENU** = East-North-**Up**
(z points to the sky; used by ROS/Gazebo). The sign of the vertical axis flips between them — a
constant source of bugs. This app's `Velocity` is **up-positive**, so decoding MAVLink NED velocity
negates the Down component (`up = -vz`). *(P03)*

## Scaled integers (degE7, mm, cm/s)
MAVLink sends many fields as **integers pre-multiplied by a fixed scale** to avoid floats on the wire:
latitude/longitude as **degrees × 1e7** (`degE7`), altitudes in **millimetres**, velocities in
**cm/s**, angles sometimes in **centidegrees**. Decoding is just dividing by the scale — but using the
wrong scale is silent and off by orders of magnitude. *(P03)*

## Arming
Making the motors "live" so the aircraft can fly. On PX4 this is an **explicit, safety-gated step**:
pre-arm checks (GPS/EKF/sensors/battery) must pass, it's commanded with `MAV_CMD_COMPONENT_ARM_DISARM`,
and the armed state shows up in the `HEARTBEAT`'s `SAFETY_ARMED` bit. DJI hides arming inside its
take-off action. Modelled here as `FlightState.Armed`. *(P05)*

## Flight mode
The autopilot's active control mode — for PX4 e.g. *Manual, Position, Hold, Mission, Takeoff, Land,
Offboard*. It's encoded in `HEARTBEAT.custom_mode` (plus base_mode flags) and decides what inputs the
vehicle will accept: for example, streamed offboard setpoints (P06) are only honoured in **Offboard**
mode. *(P05)*

## Offboard
PX4's mode where the aircraft follows **setpoints streamed from an external computer/app** (position,
velocity or attitude) instead of onboard autonomy or manual sticks — the app's equivalent of DJI's
virtual stick. Setpoints must already be streaming **before** the mode is entered and continuously
after, or PX4 failsafes. *(P06)*

## Setpoint
A single commanded target the flight controller tracks. Here it's a **body-frame velocity + yaw-rate**,
sent as `SET_POSITION_TARGET_LOCAL_NED` at ~20 Hz. Releasing the sticks streams a **zero** setpoint
(hover). *(P06)*

## MAVLink mission protocol
The upload/execution handshake used by PX4/QGroundControl for autonomous waypoint missions:
`MISSION_COUNT` → repeated `MISSION_REQUEST(_INT)` / `MISSION_ITEM_INT` transfer → terminal
`MISSION_ACK`, then execution status via `MISSION_CURRENT` / `MISSION_ITEM_REACHED`. Unlike the
app-guided `MissionExecutor`, here the **flight stack** owns trajectory following; the app uploads,
starts, monitors progress, and can abort to Hold. *(P07)*
