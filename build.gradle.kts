// Top-level build file where you can add configuration options common to all sub-projects/modules.
plugins {
    alias(libs.plugins.android.application) apply false
    // AGP 9 has built-in Kotlin support, so no separate kotlin-android plugin is needed.
    alias(libs.plugins.kotlin.compose) apply false
    // For the pure-Kotlin :domain module.
    alias(libs.plugins.kotlin.jvm) apply false
}