package io.github.npstash.gustav.voicecode.core.view

import io.github.npstash.gustav.voicecode.core.ports.AudioDeviceKind
import io.github.npstash.gustav.voicecode.core.ports.AudioDeviceList
import io.github.npstash.gustav.voicecode.core.ports.AudioDevices
import io.github.npstash.gustav.voicecode.core.ports.AudioInput
import io.github.npstash.gustav.voicecode.core.session.Session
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
    listOf(AudioDeviceKind.Bluetooth, AudioDeviceKind.HearingAid, AudioDeviceKind.Wired, AudioDeviceKind.Speaker)

data class DeviceView(
    val id: String,
    val name: String,
    val kind: AudioDeviceKind,
    /** The call uses the device now. */
    val selected: Boolean,
    /** The app wants the device, and the device has no voice link. */
    val waiting: Boolean = false,
)

/** A device in the list of the view Settings. */
data class DeviceSetting(
    val id: String,
    val name: String,
    val kind: AudioDeviceKind,
    val enabled: Boolean,
    val connected: Boolean,
) {
    val canDisable: Boolean
        get() = DeviceMemory.canDisable(kind = kind)

    /** A device that is not connected can be removed. It comes back when it connects again. */
    val canRemove: Boolean
        get() = !connected && canDisable
}

data class DevicesState(
    /** The audio is on: the user can select a device. */
    val available: Boolean = false,
    /** The devices in the order of the list. While the voice is off, the devices from before. */
    val devices: List<DeviceView> = emptyList(),
    /** The device that the user selected, or null with the automatic order. */
    val selectedByUser: String? = null,
    /** The choice of the user for the microphone. */
    val input: AudioInput = AudioInput.Automatic,
    /** The output devices that the app saw. */
    val known: List<DeviceSetting> = emptyList(),
) {
    val automatic: Boolean
        get() = selectedByUser == null

    /**
     * The device in use that brings its own microphone, or null. The choice of the microphone has no effect then:
     * the sound and the microphone of a headset or a car belong together.
     */
    val ownMicrophone: DeviceView?
        get() = devices.firstOrNull { it.selected && (it.kind == AudioDeviceKind.Bluetooth || it.kind == AudioDeviceKind.Wired) }
}

sealed interface DevicesAction {
    /** Selects the device. For a device without a voice link, asks for the link again. */
    data class Select(val deviceId: String) : DevicesAction

    data object Automatic : DevicesAction

    data class SelectInput(val input: AudioInput) : DevicesAction

    /** The app can use the device, or not. */
    data class SetEnabled(val deviceId: String, val enabled: Boolean) : DevicesAction

    /** Forgets a device that is not connected. */
    data class Remove(val deviceId: String) : DevicesAction
}

/** The logic of the list of the audio devices: one device for the input and the output of the audio. */
class DevicesLogic(
    private val devices: AudioDevices,
    private val memory: DeviceMemory,
    session: Session,
    scope: CoroutineScope,
) {
    private val mutableState: MutableStateFlow<DevicesState> = MutableStateFlow(DevicesState())

    val state: StateFlow<DevicesState> = mutableState.asStateFlow()

    init {
        devices.setDisabled(deviceIds = memory.disabled)
        scope.launch {
            devices.offered.collect { offered ->
                memory.see(connected = offered)
                showKnown()
            }
        }
        scope.launch {
            combine(devices.list, session.state.map { it.voiceOn }.distinctUntilChanged()) { list, voiceOn -> list to voiceOn }
                .collect { (list, voiceOn) -> onList(list = list, voiceOn = voiceOn) }
        }
    }

    fun onAction(action: DevicesAction) {
        val state: DevicesState = mutableState.value
        when (action) {
            is DevicesAction.Select -> if (state.available && state.devices.any { it.id == action.deviceId }) {
                devices.select(deviceId = action.deviceId)
            }
            is DevicesAction.Automatic -> if (state.available) devices.selectAutomatic()
            is DevicesAction.SelectInput -> if (state.available) devices.selectInput(input = action.input)
            is DevicesAction.SetEnabled -> {
                memory.setEnabled(id = action.deviceId, enabled = action.enabled)
                devices.setDisabled(deviceIds = memory.disabled)
                showKnown()
            }
            is DevicesAction.Remove -> if (state.known.any { it.id == action.deviceId && it.canRemove }) {
                memory.remove(id = action.deviceId)
                devices.setDisabled(deviceIds = memory.disabled)
                showKnown()
            }
        }
    }

    private fun showKnown() {
        val connected: Set<String> = devices.offered.value.map { it.id }.toSet()
        val known: List<DeviceSetting> = memory.devices.sortedBy { LIST_ORDER.indexOf(it.kind) }.map {
            DeviceSetting(id = it.id, name = it.name, kind = it.kind, enabled = it.enabled, connected = it.id in connected)
        }
        mutableState.value = mutableState.value.copy(known = known)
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
        mutableState.value = mutableState.value.copy(
            available = list.active,
            devices = shown,
            selectedByUser = list.chosenId,
            input = list.input,
        )
    }
}
