package com.studio71.drone_nav.domain.model

/**
 * Why a command could not be carried out. Lets the UI show a specific, honest message instead of a
 * silent failure, and lets the safety layer (Step 14) reject unsafe commands explicitly.
 */
enum class CommandError {
    /** The command is invalid for the current [FlightState] (e.g. land() while Landed). */
    InvalidState,

    /** No aircraft connected. */
    NotConnected,

    /** Blocked by a safety rule (altitude/distance/battery/satellite limit, etc.). */
    SafetyBlocked,

    /** sendStick() called before enableVirtualStick(). */
    VirtualStickNotEnabled,

    /** The command did not complete within its timeout. */
    Timeout,

    /** The underlying flight SDK / stack reported an error or rejected the command (DJI or PX4). */
    SdkError,

    /** Anything else. */
    Unknown,
}

/**
 * Result-style return type for repository commands. Commands never throw for expected failures; they
 * return [Failure] with a [CommandError] and a human-readable message.
 */
sealed interface CommandResult {
    data object Success : CommandResult

    data class Failure(
        val error: CommandError,
        val message: String,
    ) : CommandResult

    val isSuccess: Boolean get() = this is Success

    companion object {
        fun failure(error: CommandError, message: String): CommandResult = Failure(error, message)
    }
}

