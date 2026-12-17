package io.github.npstash.gustaw.voicecode.core.view

import io.github.npstash.gustaw.voicecode.core.ports.AudioDeviceKind
import io.github.npstash.gustaw.voicecode.core.ports.AudioDeviceList
import io.github.npstash.gustaw.voicecode.core.ports.AudioDevices
import io.github.npstash.gustaw.voicecode.core.session.Session
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/** The mark of a Bluetooth device that the app wants to use while it has no voice link. */
const val WAITING_TEXT: String = "no voice link"

/** The order of the devices in the list. The list has no device of another kind. */
private val LIST_ORDER: List<AudioDeviceKind> =
    listOf(AudioDeviceKind.Bluetooth, AudioDeviceKind.Wired, AudioDeviceKind.Speaker)

data class DeviceView(
    val id: String,
    val name: String,
    val kind: AudioDeviceKind,
    /** The call uses the device now. */
    val selected: Boolean,
    /** The app wants the device, and the device has no voice link. */
    val waiting: Boolean = false,
)

data class DevicesState(
    /** The audio is on: the user can select a device. */
    val available: Boolean = false,
    /** The devices in the order of the list. While the voice is off, the devices from before. */
    val devices: List<DeviceView> = emptyList(),
    /** The device that the user selected, or null with the automatic order. */
    val selectedByUser: String? = null,
) {
    val automatic: Boolean
        get() = selectedByUser == null
}

sealed interface DevicesAction {
    /** Selects the device. For a device without a voice link, asks for the link again. */
    data class Select(val deviceId: String) : DevicesAction

    data object Automatic : DevicesAction
}

/** The logic of the list of the audio devices: one device for the input and the output of the audio. */
class DevicesLogic(
    private val devices: AudioDevices,
    session: Session,
    scope: CoroutineScope,
) {
    private val mutableState: MutableStateFlow<DevicesState> = MutableStateFlow(DevicesState())

    val state: StateFlow<DevicesState> = mutableState.asStateFlow()

    init {
        scope.launch {
            combine(devices.list, session.state.map { it.voiceOn }.distinctUntilChanged()) { list, voiceOn -> list to voiceOn }
                .collect { (list, voiceOn) -> onList(list = list, voiceOn = voiceOn) }
        }
    }

    fun onAction(action: DevicesAction) {
        val state: DevicesState = mutableState.value
        if (!state.available) {
            return
        }
        when (action) {
            is DevicesAction.Select -> if (state.devices.any { it.id == action.deviceId }) {
                devices.select(deviceId = action.deviceId)
            }
            is DevicesAction.Automatic -> devices.selectAutomatic()
        }
    }

    private fun onList(list: AudioDeviceList, voiceOn: Boolean) {
        val shown: List<DeviceView> = when {
            list.active -> list.devices.filter { it.kind in LIST_ORDER }.sortedBy { LIST_ORDER.indexOf(it.kind) }.map {
                DeviceView(
                    id = it.id,
                    name = it.name,
                    kind = it.kind,
                    selected = it.id == list.selectedId,
                    waiting = it.id == list.waitingId,
                )
            }
            voiceOn -> emptyList()
            else -> mutableState.value.devices.map { it.copy(selected = false, waiting = false) }
        }
        mutableState.value = DevicesState(available = list.active, devices = shown, selectedByUser = list.chosenId)
    }
}
