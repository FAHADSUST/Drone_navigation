import org.jetbrains.kotlin.gradle.dsl.JvmTarget

// Standalone JVM console harness — deliberately NOT part of the Android app's Gradle build
// (not referenced by the root settings.gradle.kts), so it can never affect the app build.
// It exists only to prove the MAVLink/UDP pipe to PX4 SITL works before any Android code (step P01).

plugins {
    kotlin("jvm") version "2.2.20"
    application
}

repositories {
    mavenCentral()
}

// mavlink-kotlin (com.divpundir.mavlink) — the library chosen in ADR-0008.
// Version pinned to the latest release verified against Maven Central during P01.
val mavlinkKotlin = "1.2.15"

dependencies {
    implementation("com.divpundir.mavlink:api:$mavlinkKotlin")
    implementation("com.divpundir.mavlink:definitions:$mavlinkKotlin") // common + minimal dialects
    implementation("com.divpundir.mavlink:connection-udp:$mavlinkKotlin")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-core:1.9.0")
}

kotlin {
    compilerOptions {
        // Target 17 bytecode so it runs on any modern JDK (host has JDK 24).
        jvmTarget = JvmTarget.JVM_17
    }
}

application {
    mainClass = "com.studio71.mavspike.MainKt"
}

