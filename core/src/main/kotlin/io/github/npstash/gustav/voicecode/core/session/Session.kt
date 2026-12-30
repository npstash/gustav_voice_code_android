package io.github.npstash.gustav.voicecode.core.session

import io.github.npstash.gustav.voicecode.core.HELLO_RETRY_WAIT
import io.github.npstash.gustav.voicecode.core.HELLO_TRIES
import io.github.npstash.gustav.voicecode.core.ITEM_ORDER_WAIT
import io.github.npstash.gustav.voicecode.core.LOAD_START_WAIT
import io.github.npstash.gustav.voicecode.core.LOAD_TRIES
import io.github.npstash.gustav.voicecode.core.QUEUE_MAX
import io.github.npstash.gustav.voicecode.core.REJOIN_ROUND_TIME
import io.github.npstash.gustav.voicecode.core.REJOIN_STABLE_TIME
import io.github.npstash.gustav.voicecode.core.REJOIN_TIME_MAX
import io.github.npstash.gustav.voicecode.core.REJOIN_WAIT_MAX
import io.github.npstash.gustav.voicecode.core.SDK_RECONNECT_MAX
import io.github.npstash.gustav.voicecode.core.SERVICE_RETURN_WAIT
import io.github.npstash.gustav.voicecode.core.SPEECH_TRACK_MISSING_WAIT
import io.github.npstash.gustav.voicecode.core.SPEECH_TRACK_WAIT
import io.github.npstash.gustav.voicecode.core.config.AppConfig
import io.github.npstash.gustav.voicecode.core.config.ConfigKey
import io.github.npstash.gustav.voicecode.core.config.Configuration
import io.github.npstash.gustav.voicecode.core.model.CommandRun
import io.github.npstash.gustav.voicecode.core.model.ConnectionChange
import io.github.npstash.gustav.voicecode.core.model.ConnectionState
import io.github.npstash.gustav.voicecode.core.model.ContentItem
import io.github.npstash.gustav.voicecode.core.model.ContentPlace
import io.github.npstash.gustav.voicecode.core.model.Hello
import io.github.npstash.gustav.voicecode.core.model.LoginRequest
import io.github.npstash.gustav.voicecode.core.model.Parsed
import io.github.npstash.gustav.voicecode.core.model.PasswordChange
import io.github.npstash.gustav.voicecode.core.model.ROOM_PROTOCOL
import io.github.npstash.gustav.voicecode.core.model.Replay
import io.github.npstash.gustav.voicecode.core.model.RpcErrorCode
import io.github.npstash.gustav.voicecode.core.model.ServiceErrorCode
import io.github.npstash.gustav.voicecode.core.model.SettingChange
import io.github.npstash.gustav.voicecode.core.model.SettingsRequest
import io.github.npstash.gustav.voicecode.core.model.TypedCommand
import io.github.npstash.gustav.voicecode.core.model.Welcome
import io.github.npstash.gustav.voicecode.core.model.Wire
import io.github.npstash.gustav.voicecode.core.ports.AppAttribute
import io.github.npstash.gustav.voicecode.core.ports.AppLog
import io.github.npstash.gustav.voicecode.core.ports.Clock
import io.github.npstash.gustav.voicecode.core.ports.DisconnectReason
import io.github.npstash.gustav.voicecode.core.ports.ForegroundControl
import io.github.npstash.gustav.voicecode.core.ports.JoinOutcome
import io.github.npstash.gustav.voicecode.core.ports.LinkEvent
import io.github.npstash.gustav.voicecode.core.ports.LoginOutcome
import io.github.npstash.gustav.voicecode.core.ports.NetworkWatch
import io.github.npstash.gustav.voicecode.core.ports.PermissionAnswer
import io.github.npstash.gustav.voicecode.core.ports.Permissions
import io.github.npstash.gustav.voicecode.core.ports.RpcMethod
import io.github.npstash.gustav.voicecode.core.ports.RpcOutcome
import io.github.npstash.gustav.voicecode.core.ports.ServiceLink
import io.github.npstash.gustav.voicecode.core.ports.VoiceGate
import java.util.TreeMap
import kotlin.random.Random
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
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
    val username: String? = null,
    /** The setting of the user for the microphone. */
    val micOn: Boolean = true,
    /** The setting of the user for the audio in both directions. */
    val voiceOn: Boolean = true,
    /** A call of the phone or of another app has the audio. */
    val callActive: Boolean = false,
)

/** The end of a connection without a Disconnect of the user, with the settings of the audio before the end. */
data class SessionEnd(
    val message: String?,
    val voiceOn: Boolean,
    val callActive: Boolean,
)

/** The `seq` of the first content item of a load. */
private const val FIRST_SEQ: Long = 1

/** The wait between two looks for the track `speech` that the service did not publish yet. */
private val SPEECH_TRACK_CHECK_INTERVAL: Duration = 500.milliseconds

/** The message of the state while the app makes no timed try to connect. */
const val IDLE_TEXT: String = "No connection. The app waits for the network."

/** The message of the state Connected while the voice is on and the audio track of the service does not come. */
const val NO_SPEECH_TEXT: String = "No audio from the service"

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
 * and the path of the content items.
 */
class Session(
    private val link: ServiceLink,
    private val configuration: Configuration,
    /** Gets each content item, in the order of `seq`. */
    private val giveContent: (ContentItem) -> Unit,
    /** Gets each change of the connection state. */
    private val giveConnection: (ConnectionChange) -> Unit,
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

    /** The end of a wait or of the user session. It goes through the same loop as the events of the room. */
    private sealed interface Timeout {
        /** No first item of the load came. */
        data class LoadStart(val load: Int) : Timeout

        /** The service left the room and did not come back. */
        data object ServiceReturn : Timeout

        /** The SDK started a reconnect and gave no event after it. */
        data object SdkReconnect : Timeout

        /** The voice is on, the service published the track `speech`, and the app does not get it. */
        data object SpeechTrack : Timeout

        /** The service refused a call: the user session of the app ended. */
        data object UserSession : Timeout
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

    /** A content item that came, or only its place if the app cannot use the item. */
    private class Received(val item: ContentItem?)

    private val linkEvents: Channel<LinkEvent> = Channel(capacity = QUEUE_MAX)
    private val mutableState: MutableStateFlow<SessionState> = MutableStateFlow(SessionState())

    /** True while the app gets the track `speech` of the service, as the link reports it. */
    private val speechTrack: MutableStateFlow<Boolean> = MutableStateFlow(false)

    /** The app joined again because the track `speech` did not come, and the track did not come since then. */
    private var speechRejoined: Boolean = false

    /** The state Connected shows that the audio of the service does not come. */
    private var speechNote: Boolean = false
    private val helloLock: Mutex = Mutex()
    private var job: Job? = null
    private var teardown: Job? = null

    /** The session ID of the last login. */
    private var sessionId: String = ""

    /** The load of the last Welcome, or null without one. The app takes only the items of this load. */
    private var currentLoad: Int? = null

    /** The items of another load that came while a Hello had no answer yet: they can be of its load. */
    private val pendingItems: ArrayDeque<LinkEvent.TextItem> = ArrayDeque()

    /** The hold of the participant attributes: the app can play no audio of the service, and the service drops its speech. */
    private var holdActive: Boolean = false

    /**
     * Takes a change of the hold of the service while the session handles the events of the room. Active: the app
     * can play no audio of the service, and the service drops its speech. Not active: the service speaks again.
     */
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

    /** The number of loads in sequence whose first item did not come. */
    private var emptyLoads: Int = 0

    /** The load of the last change `Connected`. */
    private var shownLoad: Int? = null

    /** The SDK connects again: its event after that gives the next Hello. */
    private var sdkReconnecting: Boolean = false

    /** The time of the last join of the service into the room of the app. */
    private var serviceJoined: Duration? = null
    private var requestPrefix: String = ""
    private var requestCount: Int = 0
    private var lastLogin: Duration? = null

    /** Ends a wait for the next login: the network changed. */
    private val wake: Channel<Unit> = Channel(capacity = Channel.CONFLATED)

    /** The time of a change of the network that no wait used yet. */
    private var networkChange: Duration? = null

    /** The wait before the next login after a try that failed or a connection that ended early. */
    private var rejoinWait: Duration = Duration.ZERO

    /** The time at which the timed tries to connect end, or null while a connection works. */
    private var triesEnd: Duration? = null

    val state: StateFlow<SessionState> = mutableState.asStateFlow()

    /** The user selected Disconnect: the next end of the connection is no end for [ends]. */
    private var endByUser: Boolean = false
    private val mutableEnds: MutableSharedFlow<SessionEnd> = MutableSharedFlow(extraBufferCapacity = ENDS_BUFFER)

    /** Each end of a connection without a Disconnect of the user. */
    val ends: SharedFlow<SessionEnd> = mutableEnds.asSharedFlow()

    /** The load of the last Welcome of this connection, or null without one. */
    val load: Int?
        get() = currentLoad

    init {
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
        if (job?.isActive == true) {
            endByUser = true
        }
        end(state = SessionState(connection = ConnectionState.Disconnected))
    }

    /** Disconnects, and waits until the app left the room and the foreground service got its end. */
    suspend fun disconnectAndWait() {
        disconnect()
        teardown?.join()
    }

    /** Ends the connection with a reason of the app, e.g. a time limit or a failed unlock. */
    fun stop(message: String) {
        if (job?.isActive != true) {
            return
        }
        log.info(message = "The app ends the connection: $message")
        end(state = SessionState(connection = ConnectionState.Disconnected, message = message))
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

    /** True while the app can play the audio of the service and send audio. Then the voice is on, and no call has the audio. */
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
    suspend fun replay(entry: Long, active: Boolean): CallResult =
        call(method = RpcMethod.Replay, payload = Wire.replay(replay = Replay(entry = entry, active = active)))

    /** Asks for the user settings: they come as a content item. */
    suspend fun requestSettings(request: String): CallResult =
        call(method = RpcMethod.Settings, payload = Wire.settingsRequest(request = SettingsRequest(request = request)))

    /** Changes a user setting. Without a value, it goes back to the default of the service. */
    suspend fun changeSetting(request: String, name: String, value: String?): CallResult = call(
        method = RpcMethod.SetSetting,
        payload = Wire.settingChange(change = SettingChange(request = request, name = name, value = value)),
    )

    suspend fun changePassword(request: String, current: String, new: String): CallResult = call(
        method = RpcMethod.ChangePassword,
        payload = Wire.passwordChange(change = PasswordChange(request = request, current = current, new = new)),
    )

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
            is RpcOutcome.Error -> {
                if (outcome.code == ServiceErrorCode.SESSION_ENDED) {
                    timeouts.trySend(Timeout.UserSession)
                }
                CallResult.Failed(message = outcome.message)
            }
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
        endByUser = false
        // Each Connect starts with the voice off. The microphone keeps its setting.
        link.setVoice(on = false)
        publish(state = SessionState(connection = ConnectionState.Connecting), voiceOn = false)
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
        speechRejoined = false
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
     * for a change of the network, and the processor can sleep.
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
            // A change of the network before this wait is in networkChange.
        }
        if (change == null || last == null || change < last) {
            log.warning(message = "The timed tries to connect end: the app waits for the network")
            publish(
                state = mutableState.value.copy(
                    connection = ConnectionState.Reconnecting,
                    message = IDLE_TEXT,
                ),
            )
            foreground.setIdle(idle = true)
            try {
                wake.receive()
            } finally {
                foreground.setIdle(idle = false)
                networkChange = null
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
     * Waits for the next login. A change of the network ends the wait. A change of the network during the try
     * before gives no wait.
     */
    private suspend fun pause(duration: Duration) {
        val change: Duration? = networkChange
        val last: Duration? = lastLogin
        networkChange = null
        while (wake.tryReceive().isSuccess) {
            // A change of the network before this wait is in networkChange.
        }
        if (change != null && last != null && change >= last) {
            return
        }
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
        // The track of the room before ends without an event.
        speechTrack.value = false
        speechNote = false
        emptyLoads = 0
        sdkReconnecting = false
        serviceJoined = null
        lastLogin = clock.elapsed()
        val login: LoginOutcome = withTimeoutOrNull(timeout = config.loginTimeout) {
            link.login(
                serviceUrl = config.serviceUrl,
                request = LoginRequest(username = config.username, password = config.password),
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
        sessionId = result.session
        when (val join: JoinOutcome = link.join(login = result)) {
            is JoinOutcome.Joined -> Unit
            is JoinOutcome.NotPossible -> return Attempt.Stop(message = join.message)
            is JoinOutcome.Failed -> return Attempt.Retry(message = "The join of the room failed: ${join.message}")
        }
        // The service applies the attributes at the Hello: no speech plays before a hold of this time.
        holdActive = !audible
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
            // A new participant of the app has no attributes: they go before each Hello.
            sendAttributes()
            val outcome: RpcOutcome = link.call(
                method = RpcMethod.Hello,
                payload = Wire.hello(
                    hello = Hello(protocol = ROOM_PROTOCOL, session = sessionId, appVersion = appVersion),
                ),
            )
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
                    if (outcome.code == ServiceErrorCode.SESSION_ENDED) {
                        // A Hello for a call has no path to the end of the connection.
                        timeouts.trySend(Timeout.UserSession)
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
     * Shows the new load to the views, then takes the items of this load that came before the answer Welcome.
     * The state Connected shows no reason of the state before it.
     */
    private suspend fun enterLoad(welcome: Welcome) {
        returnWait?.cancel()
        returnWait = null
        if (welcome.load == shownLoad && currentLoad != null) {
            // A service that started again can give the number of the load before. The views must see a new load.
            currentLoad = null
            publish(state = mutableState.value.copy(connection = ConnectionState.Reconnecting, message = null))
            currentLoad = welcome.load
        }
        shownLoad = welcome.load
        publishConnected(welcome = welcome, message = connectedMessage)
        waitForLoadStart()
        if (serving != null) {
            applyMic()
        }
        val waiting: List<LinkEvent.TextItem> = pendingItems.toList()
        pendingItems.clear()
        // An item that is not of the new load is of no load that the app can get: it is dropped.
        waiting.forEach { onContent(event = it, hold = false) }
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

    /** The message of the state Connected. */
    private val connectedMessage: String?
        get() = if (speechNote) NO_SPEECH_TEXT else permissionNote

    private fun publishConnected(welcome: Welcome, message: String?) {
        publish(
            state = mutableState.value.copy(
                connection = ConnectionState.Connected,
                message = message,
                username = welcome.username,
            ),
        )
    }

    /** Handles the events of the room until the connection ends. */
    private suspend fun serve(): End = coroutineScope {
        // The service gets the changes of the hold in their order.
        val holds: Channel<Boolean> = Channel(capacity = QUEUE_MAX)
        val holder: Job = launch {
            for (active in holds) {
                if (!active) {
                    // The speech of the service plays only when the app gets the track `speech` again.
                    withTimeoutOrNull(timeout = SPEECH_TRACK_WAIT) { speechTrack.first { it } }
                }
                holdActive = active
                sendAttributes()
            }
        }
        val onHold: (Boolean) -> Unit = { active ->
            if (holds.trySend(active).isFailure) {
                log.warning(message = "The queue of the hold changes is full: a hold change is dropped")
            }
        }
        // Applies the settings and the gate at the start, then at each change. While the app can play no audio of
        // the service, the service drops its speech.
        val gateWatch: Job = launch {
            var start = true
            combine(gate.open, mutableState.map { it.voiceOn }) { open, on -> open && on }.distinctUntilChanged().collect { on ->
                applyMic()
                if (!on) {
                    onHold(true)
                } else if (!start) {
                    onHold(false)
                }
                start = false
            }
        }
        val speechWatch: Job = launch { watchSpeechTrack() }
        serving = this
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
            holdSink = null
            orderWait?.cancel()
            orderWait = null
            loadWait?.cancel()
            loadWait = null
            returnWait?.cancel()
            returnWait = null
            reconnectWait?.cancel()
            reconnectWait = null
            holder.cancel()
            gateWatch.cancel()
            speechWatch.cancel()
        }
    }

    /**
     * Reports a track `speech` that does not come while the app can play it: the SDK can wait without an end for
     * the answer of the server to its offer, and gives no event for it.
     */
    private suspend fun watchSpeechTrack() {
        combine(gate.open, mutableState, speechTrack) { open, state, playing ->
            open && state.voiceOn && state.connection == ConnectionState.Connected && !playing
        }.distinctUntilChanged().collectLatest { missing ->
            if (missing) {
                // The service publishes the track some time after the answer Welcome: the wait starts only then.
                do {
                    while (!link.hasServiceTrack()) {
                        clock.wait(duration = SPEECH_TRACK_CHECK_INTERVAL)
                    }
                    clock.wait(duration = SPEECH_TRACK_MISSING_WAIT)
                } while (!link.hasServiceTrack())
                timeouts.trySend(Timeout.SpeechTrack)
            } else if (speechNote) {
                speechNote = false
                if (mutableState.value.connection == ConnectionState.Connected) {
                    publish(state = mutableState.value.copy(message = connectedMessage))
                }
            }
        }
    }

    /** The first time, the app joins again. If the track does not come after that, the app only shows a note. */
    private fun onSpeechTrackMissing(): End? {
        if (speechTrack.value || !audible || mutableState.value.connection != ConnectionState.Connected) {
            return null
        }
        if (!speechRejoined) {
            speechRejoined = true
            return End.Lost(reason = "the audio of the service did not come")
        }
        log.warning(message = "The audio of the service did not come after a new join")
        speechNote = true
        publish(state = mutableState.value.copy(message = connectedMessage))
        return null
    }

    /** Sets the participant attributes of the app: the hold and the guard of the configuration. */
    private fun sendAttributes() {
        val config: AppConfig = configuration.load().config
        link.setAttributes(
            attributes = mapOf(
                AppAttribute.HOLD to holdActive.toString(),
                AppAttribute.GUARD_ENABLED to (config.guardEnabled?.toString() ?: ""),
            ),
        )
    }

    /** The guard of the configuration changed: the service uses it from the next utterance. */
    fun guardChanged() {
        if (isJoined()) {
            sendAttributes()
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
            is LinkEvent.TextItem -> onContent(event = event, hold = true)
            is LinkEvent.ServiceTrack -> {
                speechTrack.value = event.playing
                if (event.playing) {
                    speechRejoined = false
                }
                log.info(message = "The audio track of the service: playing=${event.playing}")
            }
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
        is Timeout.SpeechTrack -> onSpeechTrackMissing()
        is Timeout.UserSession -> End.Lost(reason = "the login is not valid any more")
        is Timeout.SdkReconnect ->
            if (sdkReconnecting) End.Lost(reason = "the reconnect of the SDK did not end") else null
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
            next.item?.let { item -> giveContent(item) }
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

    /** The missing items did not come in time: the app continues with the lowest `seq` that it has. */
    private fun acceptGap() {
        val first: Long = heldContent.keys.firstOrNull() ?: return
        log.warning(message = "Content items: seq $first came, seq $expectedSeq was expected")
        expectedSeq = first
        releaseContent()
    }

    /** Publish a connection state. [voiceOn] sets the voice in the same state; null keeps the rule below. */
    private fun publish(state: SessionState, voiceOn: Boolean? = null) {
        val before: SessionState = mutableState.value
        val idle: Boolean = state.connection == ConnectionState.Disconnected ||
            state.connection == ConnectionState.Failed || state.connection == ConnectionState.Replaced
        val wasActive: Boolean = before.connection == ConnectionState.Connecting ||
            before.connection == ConnectionState.Connected || before.connection == ConnectionState.Reconnecting
        if (idle && wasActive) {
            if (!endByUser) {
                mutableEnds.tryEmit(SessionEnd(message = state.message, voiceOn = before.voiceOn, callActive = before.callActive))
            }
            endByUser = false
        }
        // The microphone keeps the setting of the user. The voice shows its default without a connection, and each
        // Connect sets it off. A rejoin keeps both.
        mutableState.value = state.copy(
            micOn = before.micOn,
            voiceOn = voiceOn ?: (before.voiceOn || idle),
            callActive = !gate.open.value,
        )
        if (state.connection == ConnectionState.Connected || state.connection == ConnectionState.Reconnecting) {
            foreground.update(state = state.connection)
        }
        giveConnection(
            ConnectionChange(
                load = currentLoad ?: 0,
                connection = state.connection,
                message = state.message,
                username = state.username,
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
        const val ENDS_BUFFER: Int = 8
    }
}
