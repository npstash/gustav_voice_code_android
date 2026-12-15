package io.github.npstash.gustaw.voicecode.transport

import android.content.Context
import com.twilio.audioswitch.AudioDevice as SwitchDevice
import io.github.npstash.gustaw.voicecode.core.ports.AudioDevice
import io.github.npstash.gustaw.voicecode.core.ports.AudioDeviceKind
import io.github.npstash.gustaw.voicecode.core.ports.AudioDeviceList
import io.github.npstash.gustaw.voicecode.core.ports.AudioDevices
import io.livekit.android.audio.AudioSwitchHandler
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/**
 * The audio devices of the call. The device selection works only in the audio mode for calls:
 * the list is active while a room has the handler.
 */
internal class CallAudio(private val context: Context) : AudioDevices {
    private val inactive = AudioDeviceList(active = false, devices = emptyList(), selectedId = null)
    private val mutableList: MutableStateFlow<AudioDeviceList> = MutableStateFlow(inactive)
    private var handler: AudioSwitchHandler? = null

    override val list: StateFlow<AudioDeviceList> = mutableList

    /** Makes the handler of a new room. Its automatic order is Bluetooth, wired headset, speaker. */
    fun newHandler(): AudioSwitchHandler {
        val created = AudioSwitchHandler(context)
        created.preferredDeviceList = listOf(
            SwitchDevice.BluetoothHeadset::class.java,
            SwitchDevice.WiredHeadset::class.java,
            SwitchDevice.Speakerphone::class.java,
            SwitchDevice.Earpiece::class.java,
        )
        created.registerAudioDeviceChangeListener { devices, selected -> publish(devices = devices, selected = selected) }
        handler = created
        return created
    }

    /** The room of the handler ended. */
    fun release() {
        handler = null
        mutableList.value = inactive
    }

    override fun select(deviceId: String) {
        val active: AudioSwitchHandler = handler ?: return
        val device: SwitchDevice = active.availableAudioDevices.firstOrNull { id(device = it) == deviceId } ?: return
        active.selectDevice(device)
    }

    override fun selectAutomatic() {
        handler?.selectDevice(null)
    }

    private fun publish(devices: List<SwitchDevice>, selected: SwitchDevice?) {
        if (handler == null) {
            return
        }
        mutableList.value = AudioDeviceList(
            active = true,
            devices = devices.map { AudioDevice(id = id(device = it), name = it.name, kind = kind(device = it)) },
            selectedId = selected?.let { id(device = it) },
        )
    }

    private fun id(device: SwitchDevice): String = "${kind(device = device).name}:${device.name}"

    private fun kind(device: SwitchDevice): AudioDeviceKind = when (device) {
        is SwitchDevice.BluetoothHeadset -> AudioDeviceKind.Bluetooth
        is SwitchDevice.WiredHeadset -> AudioDeviceKind.Wired
        is SwitchDevice.Earpiece -> AudioDeviceKind.Earpiece
        is SwitchDevice.Speakerphone -> AudioDeviceKind.Speaker
    }
}
