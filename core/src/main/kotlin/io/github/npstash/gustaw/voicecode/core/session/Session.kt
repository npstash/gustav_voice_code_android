package io.github.npstash.gustaw.voicecode.core.session

import io.github.npstash.gustaw.voicecode.core.channel.ContentChannel
import io.github.npstash.gustaw.voicecode.core.config.AppConfig
import io.github.npstash.gustaw.voicecode.core.config.ConfigKey
import io.github.npstash.gustaw.voicecode.core.config.Configuration
import io.github.npstash.gustaw.voicecode.core.model.CommandRun
import io.github.npstash.gustaw.voicecode.core.model.ConnectionItem
import io.github.npstash.gustaw.voicecode.core.model.ConnectionState
import io.github.npstash.gustaw.voicecode.core.model.ContentItem
import io.github.npstash.gustaw.voicecode.core.model.Hello
import io.github.npstash.gustaw.voicecode.core.model.LoginRequest
import io.github.npstash.gustaw.voicecode.core.model.Parsed
import io.github.npstash.gustaw.voicecode.core.model.PlaybackReport
import io.github.npstash.gustaw.voicecode.core.model.ROOM_PROTOCOL
import io.github.npstash.gustaw.voicecode.core.model.ServiceErrorCode
import io.github.npstash.gustaw.voicecode.core.model.SoundsItem
import io.github.npstash.gustaw.voicecode.core.model.SpeechItem
import io.github.npstash.gustaw.voicecode.core.model.SpeechSide
import io.github.npstash.gustaw.voicecode.core.model.SpeechTopicItem
import io.github.npstash.gustaw.voicecode.core.model.TypedCommand
import io.github.npstash.gustaw.voicecode.core.model.Welcome
import io.github.npstash.gustaw.voicecode.core.model.Wire
import io.github.npstash.gustaw.voicecode.core.ports.AppLog
import io.github.npstash.gustaw.voicecode.core.ports.Clock
import io.github.npstash.gustaw.voicecode.core.ports.DisconnectReason
import io.github.npstash.gustaw.voicecode.core.ports.ForegroundControl
import io.github.npstash.gustaw.voicecode.core.ports.JoinOutcome
import io.github.npstash.gustaw.voicecode.core.ports.LinkEvent
import io.github.npstash.gustaw.voicecode.core.ports.LoginOutcome
import io.github.npstash.gustaw.voicecode.core.ports.PermissionAnswer
import io.github.npstash.gustaw.voicecode.core.ports.Permissions
import io.github.npstash.gustaw.voicecode.core.ports.RpcMethod
import io.github.npstash.gustaw.voicecode.core.ports.RpcOutcome
import io.github.npstash.gustaw.voicecode.core.ports.ServiceLink
import io.github.npstash.gustaw.voicecode.core.ports.Topic
import io.github.npstash.gustaw.voicecode.core.ports.VoiceGate
import io.github.npstash.gustaw.voicecode.core.speech.SpeechPlayer
import java.time.format.DateTimeFormatter
import java.time.format.DateTimeFormatterBuilder
import kotlin.random.Random
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/** The state of the connection, as the session knows it. */
data class SessionState(
    val connection: ConnectionState = ConnectionState.Disconnected,
    val message: String? = null,
    val user: String? = null,
    val administrator: Boolean? = null,
    val speechSide: SpeechSide? = null,
    val micOn: Boolean = true,
)

sealed interface ConnectStart {
    data object Started : ConnectStart

    /** A connect or a connection is active already. */
    data object Active : ConnectStart

    /** The configuration has no value for these keys. The app does not connect. */
    data class Missing(val keys: List<ConfigKey>) : ConnectStart
}

sealed interface CallResult {
    data object Done : CallResult

    data class Failed(val message: String) : CallResult
}

/**
 * The connection to the service: the steps of a connect, the rejoin, the calls of the room protocol
 * and the path of the content items and the speech items.
 */
class Session(
    private val link: ServiceLink,
    private val configuration: Configuration,
    private val channel: ContentChannel,
    private val speech: SpeechPlayer,
    private val foreground: ForegroundControl,
    private val permissions: Permissions,
    private val gate: VoiceGate,
    private val clock: Clock,
    private val log: AppLog,
    private val scope: CoroutineScope,
    private val appVersion: String,
    private val random: Random = Random.Default,
) {
    private sealed interface Attempt {
        data object Connected : Attempt

        /** A later try can work. */
        data class Retry(val message: String) : Attempt

        /** A new try gives the same result. */
        data class Stop(val message: String) : Attempt
    }

    private sealed interface End {
        data object Replaced : End

        data class Lost(val reason: String) : End
    }

    private val linkEvents: Channel<LinkEvent> = Channel(capacity = Channel.UNLIMITED)
    private val mutableState: MutableStateFlow<SessionState> = MutableStateFlow(SessionState())
    private var job: Job? = null
    private var teardown: Job? = null
    private var expectedSeq: Long = 1
    private var requestPrefix: String = ""
    private var requestCount: Int = 0

    val state: StateFlow<SessionState> = mutableState.asStateFlow()

    init {
        scope.launch(start = CoroutineStart.UNDISPATCHED) {
            link.events.collect { event -> linkEvents.trySend(event) }
        }
    }

    /** Starts a connect, if the configuration has each value that a connect needs. */
    fun connect(): ConnectStart {
        if (job?.isActive == true) {
            return ConnectStart.Active
        }
        val missing: List<ConfigKey> = configuration.load().config.missingForConnect
        if (missing.isNotEmpty()) {
            return ConnectStart.Missing(keys = missing)
        }
        job = scope.launch { run() }
        return ConnectStart.Started
    }

    /** Leaves the room, ends the foreground service and each try to connect. */
    fun disconnect() {
        val active: Job? = job
        val before: Job? = teardown
        job = null
        teardown = scope.launch {
            before?.join()
            active?.cancelAndJoin()
            release()
            publish(state = SessionState(connection = ConnectionState.Disconnected))
        }
    }

    fun setMic(on: Boolean) {
        mutableState.value = mutableState.value.copy(micOn = on)
        if (isJoined()) {
            scope.launch { applyMic() }
        }
    }

    /** A new ID for a typed command or a command run of this connection. */
    fun newRequest(): String {
        requestCount += 1
        return "$requestPrefix-$requestCount"
    }

    suspend fun sendTyped(request: String, text: String): CallResult =
        call(method = RpcMethod.Typed, payload = Wire.typedCommand(command = TypedCommand(request = request, text = text)))

    suspend fun runCommand(request: String, command: String, choice: Int?, value: String?): CallResult = call(
        method = RpcMethod.Run,
        payload = Wire.commandRun(run = CommandRun(request = request, command = command, choice = choice, value = value)),
    )

    private suspend fun call(method: RpcMethod, payload: String): CallResult {
        if (mutableState.value.connection != ConnectionState.Connected) {
            return CallResult.Failed(message = "Not connected")
        }
        return when (val outcome: RpcOutcome = link.call(method = method, payload = payload)) {
            is RpcOutcome.Answer -> CallResult.Done
            is RpcOutcome.Error -> CallResult.Failed(message = outcome.message)
        }
    }

    private fun isJoined(): Boolean =
        mutableState.value.connection == ConnectionState.Connected ||
            mutableState.value.connection == ConnectionState.Reconnecting

    private suspend fun applyMic() {
        link.setMicrophoneMuted(muted = !(mutableState.value.micOn && gate.open.value))
    }

    private suspend fun run() {
        teardown?.join()
        publish(state = SessionState(connection = ConnectionState.Connecting))
        val answer: PermissionAnswer = permissions.request()
        if (!answer.recordAudio) {
            publish(state = SessionState(connection = ConnectionState.Failed, message = "No permission to record audio"))
            return
        }
        foreground.start(state = ConnectionState.Connecting)
        while (true) {
            val config: AppConfig = configuration.load().config
            when (val attempt: Attempt = attempt(config = config, answer = answer)) {
                is Attempt.Connected -> when (val end: End = serve()) {
                    is End.Replaced -> {
                        finish(connection = ConnectionState.Replaced, message = "Replaced by another device")
                        return
                    }
                    is End.Lost -> {
                        log.warning(message = "The connection ended: ${end.reason}")
                        speech.stop()
                        link.leave()
                        publish(state = mutableState.value.copy(connection = ConnectionState.Reconnecting, message = null))
                    }
                }
                is Attempt.Stop -> {
                    finish(connection = ConnectionState.Failed, message = attempt.message)
                    return
                }
                is Attempt.Retry -> {
                    log.warning(message = "A new try follows: ${attempt.message}")
                    publish(
                        state = mutableState.value.copy(
                            connection = ConnectionState.Reconnecting,
                            message = attempt.message,
                        ),
                    )
                    clock.wait(duration = config.rejoinInterval)
                }
            }
        }
    }

    private suspend fun finish(connection: ConnectionState, message: String) {
        release()
        publish(state = SessionState(connection = connection, message = message))
    }

    private suspend fun release() {
        speech.stop()
        link.leave()
        foreground.stop()
    }

    /** One login, join and Hello. */
    private suspend fun attempt(config: AppConfig, answer: PermissionAnswer): Attempt {
        if (config.missingForConnect.isNotEmpty()) {
            return Attempt.Stop(message = "The configuration is not complete")
        }
        while (linkEvents.tryReceive().isSuccess) {
            // An event of the connection before is not valid for the new one.
        }
        val login: LoginOutcome = withTimeoutOrNull(timeout = config.loginTimeout) {
            link.login(
                serviceUrl = config.serviceUrl,
                request = LoginRequest(user = config.user, password = config.password),
                timeout = config.loginTimeout,
            )
        } ?: return Attempt.Retry(message = "The service did not answer in ${config.loginTimeout.inWholeSeconds} s")
        val result = when (login) {
            is LoginOutcome.Success -> login.result
            is LoginOutcome.Rejected -> return Attempt.Stop(message = "Login failed")
            is LoginOutcome.Blocked -> return Attempt.Stop(message = blockedMessage(retryAfterS = login.retryAfterS))
            is LoginOutcome.BadRequest -> return Attempt.Stop(message = "The service refused the login: ${login.message}")
            is LoginOutcome.Unavailable -> return Attempt.Retry(message = "The service is not available: ${login.message}")
        }
        when (val join: JoinOutcome = link.join(login = result)) {
            is JoinOutcome.Joined -> Unit
            is JoinOutcome.Failed -> return Attempt.Retry(message = "The join of the room failed: ${join.message}")
        }
        val hello = Hello(protocol = ROOM_PROTOCOL, speechSide = config.speechSide, appVersion = appVersion)
        val welcome: Welcome = when (
            val outcome: RpcOutcome = link.call(method = RpcMethod.Hello, payload = Wire.hello(hello = hello))
        ) {
            is RpcOutcome.Answer -> Wire.parseWelcome(text = outcome.payload)
            is RpcOutcome.Error -> {
                link.leave()
                return if (outcome.code in ServiceErrorCode.all) {
                    Attempt.Stop(message = outcome.message)
                } else {
                    Attempt.Retry(message = "The service did not answer Hello: ${outcome.message}")
                }
            }
        } ?: run {
            link.leave()
            return Attempt.Retry(message = "The answer to Hello is not valid")
        }
        expectedSeq = 1
        requestPrefix = List(size = REQUEST_PREFIX_LENGTH) { REQUEST_CHARACTERS.random(random = random) }.joinToString("")
        requestCount = 0
        mutableState.value = mutableState.value.copy(micOn = true)
        publish(
            state = mutableState.value.copy(
                connection = ConnectionState.Connected,
                message = permissionNote(answer = answer),
                user = welcome.user,
                administrator = welcome.administrator,
                speechSide = welcome.speechSide,
            ),
        )
        return Attempt.Connected
    }

    /** Handles the events of the room until the connection ends. */
    private suspend fun serve(): End = coroutineScope {
        val reports: Channel<PlaybackReport> = Channel(capacity = Channel.UNLIMITED)
        val reporter: Job = launch {
            for (report in reports) {
                val outcome: RpcOutcome =
                    link.call(method = RpcMethod.Playback, payload = Wire.playbackReport(report = report))
                if (outcome is RpcOutcome.Error) {
                    log.warning(message = "A playback report failed: ${outcome.message}")
                }
            }
        }
        // Applies the microphone switch and the gate at the start, then at each change of the gate.
        val gateWatch: Job = launch { gate.open.collect { applyMic() } }
        if (mutableState.value.speechSide == SpeechSide.App) {
            speech.start(onReport = { report -> reports.trySend(report) })
        }
        try {
            var end: End? = null
            while (end == null) {
                end = handle(event = linkEvents.receive())
            }
            end
        } finally {
            reporter.cancel()
            gateWatch.cancel()
        }
    }

    private fun handle(event: LinkEvent): End? {
        when (event) {
            is LinkEvent.Reconnecting ->
                publish(state = mutableState.value.copy(connection = ConnectionState.Reconnecting, message = null))
            is LinkEvent.Reconnected ->
                publish(state = mutableState.value.copy(connection = ConnectionState.Connected, message = null))
            is LinkEvent.Disconnected -> return when (val reason: DisconnectReason = event.reason) {
                is DisconnectReason.DuplicateIdentity -> End.Replaced
                is DisconnectReason.Other -> End.Lost(reason = reason.text)
            }
            is LinkEvent.TextItem -> when (event.topic) {
                Topic.Content -> onContent(text = event.text)
                Topic.Speech -> onSpeech(text = event.text)
            }
            is LinkEvent.ServiceTrack -> log.info(message = "The audio track of the service: playing=${event.playing}")
        }
        return null
    }

    private fun onContent(text: String) {
        when (val parsed: Parsed<ContentItem> = Wire.parseContent(text = text)) {
            is Parsed.UnknownType -> log.warning(message = "A content item of the unknown type ${parsed.type} is dropped")
            is Parsed.Invalid -> log.warning(message = "A content item is not valid and is dropped: ${parsed.reason}")
            is Parsed.Item -> {
                val item: ContentItem = parsed.item
                if (item is ConnectionItem) {
                    log.warning(message = "A connection item of the service is dropped")
                    return
                }
                if (item.seq != expectedSeq) {
                    log.warning(message = "Content items: seq ${item.seq} came, seq $expectedSeq was expected")
                }
                expectedSeq = item.seq + 1
                channel.publish(item = item)
            }
        }
    }

    private fun onSpeech(text: String) {
        if (mutableState.value.speechSide != SpeechSide.App) {
            return
        }
        when (val parsed: Parsed<SpeechTopicItem> = Wire.parseSpeech(text = text)) {
            is Parsed.UnknownType -> log.warning(message = "A speech item of the unknown type ${parsed.type} is dropped")
            is Parsed.Invalid -> log.warning(message = "A speech item is not valid and is dropped: ${parsed.reason}")
            is Parsed.Item -> when (val item: SpeechTopicItem = parsed.item) {
                is SoundsItem -> speech.loadSounds(item = item)
                is SpeechItem -> speech.enqueue(item = item)
            }
        }
    }

    private fun publish(state: SessionState) {
        val before: SessionState = mutableState.value
        mutableState.value = state.copy(micOn = before.micOn)
        if (state.connection == ConnectionState.Connected || state.connection == ConnectionState.Reconnecting) {
            foreground.update(state = state.connection)
        }
        channel.publish(
            item = ConnectionItem(
                time = TIME_FORMAT.format(clock.now()),
                connection = state.connection,
                message = state.message,
                user = state.user,
                administrator = state.administrator,
                speechSide = state.speechSide,
            ),
        )
    }

    private fun permissionNote(answer: PermissionAnswer): String? {
        val missing: List<String> = buildList {
            if (!answer.notifications) add("notifications")
            if (!answer.bluetooth) add("Bluetooth devices")
        }
        return if (missing.isEmpty()) null else "No permission for ${missing.joinToString(separator = " and ")}"
    }

    private fun blockedMessage(retryAfterS: Long?): String = when {
        retryAfterS == null -> "Blocked"
        retryAfterS < SECONDS_IN_MINUTE -> "Blocked for $retryAfterS s"
        else -> "Blocked for ${(retryAfterS + SECONDS_IN_MINUTE - 1) / SECONDS_IN_MINUTE} min"
    }

    private companion object {
        const val REQUEST_PREFIX_LENGTH: Int = 8
        const val REQUEST_CHARACTERS: String = "abcdefghijklmnopqrstuvwxyz0123456789"
        const val SECONDS_IN_MINUTE: Long = 60
        val TIME_FORMAT: DateTimeFormatter = DateTimeFormatterBuilder().appendInstant(3).toFormatter()
    }
}
