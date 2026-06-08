package com.studio71.drone_nav.ui.control

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.studio71.drone_nav.di.ServiceLocator
import com.studio71.drone_nav.domain.DroneRepository
import com.studio71.drone_nav.domain.model.CommandResult
import com.studio71.drone_nav.domain.model.StickCommand
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/**
 * Drives virtual-stick control. The dedicated fixed-cadence sender lives in the repository (mock or
 * DJI); this VM just enables/disables the mode and pushes the latest [StickCommand], so joystick drags
 * and discrete buttons both funnel through the same `sendStick`.
 */
class ControlViewModel(
    private val activeRepository: StateFlow<DroneRepository>,
) : ViewModel() {

    private val _enabled = MutableStateFlow(false)
    val enabled: StateFlow<Boolean> = _enabled.asStateFlow()

    private val _message = MutableStateFlow<String?>(null)
    val message: StateFlow<String?> = _message.asStateFlow()

    private val repo: DroneRepository get() = activeRepository.value

    fun toggle() {
        if (_enabled.value) disable() else enable()
    }

    fun enable() = viewModelScope.launch {
        when (val result = repo.enableVirtualStick()) {
            is CommandResult.Success -> _enabled.value = true
            is CommandResult.Failure -> _message.value = result.message
        }
    }

    fun disable() = viewModelScope.launch {
        // Zero the sticks first, then release control.
        repo.sendStick(StickCommand.NEUTRAL)
        when (val result = repo.disableVirtualStick()) {
            is CommandResult.Success -> _enabled.value = false
            is CommandResult.Failure -> _message.value = result.message
        }
    }

    /** Called continuously by the joysticks; axes are normalised to [-1, 1]. */
    fun send(pitch: Double, roll: Double, yaw: Double, throttle: Double) {
        if (!_enabled.value) return
        viewModelScope.launch {
            val result = repo.sendStick(
                StickCommand(
                    pitch = pitch.coerceIn(-1.0, 1.0),
                    roll = roll.coerceIn(-1.0, 1.0),
                    yaw = yaw.coerceIn(-1.0, 1.0),
                    throttle = throttle.coerceIn(-1.0, 1.0),
                ),
            )
            if (result is CommandResult.Failure) _message.value = result.message
        }
    }

    /** Release control when leaving the screen (lifecycle stop). Sends neutral + disables. */
    fun release() {
        if (_enabled.value) disable()
    }

    fun dismissMessage() {
        _message.value = null
    }

    object Factory : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T =
            ControlViewModel(ServiceLocator.container().activeRepository) as T
    }
}

