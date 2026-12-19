package io.github.npstash.gustav.voicecode.transport

import android.Manifest
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothHeadset
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.media.AudioAttributes
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioRecordingConfiguration
import android.media.AudioTrack
import android.media.MediaRecorder
import android.os.Handler
import android.os.Looper
import com.twilio.audioswitch.AudioDevice as SwitchDevice
import io.github.npstash.gustav.voicecode.core.ports.AppLog
import io.github.npstash.gustav.voicecode.core.ports.AudioDevice
import io.github.npstash.gustav.voicecode.core.ports.AudioDeviceKind
import io.github.npstash.gustav.voicecode.core.ports.AudioDeviceList
import io.github.npstash.gustav.voicecode.core.ports.AudioDevices
import io.github.npstash.gustav.voicecode.core.ports.AudioInput
import io.github.npstash.gustav.voicecode.core.ports.VoiceGate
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
    /** The listeners of the system of one start of the audio, and its device switch: null while the voice is off. */
    private inner class Active(val audio: Int, val handler: AudioSwitchHandler?) {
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
                reports.recordings(voice = voiceRecordings(configs = configs))
            }
        }
        /** The device switch does not know hearing aids: the app looks for them itself. */
        val onDevices: AudioDeviceCallback = object : AudioDeviceCallback() {
            override fun onAudioDevicesAdded(added: Array<out AudioDeviceInfo>?) = reportDevices(audio = audio)

            override fun onAudioDevicesRemoved(removed: Array<out AudioDeviceInfo>?) = reportDevices(audio = audio)
        }
        /** A headset or a car connects or disconnects: Android can hide it while hearing aids are connected. */
        val onHeadsets: BroadcastReceiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context?, intent: Intent?) {
                if (!isInitialStickyBroadcast) reportDevices(audio = audio)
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
    private var disabled: Set<String> = emptySet()

    /** The hearing aid that the app selected itself, or null while the device switch has the selection. */
    private var hearingAid: String? = null

    /** The headset profile of Bluetooth, or null while Android did not give it. */
    private var headsets: BluetoothHeadset? = null

    /** The headset or car whose voice link the app opened in the way of a voice assistant, or null. */
    private var assistantLink: BluetoothDevice? = null
    private val mutableOffered: MutableStateFlow<List<AudioDevice>> = MutableStateFlow(emptyList())
    private val mutableInput: MutableStateFlow<AudioInput> = MutableStateFlow(AudioInput.Automatic)

    override val offered: StateFlow<List<AudioDevice>> = mutableOffered

    /** The recorders of the SDK that run, as their state callbacks report it. A room is a key of the room link. */
    private val reports: RecordingReports = RecordingReports(send = { event -> route.send(event = event) })

    private val mutableGate: MutableStateFlow<Boolean> = MutableStateFlow(true)
    private val mutableOn: MutableStateFlow<Boolean> = MutableStateFlow(false)

    private val route: CallRoute = CallRoute(
        scope = scope,
        log = log,
        switchOn = { audio -> switchOn(audio = audio) },
        watch = { audio -> watchCalls(started = Active(audio = audio, handler = null)) },
        switchOff = { switchOff() },
        select = { deviceId -> selectInSwitch(deviceId = deviceId) },
        keepMode = { on -> if (on) playSilence() else stopSilence() },
        show = { view ->
            mutableList.value = view.list.copy(input = mutableInput.value)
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

    init {
        try {
            context.getSystemService(BluetoothManager::class.java)?.adapter?.getProfileProxy(
                context,
                object : BluetoothProfile.ServiceListener {
                    override fun onServiceConnected(profile: Int, proxy: BluetoothProfile) {
                        main.post { headsets = proxy as? BluetoothHeadset }
                    }

                    override fun onServiceDisconnected(profile: Int) {
                        main.post { headsets = null }
                    }
                },
                BluetoothProfile.HEADSET,
            )
        } catch (error: SecurityException) {
            log.warning(message = "No permission for the Bluetooth devices: $error")
        }
    }

    /** Switches the audio on for a room, if it is off: the audio mode for calls and the device selection. */
    fun start() {
        route.send(event = AudioEvent.Start)
    }

    /** The app left the room and joins again: the audio stays on for a limited time. */
    fun roomLeft() {
        route.send(event = AudioEvent.RoomLeft)
    }

    /** The user switched the voice off: the audio goes off, and the app sees only if a call is active. */
    fun pause() {
        route.send(event = AudioEvent.Pause)
    }

    /** Switches the audio off: the audio mode, the device selection and the voice link end. */
    fun release() {
        selectInput(input = AudioInput.Automatic)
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
        hearingAid = null
        created.registerAudioDeviceChangeListener { _, _ -> main.post { reportDevices(audio = audio) } }
        context.registerReceiver(
            started.onHeadsets,
            IntentFilter(BluetoothHeadset.ACTION_CONNECTION_STATE_CHANGED),
            Context.RECEIVER_NOT_EXPORTED,
        )
        audioManager.registerAudioDeviceCallback(started.onDevices, main)
        audioManager.addOnCommunicationDeviceChangedListener(mainExecutor, started.onRoute)
        created.registerOnAudioFocusChangeListener(started.onFocus)
        context.registerReceiver(
            started.onVoiceLink,
            IntentFilter(AudioManager.ACTION_SCO_AUDIO_STATE_UPDATED),
            Context.RECEIVER_NOT_EXPORTED,
        )
        // The route of the system at this time is from before the start: only a later event shows a voice link.
        watchCalls(started = started)
        created.start()
    }

    /** Starts the listeners that show a call, and gives the state of the system at this time. */
    private fun watchCalls(started: Active) {
        active = started
        val audio: Int = started.audio
        audioManager.addOnModeChangedListener(mainExecutor, started.onMode)
        audioManager.registerAudioRecordingCallback(started.onRecordings, main)
        route.send(event = AudioEvent.Mode(audio = audio, mode = systemMode(mode = audioManager.mode)))
        reports.audioStarted(audio = audio, voice = voiceRecordings(configs = audioManager.activeRecordingConfigurations))
    }

    /** Android does not tell which app has a recording: the number is of all apps. */
    private fun voiceRecordings(configs: List<AudioRecordingConfiguration>): Int =
        configs.count { it.clientAudioSource == MediaRecorder.AudioSource.VOICE_COMMUNICATION }

    /** A room starts: its recorder can report from now. */
    fun onRoomStarted(room: RoomKey) {
        reports.roomStarted(room = room)
    }

    /** A room ended: its recorder does not count any more, also if its stop comes later or never. */
    fun onRoomEnded(room: RoomKey) {
        reports.roomEnded(room = room)
    }

    /**
     * The recorder of the room started or stopped. Android does not tell which app has a recording: this
     * report takes the recordings of the app out of the count.
     */
    fun onOwnRecording(room: RoomKey, running: Boolean) {
        reports.ownRecording(room = room, running = running)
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
        ended.handler?.let { handler ->
            handler.stop()
            audioManager.unregisterAudioDeviceCallback(ended.onDevices)
            context.unregisterReceiver(ended.onHeadsets)
            closeAssistantLink()
            if (hearingAid != null) {
                hearingAid = null
                audioManager.clearCommunicationDevice()
            }
            mutableOffered.value = emptyList()
            audioManager.removeOnCommunicationDeviceChangedListener(ended.onRoute)
            handler.unregisterOnAudioFocusChangeListener(ended.onFocus)
            context.unregisterReceiver(ended.onVoiceLink)
        }
        audioManager.removeOnModeChangedListener(ended.onMode)
        audioManager.unregisterAudioRecordingCallback(ended.onRecordings)
        reports.audioEnded()
        stopSilence()
    }

    /** Gives the devices of the device switch and the hearing aids, without the ones that the user switched off. */
    private fun reportDevices(audio: Int) {
        val current: Active = active?.takeIf { it.audio == audio } ?: return
        val handler: AudioSwitchHandler = current.handler ?: return
        val aids: List<AudioDevice> = hearingAids().map { aidDevice(info = it) }
        val all: List<AudioDevice> = (
            handler.availableAudioDevices.map { AudioDevice(id = id(device = it), name = it.name, kind = kind(device = it)) } +
                hiddenHeadsets(aids = aids).map { it.first } + aids
            ).distinctBy { it.id }
        assistantLink?.let { useAssistantLink(device = it) }
        if (hearingAid != null && aids.none { it.id == hearingAid }) {
            hearingAid = null
        }
        // The device switch selects its own device at each change of its list: the hearing aid comes back.
        hearingAid?.let { selectHearingAid(deviceId = it) }
        val selectedId: String? = hearingAid ?: handler.selectedAudioDevice?.let { id(device = it) }
        mutableOffered.value = all
        route.send(event = AudioEvent.Devices(audio = audio, devices = all.filter { it.id !in disabled }, selectedId = selectedId))
    }

    /**
     * The headsets and cars of the headset profile while hearing aids are connected. Android then offers only the
     * hearing aids for calls, and it does not open the voice link of a headset for a call.
     */
    private fun hiddenHeadsets(aids: List<AudioDevice>): List<Pair<AudioDevice, BluetoothDevice>> {
        if (aids.isEmpty() || !bluetoothAllowed()) {
            return emptyList()
        }
        val profile: BluetoothHeadset = headsets ?: return emptyList()
        return try {
            profile.connectedDevices.mapNotNull { device ->
                val name: String = device.name ?: return@mapNotNull null
                AudioDevice(id = "${AudioDeviceKind.Bluetooth.name}:$name", name = name, kind = AudioDeviceKind.Bluetooth) to device
            }
        } catch (error: SecurityException) {
            log.warning(message = "No permission for the Bluetooth devices: $error")
            emptyList()
        }
    }

    /** The user gave the permission for the Bluetooth devices. Without it, the app sees no hidden headset. */
    private fun bluetoothAllowed(): Boolean =
        context.checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED

    /** Opens the voice link in the way of a voice assistant. Android then offers the device for calls. */
    private fun openAssistantLink(device: BluetoothDevice) {
        if (assistantLink == device || !bluetoothAllowed()) {
            return
        }
        closeAssistantLink()
        hearingAid = null
        val opened: Boolean = try {
            headsets?.startVoiceRecognition(device) == true
        } catch (error: SecurityException) {
            false
        }
        if (opened) {
            assistantLink = device
            useAssistantLink(device = device)
        } else {
            log.warning(message = "Android did not open the voice link of ${nameOf(device = device)} for the app")
        }
    }

    private fun nameOf(device: BluetoothDevice): String? = try {
        device.name
    } catch (_: SecurityException) {
        null
    }

    /** Selects the device for calls as soon as Android offers it. */
    private fun useAssistantLink(device: BluetoothDevice) {
        if (!bluetoothAllowed()) {
            return
        }
        val info: AudioDeviceInfo = audioManager.availableCommunicationDevices.firstOrNull {
            it.type == AudioDeviceInfo.TYPE_BLUETOOTH_SCO && it.productName.toString() == nameOf(device = device)
        } ?: return
        if (audioManager.communicationDevice?.id != info.id) {
            audioManager.setCommunicationDevice(info)
        }
    }

    private fun closeAssistantLink() {
        val device: BluetoothDevice = assistantLink ?: return
        assistantLink = null
        if (!bluetoothAllowed()) {
            return
        }
        try {
            headsets?.stopVoiceRecognition(device)
        } catch (_: SecurityException) {
            // Without the permission, the link was not opened.
        }
    }

    private fun hearingAids(): List<AudioDeviceInfo> =
        audioManager.availableCommunicationDevices.filter { it.type == AudioDeviceInfo.TYPE_HEARING_AID }

    private fun aidDevice(info: AudioDeviceInfo): AudioDevice {
        val name: String = info.productName.toString()
        return AudioDevice(id = "${AudioDeviceKind.HearingAid.name}:$name", name = name, kind = AudioDeviceKind.HearingAid)
    }

    private fun selectHearingAid(deviceId: String) {
        val info: AudioDeviceInfo = hearingAids().firstOrNull { aidDevice(info = it).id == deviceId } ?: return
        hearingAid = deviceId
        if (audioManager.communicationDevice?.type != AudioDeviceInfo.TYPE_HEARING_AID && !audioManager.setCommunicationDevice(info)) {
            log.warning(message = "Android did not select the hearing aid")
        }
    }

    private fun selectInSwitch(deviceId: String) {
        val current: Active = active ?: return
        val handler: AudioSwitchHandler = current.handler ?: return
        val aids: List<AudioDevice> = hearingAids().map { aidDevice(info = it) }
        val headset: BluetoothDevice? = hiddenHeadsets(aids = aids).firstOrNull { it.first.id == deviceId }?.second
        if (headset != null) {
            openAssistantLink(device = headset)
        } else if (aids.any { it.id == deviceId }) {
            closeAssistantLink()
            selectHearingAid(deviceId = deviceId)
        } else {
            closeAssistantLink()
            val device: SwitchDevice = handler.availableAudioDevices.firstOrNull { id(device = it) == deviceId } ?: return
            val before: String? = hearingAid
            hearingAid = null
            handler.selectDevice(device)
            if (before != null) {
                // The device switch can have this device selected already: then it does nothing.
                audioManager.availableCommunicationDevices.firstOrNull { kind(info = it) == kind(device = device) }
                    ?.let { audioManager.setCommunicationDevice(it) }
            }
        }
        main.post { reportDevices(audio = current.audio) }
    }

    override fun setDisabled(deviceIds: Set<String>) {
        disabled = deviceIds
        active?.let { reportDevices(audio = it.audio) }
    }

    override fun selectInput(input: AudioInput) {
        mutableInput.value = input
        mutableList.value = mutableList.value.copy(input = input)
    }

    override fun select(deviceId: String) {
        route.send(event = AudioEvent.Choose(deviceId = deviceId))
    }

    override fun selectAutomatic() {
        route.send(event = AudioEvent.Choose(deviceId = null))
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
        AudioDeviceInfo.TYPE_HEARING_AID -> AudioDeviceKind.HearingAid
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
