package io.github.npstash.gustaw.voicecode.core.session

import io.github.npstash.gustaw.voicecode.core.HELLO_RETRY_WAIT
import io.github.npstash.gustaw.voicecode.core.HELLO_TRIES
import io.github.npstash.gustaw.voicecode.core.ITEM_ORDER_WAIT
import io.github.npstash.gustaw.voicecode.core.LOAD_START_WAIT
import io.github.npstash.gustaw.voicecode.core.LOAD_TRIES
import io.github.npstash.gustaw.voicecode.core.QUEUE_MAX
import io.github.npstash.gustaw.voicecode.core.REJOIN_ROUND_TIME
import io.github.npstash.gustaw.voicecode.core.REJOIN_STABLE_TIME
import io.github.npstash.gustaw.voicecode.core.REJOIN_TIME_MAX
import io.github.npstash.gustaw.voicecode.core.REJOIN_WAIT_MAX
import io.github.npstash.gustaw.voicecode.core.SDK_RECONNECT_MAX
import io.github.npstash.gustaw.voicecode.core.SERVICE_RETURN_WAIT
import io.github.npstash.gustaw.voicecode.core.channel.ContentChannel
import io.github.npstash.gustaw.voicecode.core.channel.FIRST_SEQ
import io.github.npstash.gustaw.voicecode.core.config.AppConfig
import io.github.npstash.gustaw.voicecode.core.config.ConfigKey
import io.github.npstash.gustaw.voicecode.core.config.Configuration
import io.github.npstash.gustaw.voicecode.core.model.BrokenSpeech
import io.github.npstash.gustaw.voicecode.core.model.CommandRun
import io.github.npstash.gustaw.voicecode.core.model.ConnectionItem
import io.github.npstash.gustaw.voicecode.core.model.ConnectionState
import io.github.npstash.gustaw.voicecode.core.model.ContentItem
import io.github.npstash.gustaw.voicecode.core.model.ContentPlace
import io.github.npstash.gustaw.voicecode.core.model.Hello
import io.github.npstash.gustaw.voicecode.core.model.Hold
import io.github.npstash.gustaw.voicecode.core.model.LoginRequest
import io.github.npstash.gustaw.voicecode.core.model.Parsed
import io.github.npstash.gustaw.voicecode.core.model.PlaybackReport
import io.github.npstash.gustaw.voicecode.core.model.ROOM_PROTOCOL
import io.github.npstash.gustaw.voicecode.core.model.Replay
import io.github.npstash.gustaw.voicecode.core.model.RpcErrorCode
import io.github.npstash.gustaw.voicecode.core.model.ServiceErrorCode
import io.github.npstash.gustaw.voicecode.core.model.SoundsItem
import io.github.npstash.gustaw.voicecode.core.model.SpeechItem
import io.github.npstash.gustaw.voicecode.core.model.SpeechSide
import io.github.npstash.gustaw.voicecode.core.model.SpeechTopicItem
import io.github.npstash.gustaw.voicecode.core.model.TypedCommand
import io.github.npstash.gustaw.voicecode.core.model.StateItem
import io.github.npstash.gustaw.voicecode.core.model.Welcome
import io.github.npstash.gustaw.voicecode.core.model.Wire
import io.github.npstash.gustaw.voicecode.core.ports.AppLog
import io.github.npstash.gustaw.voicecode.core.ports.Clock
import io.github.npstash.gustaw.voicecode.core.ports.DisconnectReason
import io.github.npstash.gustaw.voicecode.core.ports.EngineCheck
import io.github.npstash.gustaw.voicecode.core.ports.ForegroundControl
import io.github.npstash.gustaw.voicecode.core.ports.JoinOutcome
import io.github.npstash.gustaw.voicecode.core.ports.LinkEvent
import io.github.npstash.gustaw.voicecode.core.ports.LoginOutcome
import io.github.npstash.gustaw.voicecode.core.ports.NetworkWatch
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
import java.util.TreeMap
import kotlin.random.Random
import kotlin.time.Duration
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.selects.select
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull

/** The state of the connection, as the session knows it. */
data class SessionState(
    val connection: ConnectionState = ConnectionState.Disconnected,
    val message: String? = null,
    val user: String? = null,
    val administrator: Boolean? = null,
    val speechSide: SpeechSide? = null,
    /** The setting of the user for the microphone. */
    val micOn: Boolean = true,
    /** The setting of the user for the audio in both directions. */
    val voiceOn: Boolean = true,
    /** A call of the phone or of another app has the audio. */
    val callActive: Boolean = false,
    /** The app waits for the next login: a connect of the user gives the login at once. */
    val waiting: Boolean = false,
)

/** The speech engine of the phone, as the last check of the session found it. */
sealed interface SpeechEngineUse {
    /** No connect with the speech side `app` checked the engine yet. */
    data object NotChecked : SpeechEngineUse

    data class Used(val name: String) : SpeechEngineUse

    /** The app can use no engine: the service speaks. */
    data object None : SpeechEngineUse
}

/** The text for the user when the configuration has the speech side `app` and the app can use no engine. */
const val NO_ENGINE_TEXT: String = "This phone has no speech engine that the app can use. The service speaks. " +
    "Install an engine, e.g. Speech Services by Google, and connect again."

/** The message of the state while the app makes no timed try to connect. */
const val IDLE_TEXT: String = "No connection. The app waits for the network or for Try now."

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
    private val network: NetworkWatch,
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

    /** The end of a wait of the session. It goes through the same loop as the events of the room. */
    private sealed interface Timeout {
        /** No first item of the load came. */
        data class LoadStart(val load: Int) : Timeout

        /** The service left the room and did not come back. */
        data object ServiceReturn : Timeout

        /** The SDK started a reconnect and gave no event after it. */
        data object SdkReconnect : Timeout

        /** The speech engine of the phone does not speak. */
        data object EngineFailed : Timeout
    }

    private sealed interface HelloResult {
        data class Welcomed(val welcome: Welcome) : HelloResult

        /** The service refuses each Hello of this app. */
        data class Refused(val message: String) : HelloResult

        data class Failed(val message: String) : HelloResult

        /** Another call sent the Hello already: the load is new. */
        data object Done : HelloResult

        /** The connection of the Hello ended: its answer is not valid. */
        data object Ended : HelloResult
    }

    /** A call that the session sends in the order of its queue. */
    private sealed interface Outgoing {
        data class Report(val report: PlaybackReport) : Outgoing

        /** The app can play no speech, or can again: the service drops its speech, or speaks again. */
        data class HoldChange(val active: Boolean) : Outgoing
    }

    /** A content item that came, or only its place if the app cannot use the item. */
    private class Received(val item: ContentItem?)

    private val linkEvents: Channel<LinkEvent> = Channel(capacity = QUEUE_MAX)
    private val mutableState: MutableStateFlow<SessionState> = MutableStateFlow(SessionState())
    private val helloLock: Mutex = Mutex()
    private var job: Job? = null
    private var teardown: Job? = null
    private var helloPayload: String = ""

    /** The load of the last Welcome, or null without one. The app takes only the items of this load. */
    private var currentLoad: Int? = null

    /** The items of another load that came while a Hello had no answer yet: they can be of its load. */
    private val pendingItems: ArrayDeque<LinkEvent.TextItem> = ArrayDeque()

    /** Takes the playback reports while the session handles the events of the room. */
    private var reportSink: ((PlaybackReport) -> Unit)? = null

    /** The service refused a hold: the log has the line about it. */
    private var holdRefused: Boolean = false

    /** Takes a change of the hold of the service while the session handles the events of the room. */
    private var holdSink: ((Boolean) -> Unit)? = null
    private var expectedSeq: Long = FIRST_SEQ

    /** The content items that came before an item with a lower `seq`. */
    private val heldContent: TreeMap<Long, Received> = TreeMap()
    private var orderWait: Job? = null

    /** The connection that the session serves, or null between two connections. */
    private var serving: CoroutineScope? = null
    private val timeouts: Channel<Timeout> = Channel(capacity = QUEUE_MAX)
    private var loadWait: Job? = null
    private var returnWait: Job? = null
    private var reconnectWait: Job? = null

    /** The message of the state Connected: the functions that are off without a permission, or null. */
    private var permissionNote: String? = null

    /** The text for the user while the service speaks in place of the app, or null. */
    private var engineNote: String? = null

    /**
     * The reason why the app has no usable speech engine in this connect of the user, or null. The service speaks
     * until the next Connect of the user: a rejoin starts no new check.
     */
    private var noEngine: String? = null
    private val mutableSpeechEngine: MutableStateFlow<SpeechEngineUse> = MutableStateFlow(SpeechEngineUse.NotChecked)

    /** The conversation entry that the service speaks again, as its last state item told. */
    private var replayed: Long? = null

    /** The number of loads in sequence whose first item did not come. */
    private var emptyLoads: Int = 0

    /** The load of the last item `Connected`. */
    private var shownLoad: Int? = null

    /** The SDK connects again: its event after that gives the next Hello. */
    private var sdkReconnecting: Boolean = false

    /** The time of the last join of the service into the room of the app. */
    private var serviceJoined: Duration? = null
    private var requestPrefix: String = ""
    private var requestCount: Int = 0
    private var lastLogin: Duration? = null

    /** Ends a wait for the next login: the network changed, or the user selected Connect. */
    private val wake: Channel<Unit> = Channel(capacity = Channel.CONFLATED)

    /** The time of a change of the network that no wait used yet. */
    private var networkChange: Duration? = null

    /** The wait before the next login after a try that failed or a connection that ended early. */
    private var rejoinWait: Duration = Duration.ZERO

    /** The time at which the timed tries to connect end, or null while a connection works. */
    private var triesEnd: Duration? = null

    val state: StateFlow<SessionState> = mutableState.asStateFlow()

    /** The speech engine that the app uses with the speech side `app`. */
    val speechEngine: StateFlow<SpeechEngineUse> = mutableSpeechEngine.asStateFlow()

    /** The load of the last Welcome of this connection, or null without one. */
    val load: Int?
        get() = currentLoad

    init {
        speech.onEngineFailed = { timeouts.trySend(Timeout.EngineFailed) }
        scope.launch(start = CoroutineStart.UNDISPATCHED) {
            launch {
                network.changes.collect {
                    networkChange = clock.elapsed()
                    wake.trySend(Unit)
                }
            }
            launch {
                gate.open.collect { open -> mutableState.value = mutableState.value.copy(callActive = !open) }
            }
            link.events.collect { event ->
                if (linkEvents.trySend(event).isFailure) {
                    log.warning(message = "The queue of the room events is full: an event is dropped")
                    if (event is LinkEvent.Disconnected) {
                        // The end of the connection must reach the session: the oldest event makes room for it.
                        linkEvents.tryReceive()
                        linkEvents.trySend(event)
                    }
                }
            }
        }
    }

    /**
     * Starts a connect, if the configuration has each value that a connect needs.
     * While the app waits for the next login, the login starts at once.
     */
    fun connect(): ConnectStart {
        if (job?.isActive == true) {
            wake.trySend(Unit)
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
        end(state = SessionState(connection = ConnectionState.Disconnected))
    }

    /** Ends the connection with a reason, e.g. when the system ended the foreground service. */
    fun fail(message: String) {
        end(state = SessionState(connection = ConnectionState.Failed, message = message))
    }

    fun setMic(on: Boolean) {
        mutableState.value = mutableState.value.copy(micOn = on)
        // A mute applies at once in each state with a room. An unmute waits for the state Connected.
        if (isJoined()) {
            scope.launch { applyMic() }
        }
    }

    /**
     * Switches the audio in both directions off or on. The connection stays. The service drops the speech of the
     * time without audio. During a call, the audio cannot go on.
     */
    fun setVoice(on: Boolean) {
        val current: SessionState = mutableState.value
        if (on == current.voiceOn || job?.isActive != true || (on && !gate.open.value)) {
            return
        }
        log.info(message = "The user switched the voice ${if (on) "on" else "off"}")
        if (on) {
            // The start of the audio closes and opens the gate one time: the service must not see it.
            link.setVoice(on = true)
            mutableState.value = mutableState.value.copy(voiceOn = true)
        } else {
            mutableState.value = current.copy(voiceOn = false)
            link.setVoice(on = false)
        }
    }

    /** True while the app can play speech and send audio: the voice is on, and no call has the audio. */
    private val audible: Boolean
        get() = gate.open.value && mutableState.value.voiceOn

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

    /** The service speaks the conversation entry again, or stops that. */
    suspend fun replay(entry: Long, active: Boolean): CallResult {
        if (!active) {
            speech.cutReplay(entry = entry)
        }
        return call(method = RpcMethod.Replay, payload = Wire.replay(replay = Replay(entry = entry, active = active)))
    }

    private fun end(state: SessionState) {
        val active: Job? = job
        val before: Job? = teardown
        job = null
        teardown = scope.launch {
            before?.join()
            active?.cancelAndJoin()
            release()
            publish(state = state)
        }
    }

    private suspend fun call(method: RpcMethod, payload: String): CallResult {
        if (mutableState.value.connection != ConnectionState.Connected) {
            return CallResult.Failed(message = "Not connected")
        }
        return when (val outcome: RpcOutcome = callAfterHello(method = method, payload = payload)) {
            is RpcOutcome.Answer -> CallResult.Done
            is RpcOutcome.Error -> CallResult.Failed(message = outcome.message)
        }
    }

    /** Makes the call. If the service has no Hello of this connection, sends Hello and repeats the call one time. */
    private suspend fun callAfterHello(method: RpcMethod, payload: String): RpcOutcome {
        val connection: CoroutineScope? = serving
        val load: Int? = currentLoad
        val first: RpcOutcome = link.call(method = method, payload = payload)
        if (first !is RpcOutcome.Error || first.code != ServiceErrorCode.NO_HELLO) {
            return first
        }
        log.warning(message = "The service has no Hello of this connection: Hello again")
        when (val hello: HelloResult = hello(onlyIfLoadIs = load, connection = connection)) {
            is HelloResult.Welcomed -> enterLoad(welcome = hello.welcome)
            is HelloResult.Done -> Unit
            is HelloResult.Refused, is HelloResult.Failed -> return first
            is HelloResult.Ended -> Unit
        }
        if (hasEnded(connection = connection)) {
            return RpcOutcome.Error(code = 0, message = "The connection ended")
        }
        return link.call(method = method, payload = payload)
    }

    private fun isJoined(): Boolean =
        mutableState.value.connection == ConnectionState.Connected ||
            mutableState.value.connection == ConnectionState.Reconnecting

    /** The track is live only in the state Connected, with the microphone and the voice on, and with no call. */
    private suspend fun applyMic() {
        val live: Boolean = mutableState.value.connection == ConnectionState.Connected &&
            mutableState.value.micOn && audible
        link.setMicrophoneMuted(muted = !live)
    }

    private suspend fun run() {
        teardown?.join()
        publish(state = SessionState(connection = ConnectionState.Connecting))
        val answer: PermissionAnswer = permissions.request()
        if (!answer.recordAudio) {
            publish(state = SessionState(connection = ConnectionState.Failed, message = "No permission to record audio"))
            return
        }
        if (!foreground.start(state = ConnectionState.Connecting)) {
            publish(
                state = SessionState(connection = ConnectionState.Failed, message = "The foreground service did not start"),
            )
            return
        }
        lastLogin = null
        networkChange = null
        triesEnd = null
        noEngine = null
        rejoinWait = configuration.load().config.rejoinInterval
        while (true) {
            val config: AppConfig = configuration.load().config
            when (val attempt: Attempt = attempt(config = config, answer = answer)) {
                is Attempt.Connected -> {
                    val connected: Duration = clock.elapsed()
                    triesEnd = null
                    when (val end: End = serve()) {
                        is End.Replaced -> {
                            finish(connection = ConnectionState.Replaced, message = "Replaced by another device")
                            return
                        }
                        is End.Lost -> {
                            log.warning(message = "The connection ended: ${end.reason}")
                            speech.stop()
                            link.leave()
                            triesEnd = clock.elapsed() + REJOIN_TIME_MAX
                            currentLoad = null
                            pendingItems.clear()
                            publish(
                                state = mutableState.value.copy(
                                    connection = ConnectionState.Reconnecting,
                                    message = "The connection ended: ${end.reason}",
                                ),
                            )
                            if (clock.elapsed() - connected >= REJOIN_STABLE_TIME) {
                                // The connection worked for some time: the login comes at once, and the
                                // waits start again at the rejoin interval.
                                rejoinWait = config.rejoinInterval
                            } else {
                                waitForLogin(interval = nextWait(config = config))
                            }
                        }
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
                    rest(config = config)
                }
            }
        }
    }

    /**
     * The wait after a try that failed. After the time of the timed tries, the app makes no timed try: it waits
     * for a change of the network or for the user, and the processor can sleep.
     */
    private suspend fun rest(config: AppConfig) {
        val now: Duration = clock.elapsed()
        val end: Duration = triesEnd ?: (now + REJOIN_TIME_MAX).also { triesEnd = it }
        if (now < end) {
            pause(duration = nextWait(config = config))
            return
        }
        val change: Duration? = networkChange
        val last: Duration? = lastLogin
        networkChange = null
        while (wake.tryReceive().isSuccess) {
            // A connect of the user outside of a wait starts nothing.
        }
        if (change == null || last == null || change < last) {
            log.warning(message = "The timed tries to connect end: the app waits for the network or for the user")
            publish(
                state = mutableState.value.copy(
                    connection = ConnectionState.Reconnecting,
                    message = IDLE_TEXT,
                    waiting = true,
                ),
            )
            foreground.setIdle(idle = true)
            try {
                wake.receive()
            } finally {
                foreground.setIdle(idle = false)
                networkChange = null
                mutableState.value = mutableState.value.copy(waiting = false)
            }
        }
        log.info(message = "The tries to connect start again")
        triesEnd = clock.elapsed() + REJOIN_ROUND_TIME
        rejoinWait = config.rejoinInterval
        publish(state = mutableState.value.copy(connection = ConnectionState.Reconnecting, message = null))
    }

    /** The wait before the next login. The waits grow from the rejoin interval to the maximum. */
    private fun nextWait(config: AppConfig): Duration {
        val wait: Duration = rejoinWait
        rejoinWait = minOf(wait * 2, maxOf(REJOIN_WAIT_MAX, config.rejoinInterval))
        return wait
    }

    /**
     * Waits for the next login. A change of the network and a connect of the user end the wait. A change of the
     * network during the try before gives no wait.
     */
    private suspend fun pause(duration: Duration) {
        val change: Duration? = networkChange
        val last: Duration? = lastLogin
        networkChange = null
        while (wake.tryReceive().isSuccess) {
            // A connect of the user outside of a wait starts nothing.
        }
        if (change != null && last != null && change >= last) {
            return
        }
        mutableState.value = mutableState.value.copy(waiting = true)
        try {
            coroutineScope {
                val timer: Job = launch { clock.wait(duration = duration) }
                val woken: Job = launch { wake.receive() }
                select {
                    timer.onJoin { }
                    woken.onJoin { log.info(message = "The next login starts at once") }
                }
                timer.cancel()
                woken.cancel()
            }
        } finally {
            networkChange = null
            mutableState.value = mutableState.value.copy(waiting = false)
        }
    }

    /** Keeps the interval between the starts of two logins, also when each connection ends at once. */
    private suspend fun waitForLogin(interval: Duration) {
        val before: Duration = lastLogin ?: return
        val since: Duration = clock.elapsed() - before
        if (since < interval) {
            pause(duration = interval - since)
        }
    }

    private suspend fun finish(connection: ConnectionState, message: String) {
        release()
        publish(state = SessionState(connection = connection, message = message))
    }

    private suspend fun release() {
        link.stopAudio()
        currentLoad = null
        pendingItems.clear()
        speech.shutdown()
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
        emptyLoads = 0
        sdkReconnecting = false
        serviceJoined = null
        lastLogin = clock.elapsed()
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
            is LoginOutcome.NotPossible -> return Attempt.Stop(message = login.message)
            is LoginOutcome.Unavailable -> return Attempt.Retry(message = "The service is not available: ${login.message}")
        }
        when (val join: JoinOutcome = link.join(login = result)) {
            is JoinOutcome.Joined -> Unit
            is JoinOutcome.NotPossible -> return Attempt.Stop(message = join.message)
            is JoinOutcome.Failed -> return Attempt.Retry(message = "The join of the room failed: ${join.message}")
        }
        val side: SpeechSide = usableSide(wanted = config.speechSide)
        helloPayload = Wire.hello(hello = Hello(protocol = ROOM_PROTOCOL, speechSide = side, appVersion = appVersion))
        return when (val hello: HelloResult = hello()) {
            is HelloResult.Welcomed, is HelloResult.Done -> {
                // The service answered: only now the app switches the audio on and publishes the microphone.
                val audio: JoinOutcome = link.startAudio()
                if (audio !is JoinOutcome.Joined) {
                    link.leave()
                    val reason: String = when (audio) {
                        is JoinOutcome.Failed -> audio.message
                        is JoinOutcome.NotPossible -> audio.message
                        is JoinOutcome.Joined -> ""
                    }
                    return Attempt.Retry(message = "The audio did not start: $reason")
                }
                permissionNote = permissionNote(answer = answer)
                if (hello is HelloResult.Welcomed) {
                    enterLoad(welcome = hello.welcome)
                }
                Attempt.Connected
            }
            is HelloResult.Refused -> {
                link.leave()
                Attempt.Stop(message = hello.message)
            }
            is HelloResult.Failed -> {
                link.leave()
                Attempt.Retry(message = hello.message)
            }
            is HelloResult.Ended -> {
                link.leave()
                Attempt.Retry(message = "The connection ended")
            }
        }
    }

    /**
     * The speech side of the Hello. The side `app` needs a speech engine that the app can use: without one the
     * service speaks in this connection, and the setting stays. The side `service` starts no check.
     */
    private suspend fun usableSide(wanted: SpeechSide): SpeechSide {
        if (wanted != SpeechSide.App) {
            engineNote = null
            return wanted
        }
        val check: EngineCheck = noEngine?.let { EngineCheck.NotUsable(reason = it) } ?: speech.prepare()
        return when (check) {
            is EngineCheck.Usable -> {
                engineNote = null
                mutableSpeechEngine.value = SpeechEngineUse.Used(name = check.name)
                SpeechSide.App
            }
            is EngineCheck.NotUsable -> {
                if (noEngine == null) {
                    log.warning(message = "No speech engine that the app can use (${check.reason}): the service speaks")
                }
                noEngine = check.reason
                engineNote = NO_ENGINE_TEXT
                mutableSpeechEngine.value = SpeechEngineUse.None
                SpeechSide.Service
            }
        }
    }

    /** The speech engine does not speak: the service speaks from now, after a new Hello in the same room. */
    private suspend fun onEngineFailed(): End? {
        if (mutableState.value.speechSide != SpeechSide.App || currentLoad == null || sdkReconnecting) {
            return null
        }
        log.warning(message = "No speech engine that the app can use (the engine did not speak): the service speaks")
        noEngine = "the engine did not speak"
        speech.stop()
        helloPayload = Wire.hello(
            hello = Hello(protocol = ROOM_PROTOCOL, speechSide = usableSide(wanted = SpeechSide.App), appVersion = appVersion),
        )
        return helloAgain()
    }

    /**
     * Sends Hello. The service answers "bad request" while it does not see the app in the room, and the SDK answers
     * "method not supported" while the service did not register its methods: these errors get a limited number of new tries.
     */
    private suspend fun hello(): HelloResult {
        val connection: CoroutineScope? = serving
        return helloLock.withLock { helloLocked(connection = connection) }
    }

    /** Sends Hello only if no other call got a new load in the time between. */
    private suspend fun hello(onlyIfLoadIs: Int?, connection: CoroutineScope?): HelloResult = helloLock.withLock {
        when {
            hasEnded(connection = connection) -> HelloResult.Ended
            currentLoad != onlyIfLoadIs -> HelloResult.Done
            else -> helloLocked(connection = connection)
        }
    }

    /** Tells if the session left this connection, or if the SDK replaces it now: the Hello after that gives the state. */
    private fun hasEnded(connection: CoroutineScope?): Boolean = serving !== connection || sdkReconnecting

    /** Sends Hello for the connection. If the connection ends before the answer, the answer changes nothing. */
    private suspend fun helloLocked(connection: CoroutineScope?): HelloResult {
        var message = ""
        repeat(times = HELLO_TRIES) { number ->
            if (number > 0) {
                clock.wait(duration = HELLO_RETRY_WAIT)
            }
            if (hasEnded(connection = connection)) {
                return HelloResult.Ended
            }
            val outcome: RpcOutcome = link.call(method = RpcMethod.Hello, payload = helloPayload)
            if (hasEnded(connection = connection)) {
                return HelloResult.Ended
            }
            when (outcome) {
                is RpcOutcome.Answer -> {
                    val welcome: Welcome = Wire.parseWelcome(text = outcome.payload)
                        ?: return HelloResult.Failed(message = "The answer to Hello is not valid")
                    startLoad(load = welcome.load)
                    return HelloResult.Welcomed(welcome = welcome)
                }
                is RpcOutcome.Error -> {
                    message = outcome.message
                    if (outcome.code == ServiceErrorCode.UNSUPPORTED_PROTOCOL) {
                        return HelloResult.Refused(message = outcome.message)
                    }
                    if (outcome.code != ServiceErrorCode.BAD_REQUEST && outcome.code != RpcErrorCode.METHOD_NOT_SUPPORTED) {
                        return HelloResult.Failed(message = "The service did not answer Hello: ${outcome.message}")
                    }
                }
            }
        }
        return HelloResult.Failed(message = "The service did not accept Hello: $message")
    }

    /** The answer Welcome starts a load: the service sends the start items with this load, with `seq` from 1. */
    private fun startLoad(load: Int) {
        currentLoad = load
        expectedSeq = FIRST_SEQ
        heldContent.clear()
        orderWait?.cancel()
        orderWait = null
        requestPrefix = List(size = REQUEST_PREFIX_LENGTH) { REQUEST_CHARACTERS.random(random = random) }.joinToString("")
        requestCount = 0
    }

    /**
     * Shows the new load to the receivers, then takes the items of this load that came before the answer Welcome.
     * The state Connected shows no reason of the state before it.
     */
    private suspend fun enterLoad(welcome: Welcome) {
        returnWait?.cancel()
        returnWait = null
        if (welcome.load == shownLoad && currentLoad != null) {
            // A service that started again can give the number of the load before. The receivers must see a new load.
            currentLoad = null
            publish(state = mutableState.value.copy(connection = ConnectionState.Reconnecting, message = null))
            currentLoad = welcome.load
        }
        shownLoad = welcome.load
        val notes: List<String> = listOfNotNull(permissionNote, engineNote)
        publishConnected(welcome = welcome, message = notes.joinToString(separator = " ").ifEmpty { null })
        waitForLoadStart()
        val sink: ((PlaybackReport) -> Unit)? = reportSink
        if (sink != null) {
            if (welcome.speechSide == SpeechSide.App) speech.start(onReport = sink) else speech.stop()
            applyMic()
        }
        // The service starts each load without a hold and without a replay.
        replayed = null
        if (!audible) {
            holdSink?.invoke(true)
        }
        val waiting: List<LinkEvent.TextItem> = pendingItems.toList()
        pendingItems.clear()
        // An item that is not of the new load is of no load that the app can get: it is dropped.
        waiting.forEach { onText(event = it, hold = false) }
    }

    /** Starts the wait for the first item of the load. The service can lose the start items of an early Hello. */
    private fun waitForLoadStart() {
        loadWait?.cancel()
        val load: Int = currentLoad ?: return
        loadWait = serving?.launch {
            clock.wait(duration = LOAD_START_WAIT)
            timeouts.trySend(Timeout.LoadStart(load = load))
        }
    }

    private fun onText(event: LinkEvent.TextItem, hold: Boolean = true) {
        when (event.topic) {
            Topic.Content -> onContent(event = event, hold = hold)
            Topic.Speech -> onSpeech(event = event, hold = hold)
        }
    }

    /** Tells if the item is of the current load. An item of another load is kept only while a Hello has no answer. */
    private fun isCurrent(load: Int, event: LinkEvent.TextItem, hold: Boolean): Boolean {
        if (load == currentLoad) {
            return true
        }
        if (hold && helloLock.isLocked && pendingItems.size < QUEUE_MAX) {
            pendingItems.addLast(event)
        } else {
            log.debug(message = "An item of the load $load is dropped: the load is $currentLoad")
        }
        return false
    }

    private fun publishConnected(welcome: Welcome, message: String?) {
        publish(
            state = mutableState.value.copy(
                connection = ConnectionState.Connected,
                message = message,
                user = welcome.user,
                administrator = welcome.administrator,
                speechSide = welcome.speechSide,
            ),
        )
    }

    /** Handles the events of the room until the connection ends. */
    private suspend fun serve(): End = coroutineScope {
        val outgoing: Channel<Outgoing> = Channel(capacity = QUEUE_MAX)
        val reporter: Job = launch {
            for (item in outgoing) {
                send(item = item)
            }
        }
        val onReport: (PlaybackReport) -> Unit = { report ->
            if (outgoing.trySend(Outgoing.Report(report = report)).isFailure) {
                log.warning(message = "The queue of the playback reports is full: a report is dropped")
            }
        }
        val onHold: (Boolean) -> Unit = { active ->
            if (outgoing.trySend(Outgoing.HoldChange(active = active)).isFailure) {
                log.warning(message = "The queue of the playback reports is full: a hold change is dropped")
            }
        }
        // Applies the settings and the gate at the start, then at each change. While the app can play no speech,
        // the service drops its speech. The hold goes into the queue before the player stops.
        val gateWatch: Job = launch {
            var start = true
            combine(gate.open, mutableState.map { it.voiceOn }) { open, on -> open && on }.distinctUntilChanged().collect { on ->
                applyMic()
                if (on) {
                    speech.resume()
                    if (!start) onHold(false)
                } else {
                    onHold(true)
                    speech.hold()
                }
                start = false
            }
        }
        if (mutableState.value.speechSide == SpeechSide.App) {
            speech.start(onReport = onReport)
        }
        serving = this
        reportSink = onReport
        holdSink = onHold
        while (timeouts.tryReceive().isSuccess) {
            // The end of a wait of the connection before is not valid.
        }
        waitForLoadStart()
        try {
            var end: End? = null
            while (end == null) {
                end = select {
                    linkEvents.onReceive { event -> handle(event = event) }
                    timeouts.onReceive { timeout -> onTimeout(timeout = timeout) }
                }
            }
            end
        } finally {
            serving = null
            reportSink = null
            holdSink = null
            orderWait?.cancel()
            orderWait = null
            loadWait?.cancel()
            loadWait = null
            returnWait?.cancel()
            returnWait = null
            reconnectWait?.cancel()
            reconnectWait = null
            reporter.cancel()
            gateWatch.cancel()
        }
    }

    private suspend fun send(item: Outgoing) {
        when (item) {
            is Outgoing.Report -> {
                val outcome: RpcOutcome =
                    callAfterHello(method = RpcMethod.Playback, payload = Wire.playbackReport(report = item.report))
                if (outcome is RpcOutcome.Error) {
                    log.warning(message = "A playback report failed: ${outcome.message}")
                }
            }
            is Outgoing.HoldChange -> {
                val outcome: RpcOutcome =
                    callAfterHello(method = RpcMethod.Hold, payload = Wire.hold(hold = Hold(active = item.active)))
                when {
                    outcome !is RpcOutcome.Error -> Unit
                    // A service of an earlier version has no hold: it refuses the call, or it has no such method.
                    outcome.code == ServiceErrorCode.BAD_REQUEST || outcome.code == RpcErrorCode.METHOD_NOT_SUPPORTED ->
                        if (!holdRefused) {
                            holdRefused = true
                            log.info(message = "The service has no hold of its outputs: ${outcome.message}")
                        }
                    else -> log.warning(message = "The hold of the outputs (active=${item.active}) failed: ${outcome.message}")
                }
            }
        }
    }

    private suspend fun handle(event: LinkEvent): End? {
        when (event) {
            is LinkEvent.Reconnecting -> {
                sdkReconnecting = true
                publish(state = mutableState.value.copy(connection = ConnectionState.Reconnecting, message = null))
                // No audio goes out until the next Welcome.
                applyMic()
                // The SDK can stay in its reconnect with no event: the wait has an upper limit.
                reconnectWait?.cancel()
                reconnectWait = serving?.launch {
                    clock.wait(duration = SDK_RECONNECT_MAX)
                    timeouts.trySend(Timeout.SdkReconnect)
                }
            }
            is LinkEvent.Reconnected -> {
                sdkReconnecting = false
                reconnectWait?.cancel()
                reconnectWait = null
                return helloAgain()
            }
            is LinkEvent.ServiceLeft -> return onServiceLeft()
            is LinkEvent.ServiceJoined -> {
                serviceJoined = clock.elapsed()
                // During a reconnect of the SDK, the event after it gives the Hello.
                return if (sdkReconnecting) null else helloAgain()
            }
            is LinkEvent.Disconnected -> return when (val reason: DisconnectReason = event.reason) {
                is DisconnectReason.DuplicateIdentity -> End.Replaced
                is DisconnectReason.Other -> End.Lost(reason = reason.text)
            }
            is LinkEvent.TextItem -> onText(event = event)
            is LinkEvent.ServiceTrack -> log.info(message = "The audio track of the service: playing=${event.playing}")
        }
        return null
    }

    /**
     * Sends Hello in a room that the app did not leave.
     * After a reconnect of the SDK: the SDK connected again. This can be a new join at the server: then the service waits for a Hello.
     * The app cannot tell the two cases apart, so it always sends Hello again.
     */
    private suspend fun helloAgain(): End? {
        return when (val hello: HelloResult = hello()) {
            is HelloResult.Welcomed -> {
                enterLoad(welcome = hello.welcome)
                null
            }
            is HelloResult.Done -> null
            is HelloResult.Refused -> End.Lost(reason = hello.message)
            is HelloResult.Failed -> End.Lost(reason = hello.message)
            is HelloResult.Ended -> End.Lost(reason = "the connection ended")
        }
    }

    /**
     * The service left the room. It can come back by itself: the app waits for it in the room for a limited time,
     * then logs in again, which makes the service join. If the service joined a short time before, the two events
     * came in the other order: a Hello tells at once if the service is there.
     */
    private suspend fun onServiceLeft(): End? {
        currentLoad = null
        loadWait?.cancel()
        speech.stop()
        publish(
            state = mutableState.value.copy(connection = ConnectionState.Reconnecting, message = "The service left the room"),
        )
        applyMic()
        val joined: Duration? = serviceJoined
        serviceJoined = null
        if (joined != null && clock.elapsed() - joined < SERVICE_RETURN_WAIT && !sdkReconnecting) {
            return helloAgain()
        }
        returnWait?.cancel()
        returnWait = serving?.launch {
            clock.wait(duration = SERVICE_RETURN_WAIT)
            timeouts.trySend(Timeout.ServiceReturn)
        }
        return null
    }

    private suspend fun onTimeout(timeout: Timeout): End? = when (timeout) {
        is Timeout.SdkReconnect ->
            if (sdkReconnecting) End.Lost(reason = "the reconnect of the SDK did not end") else null
        is Timeout.EngineFailed -> onEngineFailed()
        // During a reconnect of the SDK, the Hello after it tells if the service is there.
        is Timeout.ServiceReturn ->
            if (currentLoad == null && !sdkReconnecting) End.Lost(reason = "the service left the room") else null
        is Timeout.LoadStart -> when {
            timeout.load != currentLoad || sdkReconnecting || loadWait == null -> null
            emptyLoads + 1 >= LOAD_TRIES -> End.Lost(reason = "the service sent no start items")
            else -> {
                emptyLoads += 1
                log.warning(message = "No first item of the load ${timeout.load} came: Hello again")
                helloAgain()
            }
        }
    }

    private fun onContent(event: LinkEvent.TextItem, hold: Boolean) {
        when (val parsed: Parsed<ContentItem> = Wire.parseContent(text = event.text)) {
            is Parsed.UnknownType -> {
                log.warning(message = "A content item of the unknown type ${parsed.type} is dropped")
                skip(event = event, hold = hold)
            }
            is Parsed.Invalid -> {
                log.warning(message = "A content item is not valid and is dropped: ${parsed.reason}")
                skip(event = event, hold = hold)
            }
            is Parsed.Item -> {
                val item: ContentItem = parsed.item
                if (item is ConnectionItem) {
                    log.warning(message = "A connection item of the service is dropped")
                    skip(event = event, hold = hold)
                    return
                }
                if (isCurrent(load = item.load, event = event, hold = hold)) {
                    order(seq = item.seq, received = Received(item = item))
                }
            }
        }
    }

    /** Counts an item that the app cannot use as received, so that no other item waits for it. */
    private fun skip(event: LinkEvent.TextItem, hold: Boolean) {
        val place: ContentPlace = Wire.contentPlace(text = event.text) ?: return
        if (isCurrent(load = place.load, event = event, hold = hold)) {
            order(seq = place.seq, received = Received(item = null))
        }
    }

    /**
     * The carrier does not keep the order of the items. An item with a `seq` above the expected one waits
     * for the items before it, for a limited time.
     */
    private fun order(seq: Long, received: Received) {
        if (seq < expectedSeq || seq in heldContent) {
            log.warning(message = "Content items: seq $seq came again or too late and is dropped")
            return
        }
        if (seq == FIRST_SEQ) {
            loadWait?.cancel()
            loadWait = null
            emptyLoads = 0
        }
        heldContent[seq] = received
        releaseContent()
        if (heldContent.size > QUEUE_MAX) {
            acceptGap()
        }
    }

    private fun releaseContent() {
        var progress = false
        while (true) {
            val next: Received = heldContent.remove(expectedSeq) ?: break
            expectedSeq += 1
            progress = true
            next.item?.let { item ->
                if (item is StateItem) onReplay(entry = item.replay)
                channel.publish(item = item)
            }
        }
        if (progress || heldContent.isEmpty()) {
            orderWait?.cancel()
            orderWait = null
        }
        if (heldContent.isNotEmpty() && orderWait == null) {
            orderWait = serving?.launch {
                clock.wait(duration = ITEM_ORDER_WAIT)
                orderWait = null
                acceptGap()
            }
        }
    }

    /** The state of the service shows a replay no more: its speech stops, if the app makes it. */
    private fun onReplay(entry: Long?) {
        val before: Long? = replayed
        replayed = entry
        if (before != null && before != entry) {
            speech.cutReplay(entry = before)
        }
    }

    /** The missing items did not come in time: the app continues with the lowest `seq` that it has. */
    private fun acceptGap() {
        val first: Long = heldContent.keys.firstOrNull() ?: return
        log.warning(message = "Content items: seq $first came, seq $expectedSeq was expected")
        expectedSeq = first
        releaseContent()
    }

    private fun onSpeech(event: LinkEvent.TextItem, hold: Boolean) {
        if (mutableState.value.speechSide != SpeechSide.App) {
            return
        }
        when (val parsed: Parsed<SpeechTopicItem> = Wire.parseSpeech(text = event.text)) {
            is Parsed.UnknownType -> log.warning(message = "A speech item of the unknown type ${parsed.type} is dropped")
            is Parsed.Invalid -> {
                // The service waits for the report of each speech item, also of one that the app cannot play.
                val broken: BrokenSpeech? = Wire.brokenSpeech(text = event.text)
                log.warning(message = "A speech item is not valid: ${parsed.reason}")
                if (broken != null && isCurrent(load = broken.load, event = event, hold = hold)) {
                    speech.enqueueBroken(item = broken)
                }
            }
            is Parsed.Item -> {
                val item: SpeechTopicItem = parsed.item
                if (isCurrent(load = item.load, event = event, hold = hold)) {
                    when (item) {
                        is SoundsItem -> speech.loadSounds(item = item)
                        is SpeechItem -> speech.enqueue(item = item)
                    }
                }
            }
        }
    }

    private fun publish(state: SessionState) {
        val before: SessionState = mutableState.value
        val idle: Boolean = state.connection == ConnectionState.Disconnected ||
            state.connection == ConnectionState.Failed || state.connection == ConnectionState.Replaced
        // The settings of the user end with the connection: each Connect starts with both on. A rejoin keeps them.
        if (idle && !before.voiceOn) {
            link.setVoice(on = true)
        }
        mutableState.value = state.copy(
            micOn = before.micOn || idle,
            voiceOn = before.voiceOn || idle,
            callActive = !gate.open.value,
        )
        if (state.connection == ConnectionState.Connected || state.connection == ConnectionState.Reconnecting) {
            foreground.update(state = state.connection)
        }
        channel.publish(
            item = ConnectionItem(
                time = TIME_FORMAT.format(clock.now()),
                load = currentLoad ?: 0,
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
