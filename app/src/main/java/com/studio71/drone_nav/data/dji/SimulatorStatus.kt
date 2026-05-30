package com.studio71.drone_nav.data.dji

/**
 * App-facing state of the on-aircraft simulator. SDK-free so the UI can render it without importing
 * `dji.v5.*`.
 *
 * NB: this is the *aircraft* simulator (real hardware, simulated flight physics/GPS) — completely
 * different from mock mode (no hardware at all). See docs/GLOSSARY.md and docs/SETUP.md.
 */
enum class SimulatorPhase { Disabled, Enabling, Enabled, Disabling }

data class SimulatorStatus(
    val phase: SimulatorPhase = SimulatorPhase.Disabled,
    val message: String? = null,
) {
    val isActive: Boolean get() = phase == SimulatorPhase.Enabled
    val isBusy: Boolean get() = phase == SimulatorPhase.Enabling || phase == SimulatorPhase.Disabling
}

