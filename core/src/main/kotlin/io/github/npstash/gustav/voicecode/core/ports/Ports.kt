package io.github.npstash.gustav.voicecode.core.ports

import io.github.npstash.gustav.voicecode.core.model.ConnectionState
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

    /** One item each time the user ends the call with the button of the car or of the headset. */
    val hangUps: Flow<Unit>

    /** One item each time the call of the app in the call system of Android becomes active. */
    val callStarts: Flow<Unit>

    /** The devices that the app must not use. They are not in `list`. */
    fun setDisabled(deviceIds: Set<String>)

    fun selectInput(input: AudioInput)

    /** Selects the device. For a Bluetooth device without a voice link, a try to open the link starts at once. */
    fun select(deviceId: String)

    /** Selects the automatic order: Bluetooth, then a wired headset, then the speaker. */
    fun selectAutomatic()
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

/**
 * The level of the sound in each direction for the picture, and the starts of the sound of the service for the
 * highlight of the spoken words. Without sound it gives the silence.
 */
interface SoundMeter {
    /** The 16 frequency bands of the microphone, each from 0 to 1, the lowest one first. */
    fun microphone(): List<Float>

    /** The strength of the speech of the service, from 0 to 1. */
    fun service(): Float

    /** One item for each start of the sound of the service after a silence: its time in the time of [Clock.elapsed]. */
    val serviceSoundStarts: Flow<Duration>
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
     * app waits for the network.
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
    /** The time since a fixed start. It only goes forward: a change of the date of the device does not change it. */
    fun elapsed(): Duration

    suspend fun wait(duration: Duration)
}

interface AppLog {
    fun debug(message: String)

    fun info(message: String)

    fun warning(message: String)
}

/** The result of a request for the lock of the phone. */
sealed interface UnlockResult {
    data object Unlocked : UnlockResult

    /** The prompt ended without success: a cancel, too many tries, a lockout or an error. */
    data class Failed(val reason: String) : UnlockResult
}

/** The lock of the phone: a biometric, the PIN, the pattern or the password. */
interface DeviceLock {
    /** The phone has a lock. */
    fun isSet(): Boolean

    /** Asks the user for the lock. It waits until the screen of the app can show the prompt. */
    suspend fun unlock(): UnlockResult
}

/** Tells the user that the connection ended without a Disconnect of the user. */
interface DisconnectAlert {
    /** Plays the disconnect sound with the media volume. */
    fun playSound()

    /** Shows a notification with the reason and the notification sound of the phone. */
    fun showNotification(reason: String)
}

/** Closes the app. */
interface AppExit {
    /** Closes the screen of the app. The app stays in the recent apps. */
    fun close()

    /** Ends the app with its service and its process, and removes it from the recent apps. */
    fun quit()
}
