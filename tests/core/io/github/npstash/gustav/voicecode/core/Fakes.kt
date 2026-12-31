package io.github.npstash.gustav.voicecode.core

import io.github.npstash.gustav.voicecode.core.model.ConnectionState
import io.github.npstash.gustav.voicecode.core.model.LoginRequest
import io.github.npstash.gustav.voicecode.core.model.LoginResult
import io.github.npstash.gustav.voicecode.core.ports.AppAttribute
import io.github.npstash.gustav.voicecode.core.ports.AppExit
import io.github.npstash.gustav.voicecode.core.ports.AppLog
import io.github.npstash.gustav.voicecode.core.ports.AudioDevice
import io.github.npstash.gustav.voicecode.core.ports.AudioDeviceKind
import io.github.npstash.gustav.voicecode.core.ports.AudioDeviceList
import io.github.npstash.gustav.voicecode.core.ports.AudioDevices
import io.github.npstash.gustav.voicecode.core.ports.AudioInput
import io.github.npstash.gustav.voicecode.core.ports.Clock
import io.github.npstash.gustav.voicecode.core.ports.ConfigStore
import io.github.npstash.gustav.voicecode.core.ports.DeviceLock
import io.github.npstash.gustav.voicecode.core.ports.DisconnectAlert
import io.github.npstash.gustav.voicecode.core.ports.ForegroundControl
import io.github.npstash.gustav.voicecode.core.ports.JoinOutcome
import io.github.npstash.gustav.voicecode.core.ports.LinkEvent
import io.github.npstash.gustav.voicecode.core.ports.LocalText
import io.github.npstash.gustav.voicecode.core.ports.LoginOutcome
import io.github.npstash.gustav.voicecode.core.ports.NetworkWatch
import io.github.npstash.gustav.voicecode.core.ports.PermissionAnswer
import io.github.npstash.gustav.voicecode.core.ports.Permissions
import io.github.npstash.gustav.voicecode.core.ports.RpcMethod
import io.github.npstash.gustav.voicecode.core.ports.RpcOutcome
import io.github.npstash.gustav.voicecode.core.ports.ServiceLink
import io.github.npstash.gustav.voicecode.core.ports.SoundLevel
import io.github.npstash.gustav.voicecode.core.ports.SoundMeter
import io.github.npstash.gustav.voicecode.core.ports.UnlockResult
import io.github.npstash.gustav.voicecode.core.ports.VoiceGate
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.test.TestCoroutineScheduler
import kotlinx.coroutines.test.TestScope

const val DEFAULTS_JSON: String = """{"service_url": "", "username": "", "password": "",
    "login_timeout_s": 10, "rejoin_interval_s": 5, "chat_entries_max": 500, "background": "flames",
    "guard_enabled": "off", "voice_idle_timeout_min": 15, "voice_off_timeout_min": 15,
    "background_time_max_min": 60, "highlight_reach_letters": 8}"""

const val LOCAL_JSON: String =
    """{"service_url": "https://voice-code.example.org", "username": "tester", "password": "example-password"}"""

class RpcCall(val method: RpcMethod, val payload: String)

class FakeServiceLink : ServiceLink {
    private val eventQueue: Channel<LinkEvent> = Channel(capacity = Channel.UNLIMITED)
    override val events: Flow<LinkEvent> = eventQueue.receiveAsFlow()

    /** The names of the calls of the port, in their order. */
    val calls: MutableList<String> = mutableListOf()
    val rpcCalls: MutableList<RpcCall> = mutableListOf()
    val loginRequests: MutableList<LoginRequest> = mutableListOf()
    val muted: MutableList<Boolean> = mutableListOf()

    /** The participant attributes of each call of `setAttributes`, in their order. */
    val attributes: MutableList<Map<String, String>> = mutableListOf()

    /** The value of the hold in each call of `setAttributes`. */
    fun holds(): List<String?> = attributes.map { it[AppAttribute.HOLD] }

    /** False: a change of the voice gives no event of the track `speech`. */
    var reportsSpeechTrack: Boolean = true

    /** The answers of the next logins. An empty list gives a successful login. */
    val loginAnswers: ArrayDeque<LoginOutcome?> = ArrayDeque()
    var joinOutcome: JoinOutcome = JoinOutcome.Joined
    var audioOutcome: JoinOutcome = JoinOutcome.Joined

    /** The audio of the call is on. The call `stopAudio` is in the list only if it switched the audio off. */
    var audioOn: Boolean = false
    var rpcAnswer: (RpcCall) -> RpcOutcome? = { null }

    /** The load of the last answer Welcome. Each Welcome has the next number. */
    var load: Int = 0

    /** The time that the service needs for the answer to a Hello. */
    var helloTime: Duration = Duration.ZERO

    val loginResult: LoginResult = LoginResult(
        url = "wss://livekit.example.org",
        room = "voice_code.tester",
        identity = "tester",
        token = "example-token",
        session = "example-session",
        expiresInS = 60,
    )

    fun emit(event: LinkEvent) {
        eventQueue.trySend(event)
    }

    fun content(json: String) {
        emit(event = LinkEvent.TextItem(text = json))
    }

    fun count(call: String): Int = calls.count { it == call }

    fun rpc(method: RpcMethod): List<String> = rpcCalls.filter { it.method == method }.map { it.payload }

    override suspend fun login(serviceUrl: String, request: LoginRequest, timeout: Duration): LoginOutcome {
        calls += "login"
        loginRequests += request
        if (loginAnswers.isEmpty()) {
            return LoginOutcome.Success(result = loginResult.copy(session = "session-${loginRequests.size}"))
        }
        // A null answer is a service that never answers.
        return loginAnswers.removeFirst() ?: awaitCancellation()
    }

    override suspend fun join(login: LoginResult): JoinOutcome {
        calls += "join"
        // As the room link: a new room gives the track `speech` while the voice is on.
        if (joinOutcome is JoinOutcome.Joined && voiceOn && reportsSpeechTrack) {
            emit(event = LinkEvent.ServiceTrack(playing = true))
        }
        return joinOutcome
    }

    override suspend fun startAudio(): JoinOutcome {
        calls += "startAudio"
        if (audioOutcome is JoinOutcome.Joined) {
            audioOn = true
        }
        return audioOutcome
    }

    /** Called at each change of the voice. */
    var onVoice: (Boolean) -> Unit = {}

    /** The setting of the voice that the session gave last. */
    var voiceOn: Boolean = true

    override fun setVoice(on: Boolean) {
        calls += "voice:$on"
        voiceOn = on
        onVoice(on)
        // As the room link: the track `speech` follows the voice, unless a test gives the event itself.
        if (reportsSpeechTrack) {
            emit(event = LinkEvent.ServiceTrack(playing = on))
        }
    }

    /** True: the room gives no answer to a leave. */
    var leaveHangs: Boolean = false

    /** The service has the track `speech` in the room. */
    var serviceTrack: Boolean = true

    override fun hasServiceTrack(): Boolean = serviceTrack

    override suspend fun leave() {
        calls += "leave"
        if (leaveHangs) {
            awaitCancellation()
        }
    }

    override suspend fun stopAudio() {
        if (audioOn) {
            calls += "stopAudio"
        }
        audioOn = false
    }

    override suspend fun setMicrophoneMuted(muted: Boolean) {
        calls += "mute:$muted"
        this.muted += muted
    }

    override fun setAttributes(attributes: Map<String, String>) {
        calls += "attributes"
        this.attributes += attributes
    }

    override suspend fun call(method: RpcMethod, payload: String): RpcOutcome {
        calls += "call:${method.wireName}"
        val call = RpcCall(method = method, payload = payload)
        rpcCalls += call
        val answer: RpcOutcome? = rpcAnswer(call)
        if (answer != null) {
            return answer
        }
        if (method == RpcMethod.Hello) {
            delay(duration = helloTime)
            load += 1
            return RpcOutcome.Answer(
                payload = """{"protocol": 1, "conversation": "livekit/tester", "username": "tester",
                    "load": $load, "later_field": 1}""",
            )
        }
        return RpcOutcome.Answer(payload = """{"request": null}""")
    }
}

class FakeAudioDevices : AudioDevices {
    private val mutableList: MutableStateFlow<AudioDeviceList> =
        MutableStateFlow(AudioDeviceList(active = false, devices = emptyList(), selectedId = null))
    override val list: StateFlow<AudioDeviceList> = mutableList

    override val offered: MutableStateFlow<List<AudioDevice>> = MutableStateFlow(emptyList())
    override val hangUps: MutableSharedFlow<Unit> = MutableSharedFlow(extraBufferCapacity = 1)
    override val callStarts: MutableSharedFlow<Unit> = MutableSharedFlow(extraBufferCapacity = 1)
    var off: Set<String> = emptySet()

    override fun setDisabled(deviceIds: Set<String>) {
        off = deviceIds
    }

    override fun selectInput(input: AudioInput) {
        mutableList.value = mutableList.value.copy(input = input)
    }

    /** The selections of the logic: a device ID, or `automatic`. */
    val selections: MutableList<String> = mutableListOf()

    fun set(devices: List<AudioDevice>, selectedId: String?, waitingId: String? = null) {
        mutableList.value = AudioDeviceList(
            active = true,
            devices = devices,
            selectedId = selectedId,
            waitingId = waitingId,
            chosenId = mutableList.value.chosenId?.takeIf { chosen -> devices.any { it.id == chosen } },
        )
    }

    override fun select(deviceId: String) {
        selections += deviceId
        mutableList.value = mutableList.value.copy(selectedId = deviceId, chosenId = deviceId)
    }

    override fun selectAutomatic() {
        selections += "automatic"
        mutableList.value = mutableList.value.copy(chosenId = null)
    }

    /** The audio goes off. The choice stays. */
    fun off() {
        mutableList.value =
            AudioDeviceList(active = false, devices = emptyList(), selectedId = null, chosenId = mutableList.value.chosenId)
    }

    companion object {
        val speaker: AudioDevice = AudioDevice(id = "speaker", name = "Speaker", kind = AudioDeviceKind.Speaker)
        val earpiece: AudioDevice = AudioDevice(id = "earpiece", name = "Earpiece", kind = AudioDeviceKind.Earpiece)
        val aid: AudioDevice = AudioDevice(id = "aid", name = "Aid", kind = AudioDeviceKind.HearingAid)
        val wired: AudioDevice = AudioDevice(id = "wired", name = "Wired headset", kind = AudioDeviceKind.Wired)
        val headset: AudioDevice = AudioDevice(id = "bt", name = "Car", kind = AudioDeviceKind.Bluetooth)
    }
}

class FakeNetwork : NetworkWatch {
    private val mutableChanges: MutableSharedFlow<Unit> = MutableSharedFlow(extraBufferCapacity = 1)
    override val changes: Flow<Unit> = mutableChanges

    /** The network of the phone returns or changes. */
    fun change() {
        mutableChanges.tryEmit(Unit)
    }
}

class FakeSoundMeter : SoundMeter {
    override fun microphone(): List<Float> = List(size = SoundLevel.BANDS) { 0.1f }

    override fun service(): Float = 0.9f

    /** The test gives each start of the sound of the service with its time. */
    val starts: MutableSharedFlow<Duration> = MutableSharedFlow(extraBufferCapacity = 16)

    override val serviceSoundStarts: Flow<Duration> = starts
}

class FakeGate : VoiceGate {
    override val open: MutableStateFlow<Boolean> = MutableStateFlow(true)
}

class FakeConfigStore(var defaults: String = DEFAULTS_JSON, var local: String? = LOCAL_JSON) : ConfigStore {
    var writes: Int = 0

    /** The reason for which the local file cannot be read, or cannot be written. */
    var readFailure: String? = null
    var writeFailure: String? = null

    override fun readDefaults(): String = defaults

    /** The stored list of the audio devices. */
    var devices: String? = null

    override fun readDevices(): String? = devices

    override fun writeDevices(text: String): String? {
        writeFailure?.let { return it }
        devices = text
        return null
    }

    override fun readLocal(): LocalText {
        readFailure?.let { return LocalText.NotReadable(reason = it) }
        return local?.let { LocalText.Present(text = it) } ?: LocalText.Absent
    }

    override fun writeLocal(text: String): String? {
        writeFailure?.let { return it }
        writes += 1
        local = text
        return null
    }
}

class FakeForeground : ForegroundControl {
    /** The calls of the port, in their order. */
    val calls: MutableList<String> = mutableListOf()
    val running: Boolean
        get() = calls.lastIndexOf("start") > calls.lastIndexOf("stop")

    /** False: the system refuses the start. */
    var startWorks: Boolean = true

    override fun start(state: ConnectionState): Boolean {
        if (startWorks) {
            calls += "start"
        }
        return startWorks
    }

    override fun update(state: ConnectionState) {
        calls += "update:$state"
    }

    override fun setIdle(idle: Boolean) {
        calls += "idle:$idle"
    }

    override fun stop() {
        calls += "stop"
    }
}

class FakePermissions : Permissions {
    var answer: PermissionAnswer = PermissionAnswer(recordAudio = true, notifications = true, bluetooth = true)

    var requests: Int = 0

    override suspend fun request(): PermissionAnswer {
        requests += 1
        return answer
    }
}

/** The clock of the test scheduler. */
class TestClock(private val scheduler: TestCoroutineScheduler) : Clock {
    override fun elapsed(): Duration = scheduler.currentTime.milliseconds

    override suspend fun wait(duration: Duration) {
        delay(duration = duration)
    }
}

class ListLog : AppLog {
    val warnings: MutableList<String> = mutableListOf()
    val infos: MutableList<String> = mutableListOf()
    val debugs: MutableList<String> = mutableListOf()

    override fun debug(message: String) {
        debugs += message
    }

    override fun info(message: String) {
        infos += message
    }

    override fun warning(message: String) {
        warnings += message
    }
}

/** A lock of the phone. Without a lock it asks for nothing. Each request takes the next result, else success. */
class FakeDeviceLock : DeviceLock {
    var set: Boolean = false
    val results: ArrayDeque<UnlockResult> = ArrayDeque()
    var requests: Int = 0

    override fun isSet(): Boolean = set

    /** If set, the prompt stays open until the test gives its result. */
    var open: CompletableDeferred<UnlockResult>? = null

    override suspend fun unlock(): UnlockResult {
        requests += 1
        open?.let { prompt: CompletableDeferred<UnlockResult> -> return prompt.await() }
        return results.removeFirstOrNull() ?: UnlockResult.Unlocked
    }
}

class FakeDisconnectAlert : DisconnectAlert {
    /** "sound", or "notification:" with the reason, in their order. */
    val calls: MutableList<String> = mutableListOf()

    override fun playSound() {
        calls += "sound"
    }

    override fun showNotification(reason: String) {
        calls += "notification:$reason"
    }
}

class FakeAppExit : AppExit {
    var closes: Int = 0

    override fun close() {
        closes += 1
    }

    var quits: Int = 0

    override fun quit() {
        quits += 1
    }
}

/** The logic of the app with a fake of each port. It runs in the background scope of the test. */
class TestApp(scope: TestScope) {
    val link: FakeServiceLink = FakeServiceLink()
    val audioDevices: FakeAudioDevices = FakeAudioDevices()
    val gate: FakeGate = FakeGate()
    val network: FakeNetwork = FakeNetwork()
    val configStore: FakeConfigStore = FakeConfigStore()
    val foreground: FakeForeground = FakeForeground()
    val permissions: FakePermissions = FakePermissions()
    val log: ListLog = ListLog()
    val clock: TestClock = TestClock(scheduler = scope.testScheduler)
    val lock: FakeDeviceLock = FakeDeviceLock()
    val alert: FakeDisconnectAlert = FakeDisconnectAlert()
    val exit: FakeAppExit = FakeAppExit()
    val soundMeter: FakeSoundMeter = FakeSoundMeter()
    val core: AppCore by lazy {
        AppCore(
            ports = CorePorts(
                serviceLink = link,
                audioDevices = audioDevices,
                voiceGate = gate,
                networkWatch = network,
                configStore = configStore,
                foregroundControl = foreground,
                permissions = permissions,
                clock = clock,
                log = log,
                soundMeter = soundMeter,
                deviceLock = lock,
                disconnectAlert = alert,
                appExit = exit,
            ),
            scope = scope.backgroundScope,
            appVersion = "0.0.0-test",
        ).also { it.access.setVisible(visible = true) }
    }
}
