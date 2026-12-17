package io.github.npstash.gustaw.voicecode.core.model

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/** The version of the room protocol that the app speaks. */
const val ROOM_PROTOCOL: Int = 1

@Serializable
data class LoginRequest(
    val user: String,
    val password: String,
) {
    override fun toString(): String = "LoginRequest(user=$user)"
}

@Serializable
data class LoginResult(
    val url: String,
    val room: String,
    val identity: String,
    val token: String,
    @SerialName("expires_in_s") val expiresInS: Int,
) {
    override fun toString(): String = "LoginResult(url=$url, room=$room, identity=$identity)"
}

@Serializable
data class LoginError(
    val error: String,
    val message: String,
    @SerialName("retry_after_s") val retryAfterS: Long? = null,
)

@Serializable
data class Hello(
    val protocol: Int,
    @SerialName("speech_side") val speechSide: SpeechSide? = null,
    @SerialName("app_version") val appVersion: String? = null,
)

@Serializable
data class Welcome(
    val protocol: Int,
    val conversation: String,
    val user: String,
    val administrator: Boolean,
    @SerialName("speech_side") val speechSide: SpeechSide,
    /** A new value for each accepted Hello. Each item of the service has the value of its load. */
    val load: Int,
)

@Serializable
data class TypedCommand(
    val request: String,
    val text: String,
)

@Serializable
data class CommandRun(
    val request: String,
    val command: String,
    val choice: Int? = null,
    val value: String? = null,
)

@Serializable
enum class PlaybackEvent {
    @SerialName("started")
    Started,

    @SerialName("ended")
    Ended,

    @SerialName("failed")
    Failed,
}

@Serializable
data class PlaybackReport(
    val output: String,
    val index: Int,
    val event: PlaybackEvent,
)

/** Active: the service speaks nothing until the hold ends, and drops the speech of this time. */
@Serializable
data class Hold(
    val active: Boolean,
)

/** Active: the service speaks the conversation entry with this ID again. Not active: it stops that. */
@Serializable
data class Replay(
    val entry: Long,
    val active: Boolean,
)

@Serializable
data class Accepted(
    val request: String? = null,
)

/** The RPC error codes of the LiveKit SDK that the app handles. */
object RpcErrorCode {
    /** The service is in the room and did not register its methods yet. */
    const val METHOD_NOT_SUPPORTED: Int = 1400
}

/** The RPC error codes of the service. */
object ServiceErrorCode {
    const val BAD_REQUEST: Int = 2001
    const val NO_HELLO: Int = 2002
    const val UNSUPPORTED_PROTOCOL: Int = 2003
    const val NOT_ALLOWED: Int = 2004
    const val UNKNOWN_COMMAND: Int = 2005
    const val UNKNOWN_ENTRY: Int = 2006
    const val SPEECH_OFF: Int = 2007
    val all: IntRange = BAD_REQUEST..SPEECH_OFF
}
