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
}

data class AudioDevice(
    val id: String,
    val name: String,
    val kind: AudioDeviceKind,
)

/**
 * The audio devices of the call. `active` is false while the audio mode for calls is off.
 * `selectedId` is the device that the call uses now. `waitingId` is the Bluetooth device of the choice while it
 * has no voice link: the call then uses another device. `releaseId` is the Bluetooth device that the call uses
 * and that the user can release.
 */
data class AudioDeviceList(
    val active: Boolean,
    val devices: List<AudioDevice>,
    val selectedId: String?,
    val waitingId: String? = null,
    val releaseId: String? = null,
)

interface AudioDevices {
    val list: StateFlow<AudioDeviceList>

    /** Selects the device. For a Bluetooth device without a voice link, a try to open the link starts at once. */
    fun select(deviceId: String)

    /** Tries at once to open the voice link of the device that waits. The choice does not change. */
    fun useWaiting()

    /**
     * Closes the voice link of the Bluetooth device in use at once, and uses the next device that is not a
     * Bluetooth device. The choice does not change. The device is used again when the user asks, or when it
     * connects again.
     */
    fun releaseBluetooth()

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

/** The network of the phone. */
interface NetworkWatch {
    /** One item each time the network of the phone returns or changes. */
    val changes: Flow<Unit>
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
