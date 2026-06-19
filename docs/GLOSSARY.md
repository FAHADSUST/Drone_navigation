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

