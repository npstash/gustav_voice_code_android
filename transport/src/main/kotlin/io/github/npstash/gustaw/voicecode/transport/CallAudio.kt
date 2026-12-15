package io.github.npstash.gustaw.voicecode.transport

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.os.Handler
import android.os.Looper
import com.twilio.audioswitch.AudioDevice as SwitchDevice
import io.github.npstash.gustaw.voicecode.core.ports.AppLog
import io.github.npstash.gustaw.voicecode.core.ports.AudioDevice
import io.github.npstash.gustaw.voicecode.core.ports.AudioDeviceKind
import io.github.npstash.gustaw.voicecode.core.ports.AudioDeviceList
import io.github.npstash.gustaw.voicecode.core.ports.AudioDevices
import io.github.npstash.gustaw.voicecode.core.ports.VoiceGate
import io.livekit.android.audio.AudioSwitchHandler
import java.util.concurrent.Executor
import kotlin.time.TimeSource
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/**
 * The audio devices of the call. The device selection works only in the audio mode for calls:
 * the list is active while a room has the handler.
 *
 * This class only connects the events of the system to [CallRoute], which selects the device and finds a call
 * of the system. Each event goes to the main thread.
 */
internal class CallAudio(
    private val context: Context,
    private val log: AppLog,
    private val scope: CoroutineScope,
) : AudioDevices {
    /** The handler of one room with its route and the listeners of the system. */
    private inner class Active(val handler: AudioSwitchHandler) {
        val route: CallRoute = CallRoute(
            scope = scope,
            log = log,
            time = TimeSource.Monotonic,
            select = { deviceId -> selectInSwitch(deviceId = deviceId) },
            publish = { list -> if (active === this) mutableList.value = list },
            onCall = { call -> if (active === this) mutableGate.value = !call },
        )
        val onRoute: AudioManager.OnCommunicationDeviceChangedListener =
            AudioManager.OnCommunicationDeviceChangedListener { device -> route.onRoute(kind = kind(info = device)) }
        val onMode: AudioManager.OnModeChangedListener =
            AudioManager.OnModeChangedListener { mode -> route.onModeCall(active = isPhoneCall(mode = mode)) }

        /** A loss of the focus for a time is a call of another app. A loss with no end is not: no event ends it. */
        val onFocus: AudioManager.OnAudioFocusChangeListener = AudioManager.OnAudioFocusChangeListener { change ->
            main.post {
                if (active === this) {
                    route.onFocusCall(active = change == AudioManager.AUDIOFOCUS_LOSS_TRANSIENT)
                }
            }
        }
        val onVoiceLink: BroadcastReceiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context?, intent: Intent?) {
                val state: Int = intent?.getIntExtra(AudioManager.EXTRA_SCO_AUDIO_STATE, VOICE_LINK_UNKNOWN) ?: return
                // The first broadcast gives the state from before the registration.
                val closed: Boolean =
                    state == AudioManager.SCO_AUDIO_STATE_DISCONNECTED || state == AudioManager.SCO_AUDIO_STATE_ERROR
                if (closed && !isInitialStickyBroadcast) {
                    route.onLinkClosed()
                }
            }
        }

        private fun selectInSwitch(deviceId: String) {
            val device: SwitchDevice = handler.availableAudioDevices.firstOrNull { id(device = it) == deviceId } ?: return
            handler.selectDevice(device)
        }
    }

    private val inactive = AudioDeviceList(active = false, devices = emptyList(), selectedId = null)
    private val mutableList: MutableStateFlow<AudioDeviceList> = MutableStateFlow(inactive)
    private val audioManager: AudioManager = context.getSystemService(AudioManager::class.java)
    private val main: Handler = Handler(Looper.getMainLooper())
    private val mainExecutor: Executor = Executor { task -> main.post(task) }
    private var active: Active? = null

    private val mutableGate: MutableStateFlow<Boolean> = MutableStateFlow(true)

    override val list: StateFlow<AudioDeviceList> = mutableList

    /** Closed while another call has the audio of the system. */
    val gate: VoiceGate = object : VoiceGate {
        override val open: StateFlow<Boolean> = mutableGate
    }

    /** Makes the handler of a new room. The route of the room selects each device of the handler. */
    fun newHandler(): AudioSwitchHandler {
        release()
        val created = AudioSwitchHandler(context)
        created.preferredDeviceList = listOf(
            SwitchDevice.BluetoothHeadset::class.java,
            SwitchDevice.WiredHeadset::class.java,
            SwitchDevice.Speakerphone::class.java,
            SwitchDevice.Earpiece::class.java,
        )
        val room = Active(handler = created)
        active = room
        created.registerAudioDeviceChangeListener { devices, selected ->
            val list: List<AudioDevice> =
                devices.map { AudioDevice(id = id(device = it), name = it.name, kind = kind(device = it)) }
            val selectedId: String? = selected?.let { id(device = it) }
            main.post { if (active === room) room.route.onDevices(devices = list, selectedId = selectedId) }
        }
        audioManager.addOnCommunicationDeviceChangedListener(mainExecutor, room.onRoute)
        audioManager.addOnModeChangedListener(mainExecutor, room.onMode)
        created.registerOnAudioFocusChangeListener(room.onFocus)
        context.registerReceiver(
            room.onVoiceLink,
            IntentFilter(AudioManager.ACTION_SCO_AUDIO_STATE_UPDATED),
            Context.RECEIVER_NOT_EXPORTED,
        )
        room.route.onModeCall(active = isPhoneCall(mode = audioManager.mode))
        room.route.onRoute(kind = kind(info = audioManager.communicationDevice))
        return created
    }

    /** The room of the handler ended. */
    fun release() {
        val room: Active = active ?: return
        active = null
        audioManager.removeOnCommunicationDeviceChangedListener(room.onRoute)
        audioManager.removeOnModeChangedListener(room.onMode)
        room.handler.unregisterOnAudioFocusChangeListener(room.onFocus)
        context.unregisterReceiver(room.onVoiceLink)
        room.route.close()
        mutableList.value = inactive
        mutableGate.value = true
    }

    override fun select(deviceId: String) {
        active?.route?.choose(deviceId = deviceId)
    }

    override fun selectAutomatic() {
        active?.route?.choose(deviceId = null)
    }

    override fun useWaiting() {
        active?.route?.use()
    }

    private fun id(device: SwitchDevice): String = "${kind(device = device).name}:${device.name}"

    private fun kind(device: SwitchDevice): AudioDeviceKind = when (device) {
        is SwitchDevice.BluetoothHeadset -> AudioDeviceKind.Bluetooth
        is SwitchDevice.WiredHeadset -> AudioDeviceKind.Wired
        is SwitchDevice.Earpiece -> AudioDeviceKind.Earpiece
        is SwitchDevice.Speakerphone -> AudioDeviceKind.Speaker
    }

    /** The kind of a device of the system, with the same types as the device switch. */
    private fun kind(info: AudioDeviceInfo?): AudioDeviceKind? = when (info?.type) {
        AudioDeviceInfo.TYPE_BLUETOOTH_SCO,
        AudioDeviceInfo.TYPE_BLUETOOTH_A2DP,
        AudioDeviceInfo.TYPE_BLE_HEADSET,
        AudioDeviceInfo.TYPE_BLE_SPEAKER,
        -> AudioDeviceKind.Bluetooth
        AudioDeviceInfo.TYPE_WIRED_HEADSET,
        AudioDeviceInfo.TYPE_WIRED_HEADPHONES,
        AudioDeviceInfo.TYPE_USB_HEADSET,
        -> AudioDeviceKind.Wired
        AudioDeviceInfo.TYPE_BUILTIN_EARPIECE -> AudioDeviceKind.Earpiece
        AudioDeviceInfo.TYPE_BUILTIN_SPEAKER -> AudioDeviceKind.Speaker
        else -> null
    }

    private fun isPhoneCall(mode: Int): Boolean = mode == AudioManager.MODE_RINGTONE ||
        mode == AudioManager.MODE_IN_CALL || mode == AudioManager.MODE_CALL_SCREENING

    private companion object {
        const val VOICE_LINK_UNKNOWN: Int = Int.MIN_VALUE
    }
}
