package io.github.npstash.gustaw.voicecode.transport

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.media.AudioAttributes
import android.media.AudioDeviceInfo
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioRecordingConfiguration
import android.media.AudioTrack
import android.media.MediaRecorder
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
 * This class only connects the system to [CallRoute]: it gives the reports of the system as they are, and it
 * switches the device switch on and off, selects a device and plays silence when the machine says so. Each event goes to the main thread.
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
            route.send(event = AudioEvent.Mode(audio = audio, mode = systemMode(mode = mode)))
        }
        val onFocus: AudioManager.OnAudioFocusChangeListener = AudioManager.OnAudioFocusChangeListener { change ->
            main.post { route.send(event = AudioEvent.FocusChanged(audio = audio, change = focusChange(change = change))) }
        }
        val onRecordings: AudioManager.AudioRecordingCallback = object : AudioManager.AudioRecordingCallback() {
            override fun onRecordingConfigChanged(configs: List<AudioRecordingConfiguration>) {
                route.send(event = AudioEvent.Recordings(audio = audio, voice = voiceRecordings(configs = configs)))
            }
        }
        val onVoiceLink: BroadcastReceiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context?, intent: Intent?) {
                val state: Int = intent?.getIntExtra(AudioManager.EXTRA_SCO_AUDIO_STATE, VOICE_LINK_UNKNOWN) ?: return
                // The first broadcast gives the state from before the registration.
                if (!isInitialStickyBroadcast) {
                    route.send(event = AudioEvent.LinkState(audio = audio, report = linkReport(state = state)))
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
    private var silence: AudioTrack? = null

    /** The recorders of the SDK that run, as their state callbacks report it. A room is a key of the room link. */
    private val ownRecorders: OwnRecorders = OwnRecorders()

    private val mutableGate: MutableStateFlow<Boolean> = MutableStateFlow(true)
    private val mutableOn: MutableStateFlow<Boolean> = MutableStateFlow(false)

    private val route: CallRoute = CallRoute(
        scope = scope,
        log = log,
        switchOn = { audio -> switchOn(audio = audio) },
        switchOff = { switchOff() },
        select = { deviceId -> selectInSwitch(deviceId = deviceId) },
        keepMode = { on -> if (on) playSilence() else stopSilence() },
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
        audioManager.registerAudioRecordingCallback(started.onRecordings, main)
        // The route of the system at this time is from before the start: only a later event shows a voice link.
        route.send(event = AudioEvent.Mode(audio = audio, mode = systemMode(mode = audioManager.mode)))
        // The recorders of the app come before the first reading of the recordings: the machine needs them for it.
        route.send(
            event = AudioEvent.OwnRecordings(audio = audio, running = ownRecorders.running, stopping = ownRecorders.stopping),
        )
        sendRecordings(audio = audio)
        created.start()
    }

    private fun sendRecordings(audio: Int) {
        val voice: Int = voiceRecordings(configs = audioManager.activeRecordingConfigurations)
        route.send(event = AudioEvent.Recordings(audio = audio, voice = voice))
    }

    /** Android does not tell which app has a recording: the number is of all apps. */
    private fun voiceRecordings(configs: List<AudioRecordingConfiguration>): Int =
        configs.count { it.clientAudioSource == MediaRecorder.AudioSource.VOICE_COMMUNICATION }

    /** A room starts: its recorder can report from now. */
    fun onRoomStarted(room: RoomKey) {
        ownRecorders.roomStarted(room = room)
    }

    /** A room ended: its recorder does not count any more, also if its stop comes later or never. */
    fun onRoomEnded(room: RoomKey) {
        ownRecorders.roomEnded(room = room)
        sendOwnRecordings()
    }

    /**
     * The recorder of the room started or stopped. Android does not tell which app has a recording: this
     * report takes the recordings of the app out of the count.
     */
    fun onOwnRecording(room: RoomKey, running: Boolean) {
        ownRecorders.report(room = room, running = running)
        sendOwnRecordings()
    }

    private fun sendOwnRecordings() {
        active?.let {
            route.send(
                event = AudioEvent.OwnRecordings(audio = it.audio, running = ownRecorders.running, stopping = ownRecorders.stopping),
            )
        }
    }

    private fun voiceAttributes(): AudioAttributes = AudioAttributes.Builder()
        .setUsage(AudioAttributes.USAGE_VOICE_COMMUNICATION)
        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
        .build()

    /**
     * Plays silence with the usage for voice communication. Android takes the audio mode for calls from an app
     * that plays and records nothing for some seconds. The app records nothing here.
     */
    private fun playSilence() {
        if (silence != null) {
            return
        }
        try {
            val frames: Int = SILENCE_SAMPLE_RATE / 10
            val track: AudioTrack = AudioTrack.Builder()
                .setAudioFormat(
                    AudioFormat.Builder()
                        .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                        .setSampleRate(SILENCE_SAMPLE_RATE)
                        .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                        .build(),
                )
                .setAudioAttributes(voiceAttributes())
                .setBufferSizeInBytes(frames * BYTES_PER_FRAME)
                .setTransferMode(AudioTrack.MODE_STATIC)
                .build()
            silence = track
            track.write(ShortArray(size = frames), 0, frames)
            track.setLoopPoints(0, frames, -1)
            track.play()
            log.info(message = "The app has no room: it plays silence, so that the audio mode for calls stays")
        } catch (error: IllegalStateException) {
            log.warning(message = "The silence for the audio mode did not start: $error")
        } catch (error: UnsupportedOperationException) {
            log.warning(message = "The silence for the audio mode did not start: $error")
        } catch (error: IllegalArgumentException) {
            log.warning(message = "The silence for the audio mode did not start: $error")
        }
    }

    private fun stopSilence() {
        val track: AudioTrack = silence ?: return
        silence = null
        try {
            track.pause()
        } catch (error: IllegalStateException) {
            log.warning(message = "The silence for the audio mode did not stop: $error")
        }
        track.release()
    }

    private fun switchOff() {
        val ended: Active = active ?: return
        active = null
        ended.handler.stop()
        audioManager.removeOnCommunicationDeviceChangedListener(ended.onRoute)
        audioManager.removeOnModeChangedListener(ended.onMode)
        ended.handler.unregisterOnAudioFocusChangeListener(ended.onFocus)
        audioManager.unregisterAudioRecordingCallback(ended.onRecordings)
        stopSilence()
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

    private fun systemMode(mode: Int): SystemMode = when (mode) {
        AudioManager.MODE_NORMAL -> SystemMode.Normal
        AudioManager.MODE_RINGTONE -> SystemMode.Ringtone
        AudioManager.MODE_IN_CALL -> SystemMode.InCall
        AudioManager.MODE_IN_COMMUNICATION -> SystemMode.InCommunication
        AudioManager.MODE_CALL_SCREENING -> SystemMode.CallScreening
        else -> SystemMode.Other
    }

    private fun focusChange(change: Int): FocusChange = when (change) {
        AudioManager.AUDIOFOCUS_GAIN -> FocusChange.Gain
        AudioManager.AUDIOFOCUS_LOSS -> FocusChange.Loss
        AudioManager.AUDIOFOCUS_LOSS_TRANSIENT -> FocusChange.LossForATime
        AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK -> FocusChange.LossWithDuck
        else -> FocusChange.Other
    }

    private fun linkReport(state: Int): LinkReport = when (state) {
        AudioManager.SCO_AUDIO_STATE_CONNECTED -> LinkReport.Open
        AudioManager.SCO_AUDIO_STATE_CONNECTING -> LinkReport.Opening
        AudioManager.SCO_AUDIO_STATE_DISCONNECTED -> LinkReport.Closed
        AudioManager.SCO_AUDIO_STATE_ERROR -> LinkReport.Error
        else -> LinkReport.Other
    }

    private companion object {
        const val VOICE_LINK_UNKNOWN: Int = Int.MIN_VALUE
        const val SILENCE_SAMPLE_RATE: Int = 16_000
        const val BYTES_PER_FRAME: Int = 2
    }
}
