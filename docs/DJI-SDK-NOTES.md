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

TBD (Step 08): "drone state is exposed as observable keys" — `KeyManager`, the specific keys used for
location, altitude, velocity, attitude, satellite count, connection.

**Verified import paths:** `dji.v5.manager.KeyManager`, `dji.v5.manager.interfaces.IKeyManager`.

## Action commands (takeoff / land)

TBD (Step 10).

## Virtual stick

TBD (Step 11): control modes (velocity vs angle, angular-velocity vs angle, velocity vs position).

**Verified import paths:** `dji.v5.manager.aircraft.virtualstick.VirtualStickManager` (+
`IVirtualStickManager`, `Stick`, `VirtualStickState`),
`dji.sdk.keyvalue.value.flightcontroller.VirtualStickFlightControlParam`.

## Aircraft simulator

TBD (Step 09).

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

Source repo (branch `master`): https://github.com/dji-sdk/Mobile-SDK-Android-V5

