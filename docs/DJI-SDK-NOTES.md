# DJI SDK Notes

The domain cheat-sheet. **Every** DJI SDK API this project uses is recorded here, verified against a
specific SDK version, with a link to the official sample or docs.

> Rule: if a class or method cannot be confirmed in the official sample or docs, we stop and ask
> rather than inventing a signature.

**Sources**
- Official sample: https://github.com/dji-sdk/Mobile-SDK-Android-V5
- Official docs: https://developer.dji.com/doc/mobile-sdk-tutorial/en/

**MSDK version verified against:** TBD (pinned in Step 02).

---

## Dependencies / artifacts

TBD (Step 02): `dji-sdk-v5-aircraft`, `-aircraft-provided`, `-networkImp`, versions, packaging options.

## Registration lifecycle

TBD (Step 06): `SDKManager.init(...)`, registration + product-connection callbacks.

## Keys API (telemetry)

TBD (Step 08): "drone state is exposed as observable keys" — `KeyManager`, the specific keys used for
location, altitude, velocity, attitude, satellite count, connection.

## Action commands (takeoff / land)

TBD (Step 10).

## Virtual stick

TBD (Step 11): control modes (velocity vs angle, angular-velocity vs angle, velocity vs position).

## Aircraft simulator

TBD (Step 09).

---

## API confirmation log

| API | SDK version | Verified against (link) | Used in |
|---|---|---|---|
| TBD | TBD | TBD | TBD |

