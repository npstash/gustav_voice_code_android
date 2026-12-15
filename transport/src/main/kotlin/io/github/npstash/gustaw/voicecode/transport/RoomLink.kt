package io.github.npstash.gustaw.voicecode.transport

import android.content.Context
import io.github.npstash.gustaw.voicecode.core.model.LoginRequest
import io.github.npstash.gustaw.voicecode.core.model.LoginResult
import io.github.npstash.gustaw.voicecode.core.ports.AppLog
import io.github.npstash.gustaw.voicecode.core.ports.JoinOutcome
import io.github.npstash.gustaw.voicecode.core.ports.LinkEvent
import io.github.npstash.gustaw.voicecode.core.ports.LoginOutcome
import io.github.npstash.gustaw.voicecode.core.ports.RpcMethod
import io.github.npstash.gustaw.voicecode.core.ports.RpcOutcome
import io.github.npstash.gustaw.voicecode.core.ports.ServiceLink
import io.github.npstash.gustaw.voicecode.core.ports.Topic
import io.livekit.android.AudioOptions
import io.livekit.android.AudioType
import io.livekit.android.LiveKit
import io.livekit.android.LiveKitOverrides
import io.livekit.android.RoomOptions
import io.livekit.android.events.RoomEvent
import io.livekit.android.events.collect
import io.livekit.android.room.Room
import io.livekit.android.room.participant.AudioTrackPublishOptions
import io.livekit.android.room.participant.Participant
import io.livekit.android.room.track.LocalAudioTrack
import io.livekit.android.room.track.LocalAudioTrackOptions
import io.livekit.android.room.track.LocalTrackPublication
import io.livekit.android.room.track.Track
import io.livekit.android.rpc.RpcError
import kotlin.time.Duration
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.launch

/**
 * The link to the service: the login endpoint, and the LiveKit room in the audio mode for calls.
 * All functions run on the main thread.
 */
internal class RoomLink(
    private val context: Context,
    private val audio: CallAudio,
    private val log: AppLog,
    private val scope: CoroutineScope,
) : ServiceLink {
    private class Joined(val room: Room, val jobs: List<Job>, val texts: Channel<CompletableDeferred<LinkEvent?>>)

    private val loginClient: LoginClient = LoginClient()
    private val eventQueue: Channel<LinkEvent> = Channel(capacity = Channel.UNLIMITED)
    private var joined: Joined? = null

    override val events: Flow<LinkEvent> = eventQueue.receiveAsFlow()

    override suspend fun login(serviceUrl: String, request: LoginRequest, timeout: Duration): LoginOutcome =
        loginClient.login(serviceUrl = serviceUrl, request = request, timeout = timeout)

    override suspend fun join(login: LoginResult): JoinOutcome {
        leave()
        if (!login.url.startsWith("wss://")) {
            return JoinOutcome.NotPossible(message = "The address of the room is not a wss:// address")
        }
        val room: Room = LiveKit.create(
            appContext = context,
            options = RoomOptions(
                audioTrackCaptureDefaults = LocalAudioTrackOptions(
                    noiseSuppression = true,
                    echoCancellation = true,
                    autoGainControl = true,
                    highPassFilter = true,
                ),
            ),
            overrides = LiveKitOverrides(
                audioOptions = AudioOptions(audioOutputType = AudioType.CallAudioType(), audioHandler = audio.newHandler()),
            ),
        )
        // A text stream is read in its own coroutine. The queue keeps the order in which the SDK gave the
        // streams. The SDK itself does not keep the order of the streams: the session puts the items in order.
        val texts: Channel<CompletableDeferred<LinkEvent?>> = Channel(capacity = Channel.UNLIMITED)
        for (topic in Topic.entries) {
            room.registerTextStreamHandler(topic.wireName) { reader, sender ->
                val slot: CompletableDeferred<LinkEvent?> = CompletableDeferred()
                texts.trySend(slot)
                scope.launch {
                    val event: LinkEvent? = try {
                        if (sender.value == SERVICE_IDENTITY) {
                            LinkEvent.TextItem(topic = topic, text = reader.readAll().joinToString(separator = ""))
                        } else {
                            null
                        }
                    } catch (error: CancellationException) {
                        slot.complete(null)
                        throw error
                    } catch (error: Exception) {
                        log.warning(message = "A text stream of the topic ${topic.wireName} failed: $error")
                        null
                    }
                    slot.complete(event)
                }
            }
        }
        val jobs: List<Job> = listOf(
            scope.launch {
                for (slot in texts) {
                    slot.await()?.let { eventQueue.trySend(it) }
                }
            },
            scope.launch { room.events.collect { event -> onRoomEvent(room = room, event = event) } },
        )
        joined = Joined(room = room, jobs = jobs, texts = texts)
        return try {
            room.connect(login.url, login.token)
            val track: LocalAudioTrack = room.localParticipant.createAudioTrack(name = MICROPHONE_TRACK)
            // The track is off before the publish: no audio of the microphone leaves the phone before the
            // session switches the microphone on.
            track.enabled = false
            val published: Boolean = room.localParticipant.publishAudioTrack(
                track = track,
                options = AudioTrackPublishOptions(name = MICROPHONE_TRACK, source = Track.Source.MICROPHONE),
            )
            if (published) {
                // The publication shows the mute to the other participants.
                mute(room = room, muted = true)
                log.info(message = "Joined the room ${login.room} as ${login.identity}")
                JoinOutcome.Joined
            } else {
                leave()
                JoinOutcome.Failed(message = "The microphone track was not published")
            }
        } catch (error: CancellationException) {
            leave()
            throw error
        } catch (error: Exception) {
            leave()
            JoinOutcome.Failed(message = error.message ?: error.javaClass.simpleName)
        }
    }

    override suspend fun leave() {
        val active: Joined = joined ?: return
        joined = null
        active.jobs.forEach { it.cancel() }
        active.texts.close()
        active.room.disconnect()
        active.room.release()
        audio.release()
        log.info(message = "Left the room")
    }

    override suspend fun setMicrophoneMuted(muted: Boolean) {
        val room: Room = joined?.room ?: return
        mute(room = room, muted = muted)
    }

    /** Mutes the published track itself. It does not publish a track. */
    private fun mute(room: Room, muted: Boolean) {
        val publication: LocalTrackPublication? = room.localParticipant.getTrackPublicationByName(MICROPHONE_TRACK)
        if (publication == null) {
            log.warning(message = "The room has no microphone track: no mute")
        } else {
            publication.muted = muted
        }
    }

    override suspend fun call(method: RpcMethod, payload: String): RpcOutcome {
        val room: Room = joined?.room ?: return RpcOutcome.Error(code = 0, message = "Not in the room")
        return try {
            RpcOutcome.Answer(
                payload = room.localParticipant.performRpc(
                    destinationIdentity = Participant.Identity(SERVICE_IDENTITY),
                    method = method.wireName,
                    payload = payload,
                ),
            )
        } catch (error: RpcError) {
            RpcOutcome.Error(code = error.code, message = error.message)
        }
    }

    private fun onRoomEvent(room: Room, event: RoomEvent) {
        if (joined?.room !== room) {
            return
        }
        val change: RoomChange = when (event) {
            is RoomEvent.Reconnecting -> RoomChange.Reconnecting
            is RoomEvent.Reconnected -> RoomChange.Reconnected
            is RoomEvent.Disconnected -> RoomChange.Disconnected(reason = event.reason.name)
            is RoomEvent.ParticipantDisconnected -> RoomChange.ParticipantLeft(identity = event.participant.identity?.value)
            is RoomEvent.ParticipantConnected -> RoomChange.ParticipantJoined(identity = event.participant.identity?.value)
            is RoomEvent.TrackSubscribed -> RoomChange.Track(
                identity = event.participant.identity?.value,
                name = event.track.name,
                subscribed = true,
            )
            is RoomEvent.TrackUnsubscribed -> RoomChange.Track(
                identity = event.participant.identity?.value,
                name = event.track.name,
                subscribed = false,
            )
            else -> return
        }
        val linkEvent: LinkEvent = linkEvent(change = change) ?: return
        if (linkEvent is LinkEvent.ServiceLeft) {
            // Nobody listens: the microphone goes off at once, before the session ends the connection.
            mute(room = room, muted = true)
        }
        eventQueue.trySend(linkEvent)
    }
}
