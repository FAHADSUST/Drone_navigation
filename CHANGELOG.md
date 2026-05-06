# Changelog

Human-readable history, one entry per build step. Newest first.

The project follows a strict **one commit per step** workflow (see the build plan). Each entry notes
what changed and the drone-domain concept it introduced, if any.

## Step 01 — Gradle + Compose skeleton
- Converted the Android Studio View-based scaffold to Jetpack Compose + Material 3.
- Version catalog (`libs.versions.toml`): Kotlin 2.2.20, Compose BOM 2025.09.01, Activity/Lifecycle Compose.
- AGP 9 provides Kotlin support built in, so only the Compose compiler plugin is applied.
- `compileSdk`/`targetSdk` 37, `minSdk` 24 (MSDK V5 floor to be verified in Step 02),
  `abiFilters "arm64-v8a"`, `multiDexEnabled` — the constraints MSDK V5 will need later.
- Added `MainActivity` + a Compose "Hello" screen and a Material 3 theme; moved adaptive icons to
  `mipmap-anydpi-v26`.
- **Concept introduced:** none (drone domain starts in Step 03); this step is pure scaffolding.

## Step 00 — Repository skeleton
- Initialised git repository.
- Hardened `.gitignore` (Android + `local.properties` + secrets).
- Added `local.properties.example` documenting `sdk.dir` and `DRONE_DJI_API_KEY`.
- Created documentation skeletons: `README.md`, `CHANGELOG.md`, and `docs/` (`SETUP.md`,
  `ARCHITECTURE.md`, `DJI-SDK-NOTES.md`, `DECISIONS.md`, `GLOSSARY.md`).
- **Concept introduced:** the mock-vs-hardware split that makes the whole app runnable without a drone.

<!-- Add new steps above this line -->

