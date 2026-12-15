package io.github.npstash.gustaw.voicecode.core.view

import io.github.npstash.gustaw.voicecode.core.ports.AudioDeviceKind
import io.github.npstash.gustaw.voicecode.core.ports.AudioDeviceList
import io.github.npstash.gustaw.voicecode.core.ports.AudioDevices
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class DeviceView(
    val id: String,
    val name: String,
    val kind: AudioDeviceKind,
    val selected: Boolean,
)

data class DevicesState(
    val available: Boolean = false,
    val devices: List<DeviceView> = emptyList(),
    /** The device that the user selected, or null with the automatic order. */
    val selectedByUser: String? = null,
) {
    val automatic: Boolean
        get() = selectedByUser == null
}

sealed interface DevicesAction {
    data class Select(val deviceId: String) : DevicesAction

    data object Automatic : DevicesAction
}

/** The logic of the view Devices: one device for the input and the output of the audio. */
class DevicesLogic(
    private val devices: AudioDevices,
    scope: CoroutineScope,
) {
    private val mutableState: MutableStateFlow<DevicesState> = MutableStateFlow(DevicesState())

    val state: StateFlow<DevicesState> = mutableState.asStateFlow()

    init {
        scope.launch { devices.list.collect { list -> onList(list = list) } }
    }

    fun onAction(action: DevicesAction) {
        when (action) {
            is DevicesAction.Select -> {
                if (mutableState.value.devices.none { it.id == action.deviceId }) {
                    return
                }
                mutableState.update { it.copy(selectedByUser = action.deviceId) }
                devices.select(deviceId = action.deviceId)
            }
            is DevicesAction.Automatic -> {
                mutableState.update { it.copy(selectedByUser = null) }
                devices.selectAutomatic()
            }
        }
    }

    private fun onList(list: AudioDeviceList) {
        val chosen: String? = mutableState.value.selectedByUser
        val gone: Boolean = chosen != null && list.devices.none { it.id == chosen }
        mutableState.value = DevicesState(
            available = list.active,
            devices = list.devices.map {
                DeviceView(id = it.id, name = it.name, kind = it.kind, selected = it.id == list.selectedId)
            },
            selectedByUser = if (gone) null else chosen,
        )
        if (gone) {
            // The selected device disconnected: the automatic order applies.
            devices.selectAutomatic()
        }
    }
}
