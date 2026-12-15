package io.github.npstash.gustaw.voicecode.transport

import io.github.npstash.gustaw.voicecode.core.ports.DisconnectReason
import io.github.npstash.gustaw.voicecode.core.ports.LinkEvent
import io.github.npstash.gustaw.voicecode.core.ports.SERVICE_LEFT

/** The identity of the service in each room. */
internal const val SERVICE_IDENTITY: String = "voice_code.bot"
internal const val MICROPHONE_TRACK: String = "microphone"
internal const val SPEECH_TRACK: String = "speech"

/** The name of the disconnect reason of the SDK for a second device of the same user. */
internal const val DUPLICATE_IDENTITY: String = "DUPLICATE_IDENTITY"

/** A change of the room, without the types of the SDK. */
internal sealed interface RoomChange {
    data object Reconnecting : RoomChange

    data object Reconnected : RoomChange

    data class Disconnected(val reason: String) : RoomChange

    data class ParticipantLeft(val identity: String?) : RoomChange

    data class Track(val identity: String?, val name: String, val subscribed: Boolean) : RoomChange
}

/** The event of the link for a change of the room, or null if the change is not important for the app. */
internal fun linkEvent(change: RoomChange): LinkEvent? = when (change) {
    is RoomChange.Reconnecting -> LinkEvent.Reconnecting
    is RoomChange.Reconnected -> LinkEvent.Reconnected
    is RoomChange.Disconnected -> LinkEvent.Disconnected(
        reason = if (change.reason == DUPLICATE_IDENTITY) {
            DisconnectReason.DuplicateIdentity
        } else {
            DisconnectReason.Other(text = change.reason)
        },
    )
    // Without the service the app is alone in the room: the connection has no use and ends.
    is RoomChange.ParticipantLeft -> if (change.identity == SERVICE_IDENTITY) {
        LinkEvent.Disconnected(reason = DisconnectReason.Other(text = SERVICE_LEFT))
    } else {
        null
    }
    is RoomChange.Track -> if (change.identity == SERVICE_IDENTITY && change.name == SPEECH_TRACK) {
        LinkEvent.ServiceTrack(playing = change.subscribed)
    } else {
        null
    }
}
