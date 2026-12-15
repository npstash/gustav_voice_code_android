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
import io.livekit.android.audio.AudioHandler
import io.livekit.android.audio.AudioSwitchHandler
import java.util.concurrent.Executor
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/**
 * The audio of the call: the audio mode for calls, the device selection and the voice link. It lives across
 * the rooms: the app switches it on after the answer of the service, keeps it while the app joins again, and
 * switches it off when the connection ends for good. The SDK gets a handler that does nothing, so that a join
 * does not switch the audio on. The list of the devices is active while the audio is on.
 *
 * This class only connects the system to [CallRoute]: it gives the events of the system, and it switches the
 * device switch on and off and selects a device when the machine says so. Each event goes to the main thread.
 */
internal class CallAudio(
    private val context: Context,
    private val log: AppLog,
    scope: CoroutineScope,
) : AudioDevices {
    /** The device switch and the listeners of the system of one start of the audio. */
    private inner class Active(val audio: Int, val handler: AudioSwitchHandler) {
        val onRoute: AudioManager.OnCommunicationDeviceChangedListener =
            AudioManager.OnCommunicationDeviceChangedListener { device ->
                route.send(event = AudioEvent.Route(audio = audio, kind = kind(info = device)))
            }
        val onMode: AudioManager.OnModeChangedListener = AudioManager.OnModeChangedListener { mode ->
            route.send(event = AudioEvent.ModeCall(audio = audio, active = isPhoneCall(mode = mode)))
        }

        /** A loss of the focus for a time is a call of another app. A loss with no end is not: no event ends it. */
        val onFocus: AudioManager.OnAudioFocusChangeListener = AudioManager.OnAudioFocusChangeListener { change ->
            main.post {
                route.send(
                    event = AudioEvent.FocusCall(audio = audio, active = change == AudioManager.AUDIOFOCUS_LOSS_TRANSIENT),
                )
            }
        }
        val onVoiceLink: BroadcastReceiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context?, intent: Intent?) {
                val state: Int = intent?.getIntExtra(AudioManager.EXTRA_SCO_AUDIO_STATE, VOICE_LINK_UNKNOWN) ?: return
                // The first broadcast gives the state from before the registration.
                val closed: Boolean =
                    state == AudioManager.SCO_AUDIO_STATE_DISCONNECTED || state == AudioManager.SCO_AUDIO_STATE_ERROR
                if (closed && !isInitialStickyBroadcast) {
                    route.send(event = AudioEvent.LinkClosed(audio = audio))
                }
            }
        }
    }

    private val inactive = AudioDeviceList(active = false, devices = emptyList(), selectedId = null)
    private val mutableList: MutableStateFlow<AudioDeviceList> = MutableStateFlow(inactive)
    private val audioManager: AudioManager = context.getSystemService(AudioManager::class.java)
    private val main: Handler = Handler(Looper.getMainLooper())
    private val mainExecutor: Executor = Executor { task -> main.post(task) }
    private var active: Active? = null

    private val mutableGate: MutableStateFlow<Boolean> = MutableStateFlow(true)
    private val mutableOn: MutableStateFlow<Boolean> = MutableStateFlow(false)

    private val route: CallRoute = CallRoute(
        scope = scope,
        log = log,
        switchOn = { audio -> switchOn(audio = audio) },
        switchOff = { switchOff() },
        select = { deviceId -> selectInSwitch(deviceId = deviceId) },
        show = { view ->
            mutableList.value = view.list
            mutableGate.value = view.gateOpen
            mutableOn.value = view.list.active
        },
    )

    override val list: StateFlow<AudioDeviceList> = mutableList

    /** Closed while another call has the audio of the system. */
    val gate: VoiceGate = object : VoiceGate {
        override val open: StateFlow<Boolean> = mutableGate
    }

    /** The SDK calls this handler at each join and at each leave. The audio does not follow the rooms. */
    val sdkHandler: AudioHandler = object : AudioHandler {
        override fun start() = Unit

        override fun stop() = Unit
    }

    /** True while the audio is on. */
    val on: StateFlow<Boolean> = mutableOn

    /** Switches the audio on for a room, if it is off: the audio mode for calls and the device selection. */
    fun start() {
        route.send(event = AudioEvent.Start)
    }

    /** The app left the room and joins again: the audio stays on for a limited time. */
    fun roomLeft() {
        route.send(event = AudioEvent.RoomLeft)
    }

    /** Switches the audio off: the audio mode, the device selection and the voice link end. */
    fun release() {
        route.send(event = AudioEvent.Stop)
    }

    private fun switchOn(audio: Int) {
        val created = AudioSwitchHandler(context)
        created.preferredDeviceList = listOf(
            SwitchDevice.BluetoothHeadset::class.java,
            SwitchDevice.WiredHeadset::class.java,
            SwitchDevice.Speakerphone::class.java,
            SwitchDevice.Earpiece::class.java,
        )
        val started = Active(audio = audio, handler = created)
        active = started
        created.registerAudioDeviceChangeListener { devices, selected ->
            val list: List<AudioDevice> =
                devices.map { AudioDevice(id = id(device = it), name = it.name, kind = kind(device = it)) }
            val selectedId: String? = selected?.let { id(device = it) }
            main.post { route.send(event = AudioEvent.Devices(audio = audio, devices = list, selectedId = selectedId)) }
        }
        audioManager.addOnCommunicationDeviceChangedListener(mainExecutor, started.onRoute)
        audioManager.addOnModeChangedListener(mainExecutor, started.onMode)
        created.registerOnAudioFocusChangeListener(started.onFocus)
        context.registerReceiver(
            started.onVoiceLink,
            IntentFilter(AudioManager.ACTION_SCO_AUDIO_STATE_UPDATED),
            Context.RECEIVER_NOT_EXPORTED,
        )
        // The route of the system at this time is from before the start: only a later event shows a voice link.
        route.send(event = AudioEvent.ModeCall(audio = audio, active = isPhoneCall(mode = audioManager.mode)))
        created.start()
    }

    private fun switchOff() {
        val ended: Active = active ?: return
        active = null
        ended.handler.stop()
        audioManager.removeOnCommunicationDeviceChangedListener(ended.onRoute)
        audioManager.removeOnModeChangedListener(ended.onMode)
        ended.handler.unregisterOnAudioFocusChangeListener(ended.onFocus)
        context.unregisterReceiver(ended.onVoiceLink)
    }

    private fun selectInSwitch(deviceId: String) {
        val handler: AudioSwitchHandler = active?.handler ?: return
        val device: SwitchDevice = handler.availableAudioDevices.firstOrNull { id(device = it) == deviceId } ?: return
        handler.selectDevice(device)
    }

    override fun select(deviceId: String) {
        route.send(event = AudioEvent.Choose(deviceId = deviceId))
    }

    override fun selectAutomatic() {
        route.send(event = AudioEvent.Choose(deviceId = null))
    }

    override fun useWaiting() {
        route.send(event = AudioEvent.Use)
    }

    override fun releaseBluetooth() {
        route.send(event = AudioEvent.Release)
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
