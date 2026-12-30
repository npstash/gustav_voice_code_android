package io.github.npstash.gustav.voicecode.core.ports

import io.github.npstash.gustav.voicecode.core.model.LoginRequest
import io.github.npstash.gustav.voicecode.core.model.LoginResult
import kotlin.time.Duration
import kotlinx.coroutines.flow.Flow

/** The topic of the text streams of the service. */
const val CONTENT_TOPIC: String = "voice_code.content"

/** The RPC methods of the service. */
enum class RpcMethod(val wireName: String) {
    Hello(wireName = "voice_code.hello"),
    Typed(wireName = "voice_code.typed"),
    Run(wireName = "voice_code.run"),
    Replay(wireName = "voice_code.replay"),
    Settings(wireName = "voice_code.settings"),
    SetSetting(wireName = "voice_code.set_setting"),
    ChangePassword(wireName = "voice_code.change_password"),
}

/** The participant attributes of the app. An empty value is no value. */
object AppAttribute {
    /** `true`: the service drops its speech. `false`: the service speaks. */
    const val HOLD: String = "voice_code.hold"

    /** `true` or `false`: the guard on or off. No value: the configuration of the service. */
    const val GUARD_ENABLED: String = "voice_code.guard_enabled"
}

sealed interface LoginOutcome {
    data class Success(val result: LoginResult) : LoginOutcome

    /** The service refused the username or the password. */
    data class Rejected(val message: String) : LoginOutcome

    /** The user is blocked for a time. */
    data class Blocked(val message: String, val retryAfterS: Long?) : LoginOutcome

    /** The service refused the request itself. A new try gives the same answer. */
    data class BadRequest(val message: String) : LoginOutcome

    /** The app cannot send the login, e.g. the address is not an `https://` address. A new try gives the same. */
    data class NotPossible(val message: String) : LoginOutcome

    /** The service gave no usable answer. A later try can work. */
    data class Unavailable(val message: String) : LoginOutcome
}

sealed interface JoinOutcome {
    data object Joined : JoinOutcome

    data class Failed(val message: String) : JoinOutcome

    /** The app cannot join, e.g. the address is not a `wss://` address. A new try gives the same. */
    data class NotPossible(val message: String) : JoinOutcome
}

sealed interface RpcOutcome {
    data class Answer(val payload: String) : RpcOutcome

    data class Error(val code: Int, val message: String) : RpcOutcome
}

sealed interface DisconnectReason {
    /** A second device of the same user joined the room. */
    data object DuplicateIdentity : DisconnectReason

    data class Other(val text: String) : DisconnectReason
}

sealed interface LinkEvent {
    /** The SDK connects again with a new connection. The link mutes the microphone at once. */
    data object Reconnecting : LinkEvent

    /** The SDK connected again, and the microphone track is in the room again. It is muted. */
    data object Reconnected : LinkEvent

    /** The connection ended, or the room has no microphone track. */
    data class Disconnected(val reason: DisconnectReason) : LinkEvent

    /** The full text of one text stream of the service. */
    data class TextItem(val text: String) : LinkEvent

    /** The service left the room. The link mutes the microphone at once. */
    data object ServiceLeft : LinkEvent

    /** The service joined the room while the app was in it. It waits for a Hello. */
    data object ServiceJoined : LinkEvent

    /** The audio track of the service started or ended. */
    data class ServiceTrack(val playing: Boolean) : LinkEvent
}

/** The link to the service: the login endpoint and the room. */
interface ServiceLink {
    /** The events of the room, in their order. It has one collector. */
    val events: Flow<LinkEvent>

    suspend fun login(serviceUrl: String, request: LoginRequest, timeout: Duration): LoginOutcome

    /** Joins the room. A join switches no audio on: no audio mode, no device selection, no recording. */
    suspend fun join(login: LoginResult): JoinOutcome

    /**
     * Switches the audio of the call on, if it is off: the audio mode for calls, the device selection and the
     * voice link. Publishes the microphone of the room, if the room does not have it. The track starts muted:
     * the audio goes out only after `setMicrophoneMuted(false)`. If the microphone is not published, the audio
     * is as before the call: off, or kept from the room before.
     */
    suspend fun startAudio(): JoinOutcome

    /**
     * The setting of the user for the voice. Off: the audio of the call goes off at once, the room stays, and
     * `startAudio` switches no audio on. On: the audio goes on again, if the room has the microphone. The setting
     * stays across the rooms.
     */
    fun setVoice(on: Boolean)

    /** Tells if the service published its audio track in the room, also if the app does not get the track. */
    fun hasServiceTrack(): Boolean

    /**
     * Leaves the room. The recording ends with the room. The audio of the call stays as it is for a limited
     * time: the link switches it off if no `startAudio` comes in that time.
     */
    suspend fun leave()

    /** Switches the audio of the call off. */
    suspend fun stopAudio()

    suspend fun setMicrophoneMuted(muted: Boolean)

    suspend fun call(method: RpcMethod, payload: String): RpcOutcome

    /**
     * Sets the participant attributes of the app in the room: each key of the map. An empty value removes the
     * value of the key. Without a room, nothing changes. The room keeps the attributes until the app leaves it.
     */
    fun setAttributes(attributes: Map<String, String>)
}
