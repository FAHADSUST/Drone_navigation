# DJI SDK Notes

The domain cheat-sheet. **Every** DJI SDK API this project uses is recorded here, verified against a
specific SDK version, with a link to the official sample or docs.

> Rule: if a class or method cannot be confirmed in the official sample or docs, we stop and ask
> rather than inventing a signature.

**Sources**
- Official sample: https://github.com/dji-sdk/Mobile-SDK-Android-V5
- Official docs: https://developer.dji.com/doc/mobile-sdk-tutorial/en/

**MSDK version verified against:** **5.15.0** (latest on Maven Central, published 2025-06-10),
confirmed via the Maven Central API and the official sample on `master`.

---

## Dependencies / artifacts

Verified present on Maven Central under group `com.dji` at `5.15.0`
(`dji-sdk-v5-aircraft`, `-aircraft-provided`, `-networkImp`). Wiring matches the official sample
(`SampleCode-V5/android-sdk-v5-sample/build.gradle`):

```kotlin
implementation(libs.dji.aircraft)          // com.dji:dji-sdk-v5-aircraft         — main SDK
compileOnly(libs.dji.aircraft.provided)    // com.dji:dji-sdk-v5-aircraft-provided — compile-time stubs
runtimeOnly(libs.dji.network.imp)          // com.dji:dji-sdk-v5-networkImp        — network layer
```

- `aircraft-provided` is `compileOnly`: it supplies compile-time class stubs that the *aircraft*
  provides at runtime, so shipping both would duplicate classes.
- `networkImp` is `runtimeOnly`: the network implementation is only needed at runtime (registration
  and network features); it exposes no compile-time API we call directly.

**Packaging** (verified from the sample): keep DJI native `.so` files unstripped
(`jniLibs.keepDebugSymbols`), `pickFirst` `libc++_shared.so`, and use legacy (extracted) JNI packaging
(`useLegacyPackaging = true`, the AGP 9 replacement for `android:extractNativeLibs="true"`).

**Manifest app key** (verified from the sample manifest):

```xml
<meta-data android:name="com.dji.sdk.API_KEY" android:value="${DJI_API_KEY}" />
```

The name `com.dji.sdk.API_KEY` is fixed by the SDK; the value is injected from the git-ignored
`local.properties` and is empty in mock mode.

**Build config verified from the sample:** `minSdk 24` (`ANDROID_MIN_SDK_VERSION=24`),
`abiFilters 'arm64-v8a'`.

> No SDK *classes/methods* are called yet — Step 02 only proves the build survives the SDK. The
> registration/Keys/VirtualStick APIs are recorded in later steps as they are implemented.

## Registration lifecycle

Implemented in `data/dji/DjiSdkRegistrar` (Step 06). All signatures verified against the 5.15.0
artifacts with `javap` and the official sample's `MSDKManagerVM.kt`.

**Native bootstrap (Application):**
```kotlin
// In DroneNavApp.attachBaseContext — MUST run before any SDKManager call.
com.cySdkyc.clx.Helper.install(this)   // install(android.app.Application)
```
`com.cySdkyc.clx.Helper` is the *only* class in the aircraft AAR's `classes.jar`; it decrypts/loads
the rest of the SDK's native code. The `cySdkyc` package is obfuscated and **can change per SDK
version**, so it was confirmed to exist in 5.15.0 specifically (not just trusted from the sample).

**Init + registration (verified sequence):**
```kotlin
SDKManager.getInstance().init(context, object : SDKManagerCallback {
    override fun onInitProcess(event: DJISDKInitEvent, totalProcess: Int) {
        if (event == DJISDKInitEvent.INITIALIZE_COMPLETE) {
            SDKManager.getInstance().registerApp()   // must be called after init completes
        }
    }
    override fun onRegisterSuccess() { /* registered */ }
    override fun onRegisterFailure(error: IDJIError) { /* error.description() */ }
    override fun onProductConnect(productId: Int) { /* aircraft attached */ }
    override fun onProductDisconnect(productId: Int) { /* aircraft detached */ }
    override fun onProductChanged(productId: Int) { }
    override fun onDatabaseDownloadProgress(current: Long, total: Long) { }
})
// teardown: SDKManager.getInstance().destroy()
```

`SDKManager.getInstance()` returns `dji.v5.manager.interfaces.ISDKManager` exposing
`init`, `registerApp`, `isRegistered`, `destroy`. `IDJIError` exposes
`description()`/`errorCode()`/`hint()`/`errorType()`.

**Graceful degradation:** we only call `Helper.install` + `init` when `DjiEnvironment.isDjiPossible()`
(API key present AND arm64), each wrapped in try/catch. Otherwise the app records
`SdkState.Unavailable(reason)` and stays in mock mode — so it runs on any device with no key.

## Keys API (telemetry)

**The defining V5 pattern: drone state is exposed as *observable keys*.** You create a typed key and
`listen` for value changes; each telemetry field is one subscription. Implemented in
`data/dji/DjiDroneRepository` (Step 08). All names/types verified with `javap` against 5.15.0.

```kotlin
val key = KeyTools.createKey(FlightControllerKey.KeyAircraftLocation3D) // DJIKey<LocationCoordinate3D>
KeyManager.getInstance().listen(key, holder) { _, newValue -> /* map into domain */ }
// teardown: one call releases every subscription registered with this holder — leak-free
KeyManager.getInstance().cancelListen(holder)
```

**Keys used (all inherited by `FlightControllerKey` from the obfuscated base `co_z`):**

| Key | Value type | Maps to |
|---|---|---|
| `FlightControllerKey.KeyAircraftLocation3D` | `LocationCoordinate3D` (`getLatitude/Longitude/Altitude`) | `GpsFix` lat/lon, `Altitude.msl` |
| `FlightControllerKey.KeyAltitude` | `Double` | `Altitude.agl` (relative to takeoff) |
| `FlightControllerKey.KeyAircraftVelocity` | `Velocity3D` (`getX/Y/Z`, **NED**) | `Velocity` (north=x, east=y, **up=-z**) |
| `FlightControllerKey.KeyAircraftAttitude` | `Attitude` (`getPitch/Roll/Yaw`) | `Attitude` |
| `FlightControllerKey.KeyGPSSatelliteCount` | `Int` | `GpsFix.satellites` |
| `FlightControllerKey.KeyIsFlying` | `Boolean` | `FlightState` (Flying vs Ready) |
| `FlightControllerKey.KeyConnection` | `Boolean` | `ConnectionState` |
| `FlightControllerKey.KeyHomeLocation` | `LocationCoordinate2D` (`getLatitude/Longitude`) | `HomePoint` for distance-from-home safety checks |
| `BatteryKey.KeyChargeRemainingInPercent` | `Int` | `Telemetry.batteryPercent` |

Notes:
- **NED frame:** DJI `Velocity3D.z` is *down*-positive; the domain uses up-positive, so the data layer
  negates z. (This is exactly the conversion the `Velocity` model was documented to expect in Step 03.)
- `KeyManager.getInstance()` returns `dji.v5.manager.KeyManager` with `listen`/`cancelListen`/`getValue`.
- `CommonCallbacks.KeyListener<T>.onValueChange(old, new)` is the callback.
- RTK-fusion detection (`isRtkFixed`) is a documented follow-up; ordinary GPS reported for now.
- Step 14 safety: repositories apply domain `SafetyPolicy` before commands and use a hard timeout for
  async DJI operations; on connection loss virtual-stick sender emits neutral once and stops.

## Action commands (takeoff / land)

Implemented in `DjiDroneRepository` (Step 10) via the Keys API's *action* keys. Verified against 5.15.0.

```kotlin
val key = KeyTools.createKey(FlightControllerKey.KeyStartTakeoff)   // ActionKey<EmptyMsg, EmptyMsg>
KeyManager.getInstance().performAction(key, object : CommonCallbacks.CompletionCallbackWithParam<EmptyMsg> {
    override fun onSuccess(t: EmptyMsg?) { /* Success */ }
    override fun onFailure(error: IDJIError) { /* error.description() */ }
})
```

- Take off: `FlightControllerKey.KeyStartTakeoff`; land: `FlightControllerKey.KeyStartAutoLanding`
  (both `DJIActionKeyInfo<EmptyMsg, EmptyMsg>`).
- `performAction` is async; bridged to a `suspend` command with `suspendCancellableCoroutine`.
- Guarded by the domain `FlightRules` state machine (shared with the mock) so invalid transitions are
  rejected *before* touching the SDK; failures surface as user-visible snackbar messages.
- `FlightControllerKey.KeyIsInLandingMode` (Boolean) drives the `Landing` state.

## Virtual stick

Implemented in `DjiDroneRepository` (Step 11) + `ui/control/`. Verified against 5.15.0.

```kotlin
VirtualStickManager.getInstance().setVirtualStickAdvancedModeEnabled(true)
VirtualStickManager.getInstance().enableVirtualStick(completionCallback)
// at ~15 Hz from one coroutine:
val p = VirtualStickFlightControlParam().apply {
    rollPitchControlMode = RollPitchControlMode.VELOCITY
    yawControlMode = YawControlMode.ANGULAR_VELOCITY
    verticalControlMode = VerticalControlMode.VELOCITY
    rollPitchCoordinateSystem = FlightCoordinateSystem.BODY
    pitch = fwd_mps; roll = right_mps; yaw = yawRate_dps; verticalThrottle = up_mps
}
VirtualStickManager.getInstance().sendVirtualStickAdvancedParam(p)
VirtualStickManager.getInstance().disableVirtualStick(completionCallback)
```

### Control modes — options and the choice

| Axis | Options (enum) | Chosen | Why |
|---|---|---|---|
| roll/pitch | `RollPitchControlMode`: `ANGLE` / `VELOCITY` / `POSITION` | **VELOCITY** (m/s) | neutral = 0 velocity = hover; velocity maps to the Step 13 mission controller |
| yaw | `YawControlMode`: `ANGLE` / `ANGULAR_VELOCITY` | **ANGULAR_VELOCITY** (deg/s) | neutral = stop rotating; intuitive "rotate at a rate" |
| vertical | `VerticalControlMode`: `VELOCITY` / `POSITION` | **VELOCITY** (m/s) | neutral = hold altitude |
| frame | `FlightCoordinateSystem`: `GROUND` / `BODY` | **BODY** | pitch=forward, roll=right relative to heading — matches `StickCommand` and on-screen joysticks |

**Cadence / safety:** advanced-mode params are pushed at a fixed ~15 Hz from one dedicated coroutine.
On release / screen stop / `dispose()`, the sticks are zeroed and control is released (mode disabled),
so the aircraft holds position and there's no runaway sender. `StickCommand` axes ([-1,1]) are scaled
to `MAX_HORIZONTAL_SPEED`/`MAX_VERTICAL_SPEED`/`MAX_YAW_RATE`.

> The same `sendStick` path drives the mock, so the joysticks move the simulated drone with no hardware.
> Exact pitch/roll/yaw sign conventions may need calibration on a real aircraft.

## Aircraft simulator

Implemented in `data/dji/DjiSimulatorController` (Step 09), wrapping `SimulatorManager`. Verified
against 5.15.0 with `javap`.

```kotlin
val settings = InitializationSettings.createInstance(LocationCoordinate2D(lat, lon), satelliteCount)
SimulatorManager.getInstance().enableSimulator(settings, object : CommonCallbacks.CompletionCallback {
    override fun onSuccess() { /* enabled */ }
    override fun onFailure(error: IDJIError) { /* error.description() */ }
})
SimulatorManager.getInstance().disableSimulator(callback)
SimulatorManager.getInstance().isSimulatorEnabled          // Boolean
SimulatorManager.getInstance().addSimulatorStateListener(SimulatorStatusListener { state -> })
SimulatorManager.getInstance().removeSimulatorStateListener(listener)
```

**Mock vs simulator (the key distinction to be able to explain):**
- **Mock mode** = *no hardware at all*; the app simulates the whole drone (`MockDroneRepository`).
  Runs on any phone/emulator.
- **Aircraft simulator** = *real, connected aircraft* whose firmware simulates flight physics/GPS so it
  won't actually fly. Requires an arm64 device, the SDK registered, and a connected aircraft +
  controller. Telemetry comes from the real aircraft via the Keys API.

---

## API confirmation log

| API | SDK version | Verified against (link) | Used in |
|---|---|---|---|
| Artifacts `com.dji:dji-sdk-v5-aircraft` / `-aircraft-provided` / `-networkImp` | 5.15.0 | Maven Central `search.maven.org` (group `com.dji`) + sample `build.gradle` | Step 02 (deps only) |
| Manifest meta-data `com.dji.sdk.API_KEY` | 5.15.0 | Sample `android-sdk-v5-sample/src/main/AndroidManifest.xml` | Step 02 |
| `packagingOptions` doNotStrip / pickFirst native libs | 5.15.0 | Sample `android-sdk-v5-sample/build.gradle` | Step 02 |
| `minSdk 24`, `abiFilters arm64-v8a` | 5.15.0 | Sample `android-sdk-v5-as/gradle.properties` | Step 01–02 |
| `com.cySdkyc.clx.Helper.install(Application)` | 5.15.0 | `javap` of aircraft AAR `classes.jar`; sample `DJIAircraftApplication.kt` | Step 06 |
| `SDKManager.getInstance().init/registerApp/isRegistered/destroy` (`ISDKManager`) | 5.15.0 | `javap` of provided jar; sample `MSDKManagerVM.kt` | Step 06 |
| `SDKManagerCallback` (7 methods) | 5.15.0 | `javap dji.v5.manager.interfaces.SDKManagerCallback` | Step 06 |
| `DJISDKInitEvent.INITIALIZE_COMPLETE` | 5.15.0 | `javap dji.v5.common.register.DJISDKInitEvent` | Step 06 |
| `IDJIError.description()` | 5.15.0 | `javap dji.v5.common.error.IDJIError` | Step 06 |
| `KeyManager.getInstance().listen/cancelListen(holder)` | 5.15.0 | `javap dji.v5.manager.KeyManager` / `IKeyManager` | Step 08 |
| `KeyTools.createKey(DJIKeyInfo)` | 5.15.0 | `javap dji.sdk.keyvalue.key.KeyTools` | Step 08 |
| `FlightControllerKey.KeyAircraftLocation3D/Velocity/Attitude/Altitude/GPSSatelliteCount/IsFlying/Connection` | 5.15.0 | `javap` of `FlightControllerKey` base `co_z` | Step 08 |
| `BatteryKey.KeyChargeRemainingInPercent` | 5.15.0 | `javap` of `BatteryKey` base `co_s` | Step 08 |
| `LocationCoordinate3D/Velocity3D/Attitude` getters; `KeyListener.onValueChange` | 5.15.0 | `javap` of value classes + `CommonCallbacks$KeyListener` | Step 08 |
| `SimulatorManager` enable/disable/isSimulatorEnabled/addSimulatorStateListener | 5.15.0 | `javap dji.v5.manager.aircraft.simulator.SimulatorManager` | Step 09 |
| `InitializationSettings.createInstance(LocationCoordinate2D, int)` | 5.15.0 | `javap` of `InitializationSettings` | Step 09 |
| `SimulatorStatusListener.onUpdate(SimulatorState)`; `CompletionCallback.onSuccess/onFailure`; `LocationCoordinate2D(Double,Double)` | 5.15.0 | `javap` of each | Step 09 |
| `FlightControllerKey.KeyStartTakeoff/KeyStartAutoLanding/KeyIsInLandingMode` | 5.15.0 | `javap` of `FlightControllerKey` base `co_z` | Step 10 |
| `KeyManager.performAction(ActionKey<?,R>, CompletionCallbackWithParam<R>)`; `EmptyMsg` | 5.15.0 | `javap` of `KeyManager` / `CommonCallbacks$CompletionCallbackWithParam` | Step 10 |
| `VirtualStickManager` enable/disable/advancedMode/sendVirtualStickAdvancedParam/getLeft-RightStick | 5.15.0 | `javap dji.v5.manager.aircraft.virtualstick.VirtualStickManager` / `IStick` | Step 11 |
| `VirtualStickFlightControlParam` setters + `RollPitchControlMode/YawControlMode/VerticalControlMode/FlightCoordinateSystem` enums | 5.15.0 | `javap` of param + each enum | Step 11 |
| `FlightControllerKey.KeyHomeLocation` (`LocationCoordinate2D`) | 5.15.0 | `javap` of `FlightControllerKey` base `co_z` + `LocationCoordinate2D` getters | Step 14 |

Source repo (branch `master`): https://github.com/dji-sdk/Mobile-SDK-Android-V5

