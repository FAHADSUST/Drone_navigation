# Changelog

Human-readable history, one entry per build step. Newest first.

The project follows a strict **one commit per step** workflow (see the build plan). Each entry notes
what changed and the drone-domain concept it introduced, if any.

## Step 00 — Repository skeleton
- Initialised git repository.
- Hardened `.gitignore` (Android + `local.properties` + secrets).
- Added `local.properties.example` documenting `sdk.dir` and `DRONE_DJI_API_KEY`.
- Created documentation skeletons: `README.md`, `CHANGELOG.md`, and `docs/` (`SETUP.md`,
  `ARCHITECTURE.md`, `DJI-SDK-NOTES.md`, `DECISIONS.md`, `GLOSSARY.md`).
- **Concept introduced:** the mock-vs-hardware split that makes the whole app runnable without a drone.

<!-- Add new steps above this line -->

