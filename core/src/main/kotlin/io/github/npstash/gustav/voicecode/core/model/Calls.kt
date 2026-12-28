package io.github.npstash.gustav.voicecode.core.model

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/** The version of the room protocol that the app speaks. */
const val ROOM_PROTOCOL: Int = 1

@Serializable
data class LoginRequest(
    val username: String,
    val password: String,
) {
    override fun toString(): String = "LoginRequest(username=$username)"
}

@Serializable
data class LoginResult(
    val url: String,
    val room: String,
    val identity: String,
    val token: String,
    /** The session ID of this login. Each Hello has it. */
    val session: String,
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
    /** The session ID of the login. */
    val session: String,
    @SerialName("app_version") val appVersion: String? = null,
) {
    override fun toString(): String = "Hello(protocol=$protocol, appVersion=$appVersion)"
}

@Serializable
data class Welcome(
    val protocol: Int,
    val conversation: String,
    val username: String,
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

/** Active: the service speaks the conversation entry with this ID again. Not active: it stops that. */
@Serializable
data class Replay(
    val entry: Long,
    val active: Boolean,
)

/** Asks for the user settings. The answer comes as a content item. */
@Serializable
data class SettingsRequest(
    val request: String,
)

/** Changes one user setting. Without a value, the setting goes back to the default of the service. */
@Serializable
data class SettingChange(
    val request: String,
    val name: String,
    val value: String? = null,
)

@Serializable
data class PasswordChange(
    val request: String,
    val current: String,
    val new: String,
) {
    override fun toString(): String = "PasswordChange(request=$request)"
}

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
    const val UNKNOWN_COMMAND: Int = 2005
    const val UNKNOWN_ENTRY: Int = 2006
    const val SPEECH_OFF: Int = 2007

    /** The user session of the app ended: the app must log in again. */
    const val SESSION_ENDED: Int = 2008
    val all: IntRange = BAD_REQUEST..SESSION_ENDED
}
