package io.github.npstash.gustaw.voicecode.core.ports

import io.github.npstash.gustaw.voicecode.core.model.ConnectionState
import java.time.Instant
import kotlin.time.Duration
import kotlinx.coroutines.flow.StateFlow

enum class AudioDeviceKind {
    Speaker,
    Earpiece,
    Wired,
    Bluetooth,
}

data class AudioDevice(
    val id: String,
    val name: String,
    val kind: AudioDeviceKind,
)

/** The audio devices of the call. `active` is false while the audio mode for calls is off. */
data class AudioDeviceList(
    val active: Boolean,
    val devices: List<AudioDevice>,
    val selectedId: String?,
)

interface AudioDevices {
    val list: StateFlow<AudioDeviceList>

    fun select(deviceId: String)

    /** Selects the automatic order: Bluetooth, then a wired headset, then the speaker. */
    fun selectAutomatic()
}

enum class PlayResult {
    Done,
    Failed,
}

interface SpeechEngine {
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

interface ConfigStore {
    /** The text of the file with the default values. */
    fun readDefaults(): String

    /** The text of the local file, or null if the file does not exist. */
    fun readLocal(): String?

    fun writeLocal(text: String)
}

interface ForegroundControl {
    /** Starts the foreground service. Gives false if the system refused the start. */
    fun start(state: ConnectionState): Boolean

    fun update(state: ConnectionState)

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
