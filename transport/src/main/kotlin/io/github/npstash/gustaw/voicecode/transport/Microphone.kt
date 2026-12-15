package io.github.npstash.gustaw.voicecode.transport

import io.github.npstash.gustaw.voicecode.core.ports.AppLog
import io.github.npstash.gustaw.voicecode.core.ports.DisconnectReason
import io.github.npstash.gustaw.voicecode.core.ports.LinkEvent
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** The maximum wait for the publication of the microphone in a connected room, before the app joins again. */
internal val MICROPHONE_RETURN_WAIT: Duration = 5.seconds

/** A publication of the microphone track. It shows the mute to the service. */
internal interface MicrophonePublication {
    /** A change also switches the track: off for a mute, on for an unmute. */
    var muted: Boolean
}

/** The microphone track of one join, and its publication in the room. */
internal interface MicrophoneTrack {
    /** Off: the track gives only silence, with or without a publication. */
    var enabled: Boolean

    /** The publication that the room has now, or null. */
    val publication: MicrophonePublication?
}

/**
 * Keeps the microphone track silent when the app wants silence, and published when the room is connected.
 *
 * A full reconnect of the SDK removes the publications, then publishes again only the tracks whose removed
 * publication is not muted. This class removes the mute from the removed publication and keeps the track off, so that
 * the SDK publishes the track again at the correct time. If no publication comes, it ends the connection.
 *
 * The changes of the publication and the events of the room can come in each order.
 */
internal class Microphone(
    private val track: MicrophoneTrack,
    private val scope: CoroutineScope,
    private val log: AppLog,
    private val onEvent: (LinkEvent) -> Unit,
) {
    private var muted: Boolean = true
    private var reconnecting: Boolean = false

    /** The SDK connected again, and the session does not know it yet. */
    private var reconnected: Boolean = false
    private var last: MicrophonePublication? = null
    private var wait: Job? = null

    fun setMuted(muted: Boolean) {
        this.muted = muted
        apply()
    }

    /** The SDK starts a full reconnect. The microphone is muted until the next `setMuted(false)`. */
    fun onReconnecting() {
        log.info(message = "The SDK starts a full reconnect")
        reconnecting = true
        reconnected = false
        stopWait()
        setMuted(muted = true)
        offerAgain()
        onEvent(LinkEvent.Reconnecting)
    }

    /** The SDK connected again. The session gets the event when the room has the microphone again. */
    fun onReconnected() {
        reconnecting = false
        reconnected = true
        onPublicationChanged()
    }

    /**
     * The SDK gives its event for a first connect. It can end a full reconnect with this event: then the event
     * counts as the event reconnected.
     */
    fun onConnected() {
        if (reconnecting) {
            log.info(message = "The SDK ended the full reconnect with the event connected")
            onReconnected()
        }
    }

    /** The room got or lost a publication. */
    fun onPublicationChanged() {
        val publication: MicrophonePublication? = track.publication
        when {
            publication != null -> {
                last = publication
                stopWait()
                apply()
                if (reconnected) {
                    reconnected = false
                    log.info(message = "The microphone track is in the room again after the reconnect of the SDK")
                    onEvent(LinkEvent.Reconnected)
                }
            }
            reconnecting -> offerAgain()
            else -> startWait()
        }
    }

    /** Ends the work for this room. */
    fun close() {
        stopWait()
    }

    /**
     * Switches the track itself in each case. The publication follows only while the SDK does not reconnect.
     * After a reconnect, the track stays off until the session switches the microphone again.
     */
    private fun apply() {
        val silent: Boolean = muted || reconnecting || reconnected
        if (silent) {
            track.enabled = false
        }
        if (!reconnecting) {
            track.publication?.muted = silent
        }
        track.enabled = !silent
    }

    /**
     * Removes the mute from the publication that the SDK removed. The SDK closed the old connection before, and the
     * new one does not have the track yet: no audio goes out while the unmute switches the track on.
     */
    private fun offerAgain() {
        if (track.publication == null) {
            last?.muted = false
            track.enabled = false
        }
    }

    private fun startWait() {
        if (wait != null) {
            return
        }
        wait = scope.launch {
            delay(duration = MICROPHONE_RETURN_WAIT)
            log.warning(message = "The room has no microphone track")
            onEvent(LinkEvent.Disconnected(reason = DisconnectReason.Other(text = "the microphone track is not published")))
        }
    }

    private fun stopWait() {
        wait?.cancel()
        wait = null
    }
}
