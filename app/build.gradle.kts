import org.jetbrains.kotlin.gradle.dsl.JvmTarget
import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    // AGP 9 provides built-in Kotlin support; only the Compose compiler plugin is applied here.
    alias(libs.plugins.kotlin.compose)
}

// Read secrets from local.properties (git-ignored). The DJI app key is NEVER committed.
// Absent key -> empty string, so the app still builds and runs in mock mode.
val localProperties = Properties().apply {
    val file = rootProject.file("local.properties")
    if (file.exists()) file.inputStream().use { load(it) }
}
val djiApiKey: String = localProperties.getProperty("DRONE_DJI_API_KEY").orEmpty()
val googleMapsApiKey: String = localProperties.getProperty("GMAP_API_KEY").orEmpty()

android {
    namespace = "com.studio71.drone_nav"
    compileSdk {
        version = release(37)
    }

    defaultConfig {
        applicationId = "com.studio71.drone_nav"
        // MSDK V5 requires a recent minSdk; exact floor is verified against the SDK in Step 02.
        minSdk = 24
        targetSdk = 37
        versionCode = 1
        versionName = "1.0"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"

        // MSDK V5 only runs on arm64-v8a physical devices (no emulator support).
        ndk {
            abiFilters += "arm64-v8a"
        }
        // The DJI SDK pushes the app past the 64K method limit; multidex is required.
        // (Handled natively for minSdk >= 21, so no androidx.multidex dependency is needed.)
        multiDexEnabled = true

        // DJI app key -> manifest placeholder `${API_KEY}` (see AndroidManifest meta-data
        // `com.dji.sdk.API_KEY`, the name required by MSDK V5). Empty is valid = mock-only mode.
        manifestPlaceholders["DJI_API_KEY"] = djiApiKey
        // Also surfaced to code so the registrar (Step 06) can detect the "no key" case.
        buildConfigField("String", "DJI_API_KEY", "\"$djiApiKey\"")

        // Google Maps key -> manifest placeholder `${GMAP_API_KEY}` (Step 12). Empty is valid: the app
        // builds and runs, the map just shows blank tiles until a key is provided.
        manifestPlaceholders["GMAP_API_KEY"] = googleMapsApiKey
        buildConfigField("String", "GMAP_API_KEY", "\"$googleMapsApiKey\"")
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlin {
        compilerOptions {
            jvmTarget.set(JvmTarget.JVM_17)
        }
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    // Packaging rules required by MSDK V5 native libraries, verified against the official sample
    // (SampleCode-V5/android-sdk-v5-sample/build.gradle). AGP's Kotlin DSL `packaging` replaces the
    // Groovy `packagingOptions`: doNotStrip -> jniLibs.keepDebugSymbols, pickFirst -> jniLibs.pickFirsts.
    packaging {
        jniLibs {
            // DJI native libs are loaded from the extracted lib dir at runtime, so keep them
            // uncompressed/extracted. AGP 9 requires this in the build script (not the manifest's
            // android:extractNativeLibs).
            useLegacyPackaging = true
            // Multiple DJI libs bundle libc++_shared.so; keep the first to avoid a merge conflict.
            pickFirsts += "lib/arm64-v8a/libc++_shared.so"
            // These native libs must not be stripped or the SDK fails to load them at runtime.
            keepDebugSymbols += listOf(
                "**/libconstants.so",
                "**/libdji_innertools.so",
                "**/libdjibase.so",
                "**/libDJICSDKCommon.so",
                "**/libDJIFlySafeCore-CSDK.so",
                "**/libdjifs_jni-CSDK.so",
                "**/libDJIRegister.so",
                "**/libdjisdk_jni.so",
                "**/libDJIUpgradeCore.so",
                "**/libDJIUpgradeJNI.so",
                "**/libDJIWaypointV2Core-CSDK.so",
                "**/libdjiwpv2-CSDK.so",
                "**/libFlightRecordEngine.so",
                "**/libvideo-framing.so",
                "**/libwaes.so",
                "**/libagora-rtsa-sdk.so",
                "**/libc++.so",
                "**/libc++_shared.so",
                "**/libmrtc_28181.so",
                "**/libmrtc_agora.so",
                "**/libmrtc_core.so",
                "**/libmrtc_core_jni.so",
                "**/libmrtc_data.so",
                "**/libmrtc_log.so",
                "**/libmrtc_onvif.so",
                "**/libmrtc_rtmp.so",
                "**/libmrtc_rtsp.so",
            )
        }
    }
}

dependencies {
    // Pure-Kotlin domain layer (models + DroneRepository interface). No Android/DJI leaks in here.
    implementation(project(":domain"))
    implementation(libs.kotlinx.coroutines.android)

    // MAVLink for the PX4 backend (ADR-0008). Confined to data/px4/, exactly as DJI is to data/dji/.
    implementation(libs.mavlink.api)
    implementation(libs.mavlink.definitions)
    implementation(libs.mavlink.connection.udp)

    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.activity.compose)

    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.ui)
    implementation(libs.androidx.ui.graphics)
    implementation(libs.androidx.ui.tooling.preview)
    implementation(libs.androidx.material3)
    implementation(libs.maps.compose)
    debugImplementation(libs.androidx.ui.tooling)
    debugImplementation(libs.androidx.ui.test.manifest)

    // DJI MSDK V5. No SDK code is called yet (Step 02 only proves the build survives the SDK);
    // real usage begins in Step 06. Wiring matches the official sample:
    //   implementation aircraft, compileOnly aircraft-provided, runtimeOnly networkImp.
    implementation(libs.dji.aircraft)
    compileOnly(libs.dji.aircraft.provided)
    runtimeOnly(libs.dji.network.imp)

    testImplementation(libs.junit)
    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation(libs.turbine)
    androidTestImplementation(libs.androidx.junit)
    androidTestImplementation(libs.androidx.espresso.core)
    androidTestImplementation(platform(libs.androidx.compose.bom))
    androidTestImplementation(libs.androidx.ui.test.junit4)
}