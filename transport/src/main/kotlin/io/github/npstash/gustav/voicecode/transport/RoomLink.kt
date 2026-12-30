package io.github.npstash.gustav.voicecode.transport

import android.content.Context
import io.github.npstash.gustav.voicecode.core.model.LoginRequest
import io.github.npstash.gustav.voicecode.core.model.LoginResult
import io.github.npstash.gustav.voicecode.core.ports.AppLog
import io.github.npstash.gustav.voicecode.core.ports.CONTENT_TOPIC
import io.github.npstash.gustav.voicecode.core.ports.JoinOutcome
import io.github.npstash.gustav.voicecode.core.ports.LinkEvent
import io.github.npstash.gustav.voicecode.core.ports.LoginOutcome
import io.github.npstash.gustav.voicecode.core.ports.RpcMethod
import io.github.npstash.gustav.voicecode.core.ports.RpcOutcome
import io.github.npstash.gustav.voicecode.core.ports.ServiceLink
import io.livekit.android.AudioOptions
import io.livekit.android.AudioType
import io.livekit.android.LiveKit
import io.livekit.android.LiveKitOverrides
import io.livekit.android.RoomOptions
import io.livekit.android.audio.AudioBufferCallback
import io.livekit.android.events.RoomEvent
import io.livekit.android.events.collect
import io.livekit.android.room.Room
import io.livekit.android.room.participant.AudioTrackPublishOptions
import io.livekit.android.room.participant.Participant
import io.livekit.android.room.participant.RemoteParticipant
import io.livekit.android.room.track.LocalAudioTrack
import io.livekit.android.room.track.LocalAudioTrackOptions
import io.livekit.android.room.track.LocalTrackPublication
import io.livekit.android.room.track.RemoteTrackPublication
import io.livekit.android.room.track.Track
import io.livekit.android.rpc.RpcError
import io.livekit.android.util.LKLog
import io.livekit.android.util.LoggingLevel
import io.livekit.android.util.flow
import java.nio.ByteBuffer
import kotlin.time.Duration
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.launch
import livekit.org.webrtc.audio.JavaAudioDeviceModule

/**
 * The microphone track of the SDK. It finds the publication by its name in the room. While the track is off,
 * it replaces the audio of the recorder with silence, before the SDK can send it.
 */
private class SdkMicrophoneTrack(
    private val room: Room,
    private val track: LocalAudioTrack,
    private val sounds: Sounds,
) : MicrophoneTrack {
    private val gate: SilenceGate = SilenceGate(setTrack = { on -> track.enabled = on })

    init {
        track.setAudioBufferCallback(
            object : AudioBufferCallback {
                override fun onBuffer(
                    buffer: ByteBuffer,
                    audioFormat: Int,
                    channelCount: Int,
                    sampleRate: Int,
                    bytesRead: Int,
                    captureTimeNs: Long,
                ): Long {
                    gate.filter(buffer = buffer, bytesRead = bytesRead)
                    sounds.onMicrophone(buffer = buffer, bytes = bytesRead, channels = channelCount, rate = sampleRate)
                    // No time of the capture is given, as without this callback.
                    return 0L
                }
            },
        )
    }

    private class Publication(private val publication: LocalTrackPublication) : MicrophonePublication {
        override var muted: Boolean
            get() = publication.muted
            set(value) {
                publication.muted = value
            }
    }

    override var enabled: Boolean
        get() = track.enabled
        set(value) {
            gate.switch(on = value)
        }

    override fun stopRecorder() = gate.stopRecorder()

    override val publication: MicrophonePublication?
        get() = room.localParticipant.getTrackPublicationByName(MICROPHONE_TRACK)?.let { Publication(publication = it) }
}

/**
 * The link to the service: the login endpoint, and the LiveKit room in the audio mode for calls.
 * All functions run on the main thread.
 */
internal class RoomLink(
    private val context: Context,
    private val audio: CallAudio,
    private val sounds: Sounds,
    private val log: AppLog,
    private val scope: CoroutineScope,
) : ServiceLink {
    private class Joined(
        val room: Room,
        /** The key of the recorder of this room for the audio devices. */
        val recorder: RoomKey,
        val jobs: MutableList<Job>,
        val texts: Channel<CompletableDeferred<LinkEvent?>>,
        var microphone: Microphone? = null,
    )

    private val loginClient: LoginClient = LoginClient()

    init {
        LiveKit.loggingLevel = LoggingLevel.WARN
        LiveKit.logger = object : LKLog.Logger {
            override fun log(priority: LoggingLevel, t: Throwable?, message: String) {
                log.warning(message = "LiveKit: ${sdkLogText(message = message, error = t)}")
            }
        }
    }

    /** The state callback of the recorder of one room. The recorder calls it on its own thread. */
    private fun recorderState(key: RoomKey): JavaAudioDeviceModule.AudioRecordStateCallback =
        object : JavaAudioDeviceModule.AudioRecordStateCallback {
            override fun onWebRtcAudioRecordStart() = report(running = true)

            override fun onWebRtcAudioRecordStop() = report(running = false)

            private fun report(running: Boolean) {
                scope.launch {
                    audio.onOwnRecording(room = key, running = running)
                    joined?.takeIf { it.recorder === key }?.microphone?.onRecorder(running = running)
                }
            }
        }
    private val eventQueue: Channel<LinkEvent> = Channel(capacity = Channel.UNLIMITED)
    private var joined: Joined? = null

    /** The setting of the user: off means that the app uses no audio. */
    private var voiceOn: Boolean = true

    override val events: Flow<LinkEvent> = eventQueue.receiveAsFlow()

    override suspend fun login(serviceUrl: String, request: LoginRequest, timeout: Duration): LoginOutcome =
        loginClient.login(serviceUrl = serviceUrl, request = request, timeout = timeout)

    override suspend fun join(login: LoginResult): JoinOutcome {
        leave()
        if (!login.url.startsWith("wss://")) {
            return JoinOutcome.NotPossible(message = "The address of the room is not a wss:// address")
        }
        val recorder = RoomKey()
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
                audioOptions = AudioOptions(
                    audioOutputType = AudioType.CallAudioType(),
                    audioHandler = audio.sdkHandler,
                    // The SDK would play silence as a call while no speech plays: the volume keys would stay at the
                    // call volume with the voice off. The audio devices keep the audio mode for calls themselves.
                    disableCommunicationModeWorkaround = true,
                    // The SDK itself only writes a log line at the start and at the stop of its recorder.
                    javaAudioDeviceModuleCustomizer = { builder ->
                        builder.setAudioRecordStateCallback(recorderState(key = recorder))
                        builder.setPlaybackSamplesReadyCallback { samples ->
                            sounds.onService(data = samples.data, channels = samples.channelCount, rate = samples.sampleRate)
                        }
                    },
                ),
            ),
        )
        // A text stream is read in its own coroutine. The queue keeps the order in which the SDK gave the
        // streams. The SDK itself does not keep the order of the streams: the session puts the items in order.
        val texts: Channel<CompletableDeferred<LinkEvent?>> = Channel(capacity = Channel.UNLIMITED)
        room.registerTextStreamHandler(CONTENT_TOPIC) { reader, sender ->
            val slot: CompletableDeferred<LinkEvent?> = CompletableDeferred()
            texts.trySend(slot)
            scope.launch {
                val event: LinkEvent? = try {
                    if (sender.value == SERVICE_IDENTITY) {
                        LinkEvent.TextItem(text = reader.readAll().joinToString(separator = ""))
                    } else {
                        null
                    }
                } catch (error: CancellationException) {
                    slot.complete(null)
                    throw error
                } catch (error: Exception) {
                    log.warning(message = "A text stream of the topic $CONTENT_TOPIC failed: $error")
                    null
                }
                slot.complete(event)
            }
        }
        val jobs: MutableList<Job> = mutableListOf(
            scope.launch {
                for (slot in texts) {
                    slot.await()?.let { eventQueue.trySend(it) }
                }
            },
            scope.launch { room.events.collect { event -> onRoomEvent(room = room, event = event) } },
            // The speech of the service plays only while the audio is on and no call of the system has it.
            scope.launch {
                audio.gate.open.combine(audio.on) { open, on -> open && on }
                    .collect { playing -> room.setSpeakerMute(!playing) }
            },
        )
        val active = Joined(room = room, recorder = recorder, jobs = jobs, texts = texts)
        joined = active
        // From here a leave ends the room: no key of a room stays in the audio devices.
        audio.onRoomStarted(room = recorder)
        return try {
            room.connect(login.url, login.token)
            log.info(message = "Joined the room ${login.room} as ${login.identity}")
            JoinOutcome.Joined
        } catch (error: CancellationException) {
            leave()
            throw error
        } catch (error: Exception) {
            leave()
            JoinOutcome.Failed(message = error.message ?: error.javaClass.simpleName)
        }
    }

    override suspend fun startAudio(): JoinOutcome {
        val active: Joined = joined ?: return JoinOutcome.Failed(message = "Not in the room")
        // Audio that the app kept from the room before stays as it is until the microphone is in the new room.
        val wasOff: Boolean = !audio.on.value
        if (wasOff && voiceOn) {
            audio.start()
        }
        val outcome: JoinOutcome = if (active.microphone != null) JoinOutcome.Joined else publishMicrophone(active = active)
        when {
            outcome is JoinOutcome.Joined -> if (voiceOn) audio.start() else audio.pause()
            wasOff -> audio.release()
        }
        return outcome
    }

    private suspend fun publishMicrophone(active: Joined): JoinOutcome {
        val room: Room = active.room
        return try {
            val track: LocalAudioTrack = room.localParticipant.createAudioTrack(name = MICROPHONE_TRACK)
            // The track is off before the publish: no audio of the microphone leaves the phone before the
            // session switches the microphone on.
            track.enabled = false
            val microphone = Microphone(
                track = SdkMicrophoneTrack(room = room, track = track, sounds = sounds),
                scope = scope,
                log = log,
                onEvent = { eventQueue.trySend(it) },
            )
            active.microphone = microphone
            val published: Boolean = room.localParticipant.publishAudioTrack(
                track = track,
                options = AudioTrackPublishOptions(name = MICROPHONE_TRACK, source = Track.Source.MICROPHONE),
            )
            if (published) {
                // The publication shows the mute to the other participants.
                microphone.setMuted(muted = true)
                active.jobs += scope.launch {
                    room.localParticipant::trackPublications.flow.collect { microphone.onPublicationChanged() }
                }
                log.info(message = "The microphone track is in the room")
                JoinOutcome.Joined
            } else {
                JoinOutcome.Failed(message = "The microphone track was not published")
            }
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            JoinOutcome.Failed(message = error.message ?: error.javaClass.simpleName)
        }
    }

    override fun setVoice(on: Boolean) {
        voiceOn = on
        joined?.room?.let { subscribeSpeech(room = it) }
        // Without a room and without audio, the next start of the audio uses the setting.
        if (joined == null && !audio.on.value) {
            return
        }
        when {
            !on -> audio.pause()
            // Without the microphone of a room, the next start of the audio uses the setting.
            joined?.microphone != null -> audio.start()
        }
    }

    /**
     * The track `speech` of the service is subscribed only while the voice is on. Without a subscription the SDK
     * plays nothing, and the system gives the volume keys to the media volume.
     */
    private fun subscribeSpeech(room: Room) {
        val service: RemoteParticipant = room.remoteParticipants[Participant.Identity(SERVICE_IDENTITY)] ?: return
        val publication: RemoteTrackPublication =
            service.getTrackPublicationByName(SPEECH_TRACK) as? RemoteTrackPublication ?: return
        if (publication.subscribed != voiceOn) {
            publication.setSubscribed(voiceOn)
            // The SDK gives no event for an own end of the subscription: the session must know it.
            if (!voiceOn) {
                eventQueue.trySend(LinkEvent.ServiceTrack(playing = false))
            }
        }
    }

    override fun hasServiceTrack(): Boolean =
        joined?.room?.remoteParticipants?.get(Participant.Identity(SERVICE_IDENTITY))
            ?.getTrackPublicationByName(SPEECH_TRACK) != null

    override suspend fun stopAudio() {
        audio.release()
    }

    override suspend fun leave() {
        val active: Joined = joined ?: return
        joined = null
        active.jobs.forEach { it.cancel() }
        active.microphone?.close()
        active.texts.close()
        active.room.disconnect()
        active.room.release()
        audio.onRoomEnded(room = active.recorder)
        audio.roomLeft()
        log.info(message = "Left the room")
    }

    override suspend fun setMicrophoneMuted(muted: Boolean) {
        joined?.microphone?.setMuted(muted = muted)
    }

    override suspend fun call(method: RpcMethod, payload: String): RpcOutcome =
        sendWhenOpen { callOnce(method = method, payload = payload) }

    override fun setAttributes(attributes: Map<String, String>) {
        val room: Room = joined?.room ?: return
        try {
            room.localParticipant.updateAttributes(attributes)
        } catch (error: IllegalStateException) {
            log.warning(message = "The participant attributes are not set: ${error.message}")
        }
    }

    private suspend fun callOnce(method: RpcMethod, payload: String): RpcOutcome {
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
        val active: Joined = joined ?: return
        if (active.room !== room) {
            return
        }
        val change: RoomChange = when (event) {
            is RoomEvent.Connected -> {
                active.microphone?.onConnected()
                return
            }
            is RoomEvent.Reconnecting -> RoomChange.Reconnecting
            is RoomEvent.Reconnected -> RoomChange.Reconnected
            is RoomEvent.Disconnected -> RoomChange.Disconnected(reason = event.reason.name)
            is RoomEvent.ParticipantDisconnected -> RoomChange.ParticipantLeft(identity = event.participant.identity?.value)
            is RoomEvent.ParticipantConnected -> RoomChange.ParticipantJoined(identity = event.participant.identity?.value)
            is RoomEvent.TrackPublished -> {
                subscribeSpeech(room = room)
                return
            }
            is RoomEvent.TrackSubscribed -> {
                // A subscription of the SDK while the voice is off ends at once.
                subscribeSpeech(room = room)
                if (!voiceOn) {
                    return
                }
                RoomChange.Track(
                    identity = event.participant.identity?.value,
                    name = event.track.name,
                    subscribed = true,
                )
            }
            is RoomEvent.TrackUnsubscribed -> RoomChange.Track(
                identity = event.participant.identity?.value,
                name = event.track.name,
                subscribed = false,
            )
            else -> return
        }
        val linkEvent: LinkEvent = linkEvent(change = change) ?: return
        val microphone: Microphone? = active.microphone
        when (linkEvent) {
            is LinkEvent.Reconnecting -> if (microphone != null) return microphone.onReconnecting()
            is LinkEvent.Reconnected -> if (microphone != null) return microphone.onReconnected()
            // Nobody listens: the microphone goes off at once, before the session ends the connection.
            is LinkEvent.ServiceLeft -> microphone?.setMuted(muted = true)
            is LinkEvent.Disconnected -> microphone?.close()
            else -> Unit
        }
        eventQueue.trySend(linkEvent)
    }
}
