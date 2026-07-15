package com.studio71.drone_nav.domain

import com.studio71.drone_nav.domain.model.CommandError
import com.studio71.drone_nav.domain.model.CommandResult
import com.studio71.drone_nav.domain.model.FlightState

/**
 * The flight-state machine's transition rules, in the domain so **both** the mock and DJI repositories
 * enforce the same guards — making invalid transitions (e.g. "land" while on the ground) impossible
 * regardless of the backend. Pure and unit-tested.
 */
object FlightRules {

    /** Take-off is only valid from the ground when ready (or already armed on the ground). */
    fun canTakeOff(state: FlightState): Boolean =
        state == FlightState.Ready || state == FlightState.Landed || state == FlightState.Armed

    /** Landing is only valid while airborne. */
    fun canLand(state: FlightState): Boolean =
        state == FlightState.Flying || state == FlightState.TakingOff

    /** @return a [CommandResult.Failure] if take-off is invalid from [state], else null. */
    fun takeOffViolation(state: FlightState): CommandResult.Failure? =
        if (canTakeOff(state)) null
        else CommandResult.Failure(CommandError.InvalidState, "Cannot take off while $state")

    /** @return a [CommandResult.Failure] if landing is invalid from [state], else null. */
    fun landViolation(state: FlightState): CommandResult.Failure? =
        if (canLand(state)) null
        else CommandResult.Failure(CommandError.InvalidState, "Cannot land while $state")
}

