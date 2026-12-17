package io.github.npstash.gustaw.voicecode.core.ports

import io.github.npstash.gustaw.voicecode.core.model.ConnectionState
import java.time.Instant
import kotlin.time.Duration
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow

enum class AudioDeviceKind {
    Speaker,
    Earpiece,
    Wired,
    Bluetooth,

    /** A hearing aid that gets only sound: the microphone is the one of the phone. */
    HearingAid,
}

/** The choice of the user for the microphone. */
enum class AudioInput {
    /** The microphone of the output device, or the one of the phone if the device has none. */
    Automatic,

    /** The microphone of the phone, with each output device that has no microphone of its own. */
    Phone,
}

data class AudioDevice(
    val id: String,
    val name: String,
    val kind: AudioDeviceKind,
)

/**
 * The audio devices of the call. `active` is false while the audio mode for calls is off.
 * `selectedId` is the device that the call uses now. `waitingId` is the Bluetooth device of the choice while it
 * has no voice link: the call then uses another device. `chosenId` is the device that the user selected, or null
 * with the automatic order. It stays while the voice is off.
 */
data class AudioDeviceList(
    val active: Boolean,
    val devices: List<AudioDevice>,
    val selectedId: String?,
    val waitingId: String? = null,
    val chosenId: String? = null,
    val input: AudioInput = AudioInput.Automatic,
)

interface AudioDevices {
    val list: StateFlow<AudioDeviceList>

    /** Each output device that the phone offers now, also one that the app does not use. */
    val offered: StateFlow<List<AudioDevice>>

    /** The devices that the app must not use. They are not in `list`. */
    fun setDisabled(deviceIds: Set<String>)

    fun selectInput(input: AudioInput)

    /** Selects the device. For a Bluetooth device without a voice link, a try to open the link starts at once. */
    fun select(deviceId: String)

    /** Selects the automatic order: Bluetooth, then a wired headset, then the speaker. */
    fun selectAutomatic()
}

enum class PlayResult {
    Done,
    Failed,
}

/** The result of the check of the speech engines of the phone. */
sealed interface EngineCheck {
    /** An engine started. `name` is its name for the user. */
    data class Usable(val name: String) : EngineCheck

    /** No engine starts for the app, or none has a voice for each language. */
    data class NotUsable(val reason: String) : EngineCheck
}

interface SpeechEngine {
    /**
     * Starts an engine that has a voice for each language: the default engine of the system, else the next
     * engine that starts. An engine that runs is the answer at once.
     */
    suspend fun prepare(languages: List<String>): EngineCheck

    suspend fun canSpeak(language: String): Boolean

    /** Speaks the text and returns at the end of the speech. */
    suspend fun speak(text: String, language: String): PlayResult

    fun stop()

    /** Ends the engine and frees its resources. The next use starts it again. */
    fun shutdown()
}

/** One sound of the connect as the bytes of a WAV file. */
class SoundData(val number: Int, val wav: ByteArray)

interface SoundPlayer {
    fun load(sounds: List<SoundData>)

    /** Plays the sound and returns at its end. */
    suspend fun play(number: Int): PlayResult

    fun stop()
}

/** Decides if the audio of the microphone goes out. */
interface VoiceGate {
    val open: StateFlow<Boolean>
}

/** The sound at one time. Each value is from 0 to 1. `bands` has 16 frequency bands, the lowest one first. */
class SoundLevel(val bands: List<Float>, val speech: Float) {
    companion object {
        const val BANDS: Int = 16
        val Silence: SoundLevel = SoundLevel(bands = List(size = BANDS) { 0f }, speech = 0f)
    }
}

/** The level of the sound in each direction, for the picture only. Without sound it gives the silence. */
interface SoundMeter {
    fun microphone(): SoundLevel

    fun service(): SoundLevel
}

/** The network of the phone. */
interface NetworkWatch {
    /** One item each time the network of the phone returns or changes. */
    val changes: Flow<Unit>
}

/** The local file of the configuration, as the store read it. */
sealed interface LocalText {
    /** The file does not exist. */
    data object Absent : LocalText

    data class Present(val text: String) : LocalText

    /** The file exists, and the app cannot read it. The reason has no content of the file. */
    data class NotReadable(val reason: String) : LocalText
}

interface ConfigStore {
    /** The text of the file with the default values. */
    fun readDefaults(): String

    fun readLocal(): LocalText

    /** Writes the local file in one step. Gives the reason if it did not write: the file from before stays then. */
    fun writeLocal(text: String): String?

    /** The stored list of the audio devices, or null without one. */
    fun readDevices(): String?

    /** Writes the list of the audio devices. Gives the reason if it did not write. */
    fun writeDevices(text: String): String?
}

interface ForegroundControl {
    /** Starts the foreground service. Gives false if the system refused the start. */
    fun start(state: ConnectionState): Boolean

    fun update(state: ConnectionState)

    /**
     * Idle: the app makes no timed try to connect. The processor can sleep, and the notification says that the
     * app waits for the network or for the user.
     */
    fun setIdle(idle: Boolean)

    fun stop()
}

/** The answers of the user to the permissions that a connect needs. */
data class PermissionAnswer(
    val recordAudio: Boolean,
    val notifications: Boolean,
    val bluetooth: Boolean,
)

interface Permissions {
    /** Asks for each permission that the app does not have, and gives the answers. */
    suspend fun request(): PermissionAnswer
}

interface Clock {
    fun now(): Instant

    /** The time since a fixed start. It only goes forward: a change of the date of the device does not change it. */
    fun elapsed(): Duration

    suspend fun wait(duration: Duration)
}

interface AppLog {
    fun debug(message: String)

    fun info(message: String)

    fun warning(message: String)
}
