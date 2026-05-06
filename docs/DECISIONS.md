# Decisions (ADRs)

Short architecture decision records. One entry per significant choice:
**decision → alternatives considered → rationale.**

---

## ADR-0001 — Swappable `DroneRepository` as the core abstraction

- **Status:** Accepted (Step 00, implemented from Step 03).
- **Decision:** All drone state/commands flow through a single `DroneRepository` interface with
  `MockDroneRepository` and `DjiDroneRepository` implementations.
- **Alternatives considered:** Call the DJI SDK directly from ViewModels; wrap only parts of it.
- **Rationale:** MSDK V5 requires arm64 hardware + a connected aircraft even for its simulator, so a
  swappable data source is the only way to develop, demo, and unit-test with no hardware. It also
  keeps `domain/` free of `dji.v5.*` imports.

## ADR-0002 — Build configuration for MSDK V5 compatibility

- **Status:** Accepted (Step 01).
- **Decision:** Jetpack Compose + Material 3; Kotlin 2.2.20 via AGP 9's built-in Kotlin support (no
  separate `kotlin-android` plugin); `compileSdk`/`targetSdk` 37; `minSdk` 24; `abiFilters "arm64-v8a"`;
  `multiDexEnabled true`.
- **Alternatives considered:** Keep the View/XML scaffold; apply the standalone Kotlin Gradle plugin;
  support all ABIs.
- **Rationale:** Compose pairs cleanly with the MVVM + StateFlow design. AGP 9 bundles Kotlin, so
  applying `kotlin-android` is now an error. `arm64-v8a` and multidex are set now because MSDK V5 only
  runs on arm64 devices and its method count needs multidex — cheaper to bake in early. `minSdk` 24 is
  provisional and reconciled with the SDK in Step 02.

## ADR-0003 — Dependency injection approach (Hilt vs service locator)

- **Status:** TBD (Step 04).
- **Decision:** TBD.

## ADR-0004 — Simplified mission controller vs native waypoint mission API

- **Status:** TBD (Step 13).
- **Decision:** TBD.

<!-- Add new ADRs above this line -->

