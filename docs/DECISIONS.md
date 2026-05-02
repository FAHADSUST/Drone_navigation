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

## ADR-0002 — Dependency injection approach (Hilt vs service locator)

- **Status:** TBD (Step 04).
- **Decision:** TBD.

## ADR-0003 — Simplified mission controller vs native waypoint mission API

- **Status:** TBD (Step 13).
- **Decision:** TBD.

<!-- Add new ADRs above this line -->

