package io.github.npstash.gustaw.voicecode.transport

import io.github.npstash.gustaw.voicecode.core.ports.AudioDevice
import io.github.npstash.gustaw.voicecode.core.ports.AudioDeviceKind
import io.github.npstash.gustaw.voicecode.core.ports.AudioDeviceList
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds

/**
 * The maximum wait for the voice link of a Bluetooth device after the app asked for it, until the route shows the
 * device. The wait starts again one time when the system reports the link as open.
 */
internal val LINK_OPEN_WAIT: Duration = 5.seconds

/** The maximum wait for the end of an earlier voice link before the app asks for the link again. */
internal val LINK_CLOSE_WAIT: Duration = 3.seconds

/**
 * The settle time: the time in which an end of a voice link is not an action of the user. Also the maximum time
 * between the end of a voice link and the start of a call in which the call is the cause of the end.
 */
internal val CALL_WINDOW: Duration = 3.seconds

/** The wait before each new try to open a voice link that did not open at the start of the audio. */
internal val START_RESTORE_WAITS: List<Duration> = listOf(1.seconds)

/** The wait before each new try to open the voice link after a call, and after a time without a room. */
internal val CALL_RESTORE_WAITS: List<Duration> = listOf(1.seconds, 3.seconds, 6.seconds)

/**
 * The time that the reports must show a recording of another app, or none, before the call machine takes it.
 * The report of Android of the recordings and the report of the recorder of the app come in each order, some
 * time after a start or a stop of the recorder of the app.
 */
internal val OTHER_RECORDING_WAIT: Duration = 500.milliseconds

/** The maximum time without a room in which the audio of the call stays on. */
internal val AUDIO_KEEP_MAX: Duration = 60.seconds

/** The new tries that a voice link gets if it does not open. No try follows the last one. */
internal enum class Tries(val waits: List<Duration>) {
    /** The user asked, or the device showed up late: no new try. */
    None(waits = emptyList()),
    Start(waits = START_RESTORE_WAITS),
    Call(waits = CALL_RESTORE_WAITS),
}

/** The audio mode of the system, as Android reports it. */
internal enum class SystemMode {
    Normal,
    Ringtone,
    InCall,
    InCommunication,
    CallScreening,
    Other,
}

/** A change of the audio focus of the app, as Android reports it. */
internal enum class FocusChange {
    Gain,

    /** A loss with no end: no event tells when the other app is done. */
    Loss,
    LossForATime,

    /** A loss for a time in which the app can play with less volume, e.g. for a notification. */
    LossWithDuck,
    Other,
}

/** The state of a voice link, as Android reports it. */
internal enum class LinkReport {
    Open,
    Opening,
    Closed,
    Error,
    Other,
}

/** The audio focus of the app. */
internal enum class Focus {
    Held,
    LostForATime,

    /** Another app took the focus with no end. The app is not in the focus order. */
    Lost,
}

private val PHONE_MODES: Set<SystemMode> = setOf(SystemMode.Ringtone, SystemMode.InCall, SystemMode.CallScreening)

/** The automatic order of the devices. */
private val AUTOMATIC_ORDER: List<AudioDeviceKind> =
    listOf(
        AudioDeviceKind.Bluetooth,
        AudioDeviceKind.HearingAid,
        AudioDeviceKind.Wired,
        AudioDeviceKind.Speaker,
        AudioDeviceKind.Earpiece,
    )

internal enum class TimerKind {
    /** The audio stays on without a room. */
    Keep,

    /** The app waits for the voice link that it asked for. */
    LinkOpen,

    /** The app waits for the end of the earlier voice link before it asks again. */
    LinkClose,

    /** The app waits before the next try to open the voice link. */
    Retry,

    /** An end of a voice link is not an action of the user. */
    Settle,

    /** A call that starts now is the cause of the end of the voice link. */
    Recent,

    /** The reports of the recordings changed: the change counts if it stays. */
    OtherRecording,
}

/** One timer. The number tells a timer from each earlier timer of its kind. */
internal data class AudioTimer(val kind: TimerKind, val id: Int)

/** The life of the audio of the call: the audio mode, the device switch and the voice link. */
internal sealed interface Life {
    data object Off : Life

    /** The audio is on for a room. */
    data object On : Life

    /** The app left the room and joins again: the audio stays on for a limited time. */
    data class Kept(val timer: Int) : Life

    /** The user switched the voice off: no audio mode, no device switch and no voice link. The app sees only the calls. */
    data object Paused : Life
}

/**
 * A call of the system. It has three sources: a phone call has the audio mode, another app took the audio focus
 * for a time, or another app records for voice communication. A loss of the focus with no end is no call.
 */
internal data class Call(
    val mode: SystemMode = SystemMode.Normal,
    val focus: Focus = Focus.Held,
    /** The number of recordings for voice communication on the phone. Android does not tell whose they are. */
    val voiceRecordings: Int = 0,
    /** The number of the recorders of the app that run, as the recorders themselves report it. */
    val ownRecordings: Int = 0,
    /** The number of the recorders of the app whose room ended while they ran, and whose stop did not come yet. */
    val ownStopping: Int = 0,
    /** The machine got the number of the recordings after the start of the audio. Before it, the gate is closed. */
    val recordingsRead: Boolean = true,
    /** The timer of the time in which the reports do not agree with `otherRecords`, or null. */
    val otherSince: Int? = null,
    /** Another app records: the reports showed it for the whole wait, and did not show its end for the whole wait. */
    val otherRecords: Boolean = false,
) {
    val phone: Boolean
        get() = mode in PHONE_MODES

    /** The reports show a recording that is not the one of the app. */
    val otherShows: Boolean
        get() = voiceRecordings > ownRecordings

    val active: Boolean
        get() = phone || focus == Focus.LostForATime || otherRecords
}

/** The settle time. `tries`: the new tries of a link that was up and ends in this time. */
internal data class Settle(val timer: Int, val tries: Tries)

/** The voice link of the Bluetooth device that the call of the app wants. */
internal sealed interface Link {
    /** The wanted device is no Bluetooth device. */
    data object None : Link

    /**
     * The app asked for the link. `done` is the number of new tries before this one, of the maximum of `tries`.
     * `extended`: the system reported the link as open, and the wait for the route started again.
     */
    data class Opening(
        val device: String,
        val timer: Int,
        val done: Int = 0,
        val tries: Tries = Tries.None,
        val extended: Boolean = false,
    ) : Link

    /** The app asks for the link as soon as the earlier link is closed. `done` and `tries` are those of this ask. */
    data class Closing(val device: String, val timer: Int, val done: Int = 0, val tries: Tries = Tries.None) : Link

    data class Up(val device: String) : Link

    /** The link did not open or closed, and a new try follows. `done` is the number of new tries until now. */
    data class Retrying(val device: String, val timer: Int, val done: Int, val tries: Tries) : Link

    /** The link ended while the app has no room. The app asks for it again when the next room starts the audio. */
    data class Parked(val device: String) : Link

    /**
     * The app leaves the device alone until the user asks.
     * `recent` is the timer of the time in which a call that starts is the cause of the end of the link.
     */
    data class Released(val device: String, val recent: Int?) : Link

    /** A call of the system has the audio. `restore`: the app uses the device again after the call. */
    data class Suspended(val device: String, val restore: Boolean) : Link
}

internal val Link.device: String?
    get() = when (this) {
        is Link.None -> null
        is Link.Opening -> device
        is Link.Closing -> device
        is Link.Up -> device
        is Link.Retrying -> device
        is Link.Parked -> device
        is Link.Released -> device
        is Link.Suspended -> device
    }

/** The three machines and the facts that they share. */
internal data class AudioState(
    val life: Life = Life.Off,
    val call: Call = Call(),
    val link: Link = Link.None,
    /** The number of the last start of the audio. An event of the system has the number of its start. */
    val audio: Int = 0,
    val devices: List<AudioDevice> = emptyList(),
    /** The device that the device switch reported as selected. */
    val switchSelected: String? = null,
    /** The selections that the device switch did not report yet, in their order. */
    val pending: List<String> = emptyList(),
    /**
     * The device that the user selected, or null with the automatic order. In the settle time, the device can be
     * missing in the list: the device switch finds a Bluetooth device some time after its start.
     */
    val choice: String? = null,
    /** The kind of the device that the system uses for the call, or null if it is not known. */
    val route: AudioDeviceKind? = null,
    /** The system reported a voice link as open or opening, and did not report its end yet. */
    val linkBusy: Boolean = false,
    /** The settle time, or null. */
    val settle: Settle? = null,
    val nextTimer: Int = 1,
)

internal sealed interface AudioEvent {
    /** The session starts the audio for a room. */
    data object Start : AudioEvent

    /** The app left the room and joins again. */
    data object RoomLeft : AudioEvent

    /** The user switched the voice off. The choice of the device stays. */
    data object Pause : AudioEvent

    /** The connection ended for good. */
    data object Stop : AudioEvent

    /** An event of the system. `audio` is the number of the start of the audio whose listener gave it. */
    sealed interface System : AudioEvent {
        val audio: Int
    }

    /** The device switch has these devices, and this one selected. */
    data class Devices(override val audio: Int, val devices: List<AudioDevice>, val selectedId: String?) : System

    /** The system uses a device of this kind for the call now. */
    data class Route(override val audio: Int, val kind: AudioDeviceKind?) : System

    /** The system reports the state of a voice link. */
    data class LinkState(override val audio: Int, val report: LinkReport) : System

    /** The system has this audio mode now. */
    data class Mode(override val audio: Int, val mode: SystemMode) : System

    /** The audio focus of the app changed. */
    data class FocusChanged(override val audio: Int, val change: FocusChange) : System

    /** The phone has this number of recordings for voice communication now, of all apps. */
    data class Recordings(override val audio: Int, val voice: Int) : System

    /** A recorder of the app started or stopped, or its room ended: this number of recorders of the app runs. */
    data class OwnRecordings(override val audio: Int, val running: Int, val stopping: Int = 0) : System

    /** The user selects a device, or the automatic order with null. */
    data class Choose(val deviceId: String?) : AudioEvent

    data class TimerEnded(val timer: AudioTimer) : AudioEvent
}

internal sealed interface AudioEffect {
    /** Start the device switch and the listeners of the system. They give their events with this number. */
    data class SwitchOn(val audio: Int) : AudioEffect

    /** Start only the listeners that show a call. They give their events with this number. */
    data class Watch(val audio: Int) : AudioEffect

    /** Stop the device switch and each listener. */
    data object SwitchOff : AudioEffect

    /** Play silence for voice communication, or stop it: Android then leaves the audio mode to the app. */
    data class KeepMode(val on: Boolean) : AudioEffect

    /** Select the device in the device switch. */
    data class Select(val deviceId: String) : AudioEffect

    data class StartTimer(val timer: AudioTimer, val duration: Duration) : AudioEffect

    data class CancelTimer(val timer: AudioTimer) : AudioEffect

    data class Show(val view: AudioView) : AudioEffect

    data class Log(val warning: Boolean, val message: String) : AudioEffect
}

/** What the app shows and uses. It is made from the state only. */
internal data class AudioView(
    val list: AudioDeviceList,
    /** The audio of the microphone can go out: no call of the system has the audio. */
    val gateOpen: Boolean,
)

/** The rows of the transition table. Each transition gives the rows that it used. */
internal enum class Row(val text: String) {
    A1("Off, Start: On; switch on; the settle time starts; the gate is closed until the first reading of the recordings"),
    A2("On, RoomLeft: Kept; the timer Keep starts"),
    A3("Kept, Start: On"),
    A4("Kept, timer Keep ended: Off; switch off"),
    A5("On, Kept or Paused, Stop: Off; switch off"),
    A6("Start in On, RoomLeft in Off, Kept or Paused, Pause in Paused, Stop in Off: ignored"),
    A7("Off, On or Kept, Pause: Paused; switch off; the choice stays; the listeners of the calls start"),
    A8("Paused, Start: as A1; the choice stays"),
    C1("No call, a source of a call starts: the call is active"),
    C2("Call, a source ends or starts and one is active: the call stays active"),
    C3("Call, the last source ends: no call"),
    C4("A report that changes no fact of the call: ignored"),
    C5("No call, a report that starts no source: only the fact"),
    C6("The reports of the recordings do not agree with the source any more: the timer OtherRecording starts"),
    C7("The reports of the recordings agree with the source again: the timer is cancelled"),
    C8("The first reading of the recordings after the start shows another app: the source starts at once"),
    F1("Devices: the devices, the selection of the switch and the choice"),
    F2("Route: the kind of the device of the system"),
    F3("Choose: the choice of the user"),
    F4("A report of a closed voice link: a Bluetooth route is not known any more"),
    F5("A report of an open or opening voice link: a link is busy until the report of its end"),
    W1("The timer Settle ended: the settle time is over; a choice that is not in the list ends"),
    L1("Each link state, the wanted device is no Bluetooth device: None"),
    L2("A new wanted Bluetooth device, no call, the route shows it: Up"),
    L3("A new wanted Bluetooth device, no call: Opening"),
    L4("A new wanted Bluetooth device, call: Suspended with restore"),
    L5("A choice of a Bluetooth device after another device, an earlier link is busy: Closing"),
    L10("Opening, Route Bluetooth: Up"),
    L11("Opening, LinkClosed in the settle time: ignored"),
    L12("Opening, LinkClosed or timer LinkOpen ended, no try left: Released"),
    L13("Opening, LinkClosed or timer LinkOpen ended, a try is left: Retrying"),
    L16("Opening, LinkClosed or timer LinkOpen ended, no try left, no room: Parked"),
    L15("Opening, a call starts: Suspended with restore"),
    L17("Opening, the first report of an open link: the timer LinkOpen starts again"),
    L20("Up, the link ends in the settle time: Retrying"),
    L24("Up, the link ends without a room: Parked"),
    L21("Up, the link ends: Released; the timer Recent starts"),
    L23("Up, a call starts: Suspended with restore"),
    L30("Retrying, timer Retry ended: Opening"),
    L31("Retrying, Route Bluetooth: Up"),
    L32("Retrying, Choose of the device: Opening with no more try; the settle time starts"),
    L34("Retrying, a call starts: Suspended with restore"),
    L35("Retrying, timer Retry ended, an earlier link is busy: Closing"),
    L36("Retrying or Released, Choose of the device, an earlier link is busy: Closing with no more try"),
    L40("Released, Choose of the device: Opening with no more try; the settle time starts"),
    L41("Released, Route Bluetooth: Up"),
    L42("Released, a call starts: Suspended; restore only in the time of the timer Recent"),
    L43("Released, timer Recent ended: a later call is not the cause"),
    L50("Suspended with restore, the call ends, the route shows Bluetooth: Up; the settle time starts"),
    L51("Suspended with restore, the call ends: Retrying"),
    L52("Suspended without restore, the call ends: Released"),
    L53("Suspended without restore, Choose of the device: restore"),
    L55("Suspended with restore, the call ends without a room, the route shows no Bluetooth: Parked"),
    L60("Parked, Start: Retrying"),
    L61("Parked, Route Bluetooth: Up"),
    L63("Parked, a call starts: Suspended with restore"),
    L70("Closing, LinkClosed or timer LinkClose ended: Opening; the settle time starts"),
    L71("Closing, Route Bluetooth: Up"),
    L72("Closing, Choose of the device: no more try after this one"),
    L74("Closing, a call starts: Suspended with restore"),
    LI("An event that the link state does not handle: ignored"),
    X1("Off, an event of the system or of the user; Paused, a choice or a report that shows no call: ignored"),
    X2("An event of the system of an earlier start of the audio: ignored"),
    X3("A timer that the state does not have: ignored"),
    X4("Choose of a device that is not in the list: ignored"),
    X5("A report of the system that tells nothing to the machine: ignored"),
}

internal class Step(val state: AudioState, val effects: List<AudioEffect>, val rows: List<Row>)

private fun wanted(state: AudioState): AudioDevice? = state.devices.firstOrNull { it.id == state.choice }
    ?: AUTOMATIC_ORDER.firstNotNullOfOrNull { kind -> state.devices.firstOrNull { it.kind == kind } }

/** The next device of the automatic order after the Bluetooth devices. */
private fun fallback(state: AudioState): AudioDevice? = AUTOMATIC_ORDER
    .filter { it != AudioDeviceKind.Bluetooth }
    .firstNotNullOfOrNull { kind -> state.devices.firstOrNull { it.kind == kind } }

/** The device that the device switch has after the last selection. */
private fun current(state: AudioState): String? = state.pending.lastOrNull() ?: state.switchSelected

/** The device that the device switch must have, or null if the app sends no selection now. */
internal fun target(state: AudioState): String? {
    if (state.life is Life.Off || state.life is Life.Paused || state.call.active) {
        return null
    }
    return when (val link: Link = state.link) {
        is Link.None -> wanted(state = state)?.id
        is Link.Opening -> link.device
        is Link.Up -> link.device
        is Link.Closing, is Link.Retrying, is Link.Released -> fallback(state = state)?.id
        is Link.Parked, is Link.Suspended -> null
    }
}

/** The timers that run in this state. Each kind has a maximum of one timer. */
internal fun timers(state: AudioState): Map<AudioTimer, Duration> = buildMap {
    (state.life as? Life.Kept)?.let { put(AudioTimer(kind = TimerKind.Keep, id = it.timer), AUDIO_KEEP_MAX) }
    when (val link: Link = state.link) {
        is Link.Opening -> put(AudioTimer(kind = TimerKind.LinkOpen, id = link.timer), LINK_OPEN_WAIT)
        is Link.Closing -> put(AudioTimer(kind = TimerKind.LinkClose, id = link.timer), LINK_CLOSE_WAIT)
        is Link.Retrying -> put(AudioTimer(kind = TimerKind.Retry, id = link.timer), link.tries.waits[link.done])
        is Link.Released -> link.recent?.let { put(AudioTimer(kind = TimerKind.Recent, id = it), CALL_WINDOW) }
        is Link.None, is Link.Up, is Link.Parked, is Link.Suspended -> Unit
    }
    state.settle?.let { put(AudioTimer(kind = TimerKind.Settle, id = it.timer), CALL_WINDOW) }
    state.call.otherSince?.let { put(AudioTimer(kind = TimerKind.OtherRecording, id = it), OTHER_RECORDING_WAIT) }
}

/** True while the app plays silence, so that Android leaves the audio mode to it: the audio is on without a room. */
internal fun keepsMode(state: AudioState): Boolean = state.life is Life.Kept

/** The list of the devices for the views, and the voice gate. */
internal fun view(state: AudioState): AudioView {
    if (state.life is Life.Off) {
        return AudioView(list = AudioDeviceList(active = false, devices = emptyList(), selectedId = null), gateOpen = true)
    }
    val gateOpen: Boolean = !state.call.active && state.call.recordingsRead
    if (state.life is Life.Paused) {
        return AudioView(
            list = AudioDeviceList(active = false, devices = emptyList(), selectedId = null, chosenId = state.choice),
            gateOpen = gateOpen,
        )
    }
    val link: Link = state.link
    val real: AudioDevice? = state.devices.firstOrNull { it.kind == state.route }
    val selectedId: String? = when {
        link is Link.Up -> link.device
        real != null && real.kind != AudioDeviceKind.Bluetooth -> real.id
        link is Link.Suspended && real != null -> link.device
        link !is Link.None -> fallback(state = state)?.id
        else -> wanted(state = state)?.id
    }
    val waiting: Boolean = link is Link.Released || link is Link.Retrying || link is Link.Closing ||
        (link is Link.Suspended && !link.restore)
    return AudioView(
        list = AudioDeviceList(
            active = true,
            devices = state.devices,
            selectedId = selectedId,
            waitingId = if (waiting) link.device else null,
            chosenId = state.choice,
        ),
        gateOpen = gateOpen,
    )
}

/** The work of one transition: the new state, the rows of the table and the lines of the log. */
private class Transition(var state: AudioState) {
    val first: MutableList<AudioEffect> = mutableListOf()
    val rows: MutableList<Row> = mutableListOf()
    var switchOff: Boolean = false
    var watch: Boolean = false

    fun row(row: Row) {
        rows += row
    }

    fun info(message: String) {
        first += AudioEffect.Log(warning = false, message = message)
    }

    fun warning(message: String) {
        first += AudioEffect.Log(warning = true, message = message)
    }

    fun newTimer(): Int {
        val id: Int = state.nextTimer
        state = state.copy(nextTimer = id + 1)
        return id
    }

    fun link(link: Link) {
        state = state.copy(link = link)
    }

    /** From now, for a limited time, an end of a voice link is not an action of the user. */
    fun settle(tries: Tries = Tries.Start) {
        val id: Int = newTimer()
        state = state.copy(settle = Settle(timer = id, tries = tries))
    }

    /** The audio switches on. The facts of the system start again; the choice of the user stays after a pause. */
    private fun switchOn(row: Row) {
        row(row)
        state = AudioState(
            life = Life.On,
            audio = state.audio + 1,
            nextTimer = state.nextTimer,
            call = Call(recordingsRead = false),
            choice = state.choice,
        )
        settle()
        info(message = "The audio of the call is on")
        first += AudioEffect.SwitchOn(audio = state.audio)
    }

    private fun pause() {
        row(Row.A7)
        switchOff = state.life !is Life.Off
        watch = true
        state = AudioState(
            life = Life.Paused,
            audio = state.audio + 1,
            nextTimer = state.nextTimer,
            call = Call(recordingsRead = false),
            choice = state.choice,
        )
        info(message = "The voice is off: the app uses no audio device")
    }

    fun off(row: Row) {
        row(row)
        state = AudioState(audio = state.audio, nextTimer = state.nextTimer)
        switchOff = true
        info(message = "The audio of the call is off")
    }

    fun handle(event: AudioEvent) {
        when (event) {
            is AudioEvent.Start -> when (state.life) {
                is Life.Off -> switchOn(row = Row.A1)
                is Life.Paused -> {
                    first += AudioEffect.SwitchOff
                    switchOn(row = Row.A8)
                }
                is Life.On -> row(Row.A6)
                is Life.Kept -> {
                    row(Row.A3)
                    state = state.copy(life = Life.On)
                    (state.link as? Link.Parked)?.let { link ->
                        row(Row.L60)
                        retry(
                            device = link.device,
                            done = 0,
                            tries = Tries.Call,
                            reason = "The voice link of the Bluetooth device closed while the app had no room",
                        )
                    }
                }
            }
            is AudioEvent.RoomLeft -> if (state.life is Life.On) {
                row(Row.A2)
                val id: Int = newTimer()
                state = state.copy(life = Life.Kept(timer = id))
            } else {
                row(Row.A6)
            }
            is AudioEvent.Pause -> if (state.life is Life.Paused) row(Row.A6) else pause()
            is AudioEvent.Stop -> if (state.life is Life.Off) row(Row.A6) else off(row = Row.A5)
            is AudioEvent.TimerEnded -> onTimer(timer = event.timer)
            is AudioEvent.System -> when {
                state.life is Life.Off -> row(Row.X1)
                event.audio != state.audio -> row(Row.X2)
                state.life is Life.Paused && !showsACall(event = event) -> row(Row.X1)
                else -> onSystem(event = event)
            }
            is AudioEvent.Choose -> if (state.life is Life.Off || state.life is Life.Paused) row(Row.X1) else choose(deviceId = event.deviceId)
        }
    }

    /** The reports that the app uses while the voice is off. */
    private fun showsACall(event: AudioEvent.System): Boolean = when (event) {
        is AudioEvent.Mode, is AudioEvent.Recordings, is AudioEvent.OwnRecordings -> true
        is AudioEvent.Devices, is AudioEvent.Route, is AudioEvent.LinkState, is AudioEvent.FocusChanged -> false
    }

    private fun onTimer(timer: AudioTimer) {
        val life: Life = state.life
        val link: Link = state.link
        when (timer.kind) {
            TimerKind.Keep -> if (life is Life.Kept && life.timer == timer.id) {
                warning(message = "No connection for ${AUDIO_KEEP_MAX.inWholeSeconds} s: the audio of the call goes off")
                off(row = Row.A4)
            } else {
                row(Row.X3)
            }
            TimerKind.Settle -> if (state.settle?.timer == timer.id) {
                row(Row.W1)
                val choice: String? = state.choice?.takeIf { choice -> state.devices.any { it.id == choice } }
                state = state.copy(settle = null, choice = choice)
            } else {
                row(Row.X3)
            }
            TimerKind.OtherRecording -> if (state.call.otherSince == timer.id) {
                onCall(call = state.call.copy(otherSince = null, otherRecords = state.call.otherShows))
            } else {
                row(Row.X3)
            }
            TimerKind.Recent -> if (link is Link.Released && link.recent == timer.id) {
                row(Row.L43)
                link(link = link.copy(recent = null))
            } else {
                row(Row.X3)
            }
            TimerKind.LinkOpen -> if (link is Link.Opening && link.timer == timer.id) {
                openFailed(
                    link = link,
                    reason = "The voice link of the Bluetooth device did not open in ${LINK_OPEN_WAIT.inWholeSeconds} s",
                )
            } else {
                row(Row.X3)
            }
            TimerKind.LinkClose -> if (link is Link.Closing && link.timer == timer.id) {
                warning(message = "The system did not report the end of the earlier voice link in ${LINK_CLOSE_WAIT.inWholeSeconds} s")
                state = state.copy(linkBusy = false)
                askAfterClose(link = link)
            } else {
                row(Row.X3)
            }
            TimerKind.Retry -> if (link is Link.Retrying && link.timer == timer.id) {
                if (state.linkBusy) {
                    row(Row.L35)
                    link(link = Link.Closing(device = link.device, timer = newTimer(), done = link.done + 1, tries = link.tries))
                } else {
                    row(Row.L30)
                    link(link = Link.Opening(device = link.device, timer = newTimer(), done = link.done + 1, tries = link.tries))
                }
            } else {
                row(Row.X3)
            }
        }
    }

    private fun onSystem(event: AudioEvent.System) {
        when (event) {
            is AudioEvent.Devices -> {
                row(Row.F1)
                val answered: Int = state.pending.indexOf(event.selectedId)
                state = state.copy(
                    devices = event.devices,
                    switchSelected = event.selectedId,
                    pending = if (event.devices != state.devices) emptyList() else state.pending.drop(n = answered + 1),
                    choice = state.choice?.takeIf { choice -> state.settle != null || event.devices.any { it.id == choice } },
                )
                retarget(byUser = false)
            }
            is AudioEvent.Route -> {
                row(Row.F2)
                state = state.copy(route = event.kind)
                onRoute(bluetooth = event.kind == AudioDeviceKind.Bluetooth)
            }
            is AudioEvent.LinkState -> when (event.report) {
                LinkReport.Closed, LinkReport.Error -> {
                    if (state.route == AudioDeviceKind.Bluetooth) {
                        row(Row.F4)
                        state = state.copy(route = null)
                    }
                    state = state.copy(linkBusy = false)
                    onLinkClosed()
                }
                LinkReport.Open, LinkReport.Opening -> {
                    row(Row.F5)
                    state = state.copy(linkBusy = true)
                    if (event.report == LinkReport.Open) onLinkOpen()
                }
                LinkReport.Other -> row(Row.X5)
            }
            is AudioEvent.Mode -> onCall(call = state.call.copy(mode = event.mode))
            is AudioEvent.Recordings -> {
                val first: Boolean = !state.call.recordingsRead
                val call: Call = state.call.copy(voiceRecordings = event.voice, recordingsRead = true)
                // A recorder of the app that stops can still be in the first reading: it is no other app.
                if (first && event.voice > call.ownRecordings + call.ownStopping) {
                    row(Row.C8)
                    onCall(call = call.copy(otherSince = null, otherRecords = true))
                } else {
                    onRecordings(call = call)
                }
            }
            is AudioEvent.OwnRecordings ->
                onRecordings(call = state.call.copy(ownRecordings = event.running, ownStopping = event.stopping))
            is AudioEvent.FocusChanged -> when (event.change) {
                FocusChange.Gain -> onCall(call = state.call.copy(focus = Focus.Held))
                FocusChange.LossForATime -> onCall(call = state.call.copy(focus = Focus.LostForATime))
                FocusChange.Loss -> onCall(call = state.call.copy(focus = Focus.Lost))
                FocusChange.LossWithDuck, FocusChange.Other -> row(Row.X5)
            }
        }
    }

    /**
     * The source "another app records" follows the reports only after they stayed for the whole wait: the two
     * reports of a start or a stop of the recorder of the app come at different times, in each order.
     */
    private fun onRecordings(call: Call) {
        val differs: Boolean = call.otherShows != call.otherRecords
        when {
            !differs && call.otherSince != null -> {
                row(Row.C7)
                onCall(call = call.copy(otherSince = null))
            }
            differs && call.otherSince == null -> {
                row(Row.C6)
                state = state.copy(call = call.copy(otherSince = newTimer()))
            }
            else -> onCall(call = call)
        }
    }

    private fun onCall(call: Call) {
        val before: Call = state.call
        if (call == before) {
            row(Row.C4)
            return
        }
        state = state.copy(call = call)
        if (call.focus == Focus.Lost && before.focus != Focus.Lost) {
            info(message = "Another app took the audio focus with no end")
        }
        when {
            !before.active && call.active -> {
                row(Row.C1)
                val source: String = when {
                    call.phone -> "a phone call"
                    call.otherRecords -> "another app records for voice communication"
                    else -> "another app took the audio focus for a time"
                }
                info(message = "A call has the audio ($source): the app sends no audio and selects no device")
                suspendLink()
            }
            before.active && !call.active -> {
                row(Row.C3)
                info(message = "The call ended")
                resumeLink()
            }
            call.active -> row(Row.C2)
            else -> row(Row.C5)
        }
    }

    /** The devices or the choice changed: the link follows the wanted device. */
    private fun retarget(byUser: Boolean) {
        val wanted: AudioDevice? = wanted(state = state)
        val link: Link = state.link
        val open: Boolean = link is Link.Opening || link is Link.Up
        if (wanted == null || wanted.kind != AudioDeviceKind.Bluetooth) {
            if (link !is Link.None) {
                row(Row.L1)
                link(link = Link.None)
                if (open) settle()
            }
            return
        }
        if (link.device == wanted.id) {
            return
        }
        val tries: Tries = if (!byUser && state.settle != null) Tries.Start else Tries.None
        when {
            state.call.active -> {
                row(Row.L4)
                link(link = Link.Suspended(device = wanted.id, restore = true))
            }
            state.route == AudioDeviceKind.Bluetooth && current(state = state) == wanted.id -> {
                row(Row.L2)
                link(link = Link.Up(device = wanted.id))
            }
            byUser && link is Link.None && state.linkBusy -> {
                row(Row.L5)
                link(link = Link.Closing(device = wanted.id, timer = newTimer()))
            }
            else -> {
                row(Row.L3)
                link(link = Link.Opening(device = wanted.id, timer = newTimer(), tries = tries))
            }
        }
        if (open) settle()
    }

    private fun choose(deviceId: String?) {
        if (deviceId != null && state.devices.none { it.id == deviceId }) {
            row(Row.X4)
            return
        }
        row(Row.F3)
        val before: Link = state.link
        state = state.copy(choice = deviceId)
        retarget(byUser = true)
        if (state.link == before && before !is Link.None) {
            ask()
        }
    }

    /** The system opened a voice link. Only the route tells that the audio uses it. */
    private fun onLinkOpen() {
        val link: Link = state.link
        if (link is Link.Opening && !link.extended) {
            row(Row.L17)
            link(link = link.copy(timer = newTimer(), extended = true))
        }
    }

    /** The earlier link is closed, or its end did not come: a late report of it is ignored in the settle time. */
    private fun askAfterClose(link: Link.Closing) {
        row(Row.L70)
        link(link = Link.Opening(device = link.device, timer = newTimer(), done = link.done, tries = link.tries))
        settle()
    }

    /** The user asks for the device. An earlier link that is busy must close first. */
    private fun askNow(row: Row, device: String) {
        if (state.linkBusy) {
            row(Row.L36)
            link(link = Link.Closing(device = device, timer = newTimer()))
        } else {
            row(row)
            link(link = Link.Opening(device = device, timer = newTimer()))
            settle()
        }
    }

    /** The user asks for the device of the link. A report of the end of the ask before can still come. */
    private fun ask() {
        when (val link: Link = state.link) {
            is Link.Released -> askNow(row = Row.L40, device = link.device)
            is Link.Retrying -> askNow(row = Row.L32, device = link.device)
            is Link.Closing -> {
                row(Row.L72)
                link(link = link.copy(done = 0, tries = Tries.None))
            }
            is Link.Suspended -> if (link.restore) {
                row(Row.LI)
            } else {
                row(Row.L53)
                link(link = link.copy(restore = true))
            }
            is Link.None, is Link.Opening, is Link.Up, is Link.Parked -> row(Row.LI)
        }
    }

    private fun onRoute(bluetooth: Boolean) {
        val link: Link = state.link
        when {
            link is Link.Opening && bluetooth -> up(row = Row.L10, device = link.device)
            link is Link.Retrying && bluetooth -> up(row = Row.L31, device = link.device)
            link is Link.Closing && bluetooth -> up(row = Row.L71, device = link.device)
            link is Link.Parked && bluetooth -> up(row = Row.L61, device = link.device)
            link is Link.Released && bluetooth -> up(row = Row.L41, device = link.device)
            link is Link.Up && !bluetooth -> closed(device = link.device)
            else -> row(Row.LI)
        }
    }

    private fun up(row: Row, device: String) {
        row(row)
        info(message = "The voice link of the Bluetooth device is open")
        link(link = Link.Up(device = device))
    }

    private fun onLinkClosed() {
        when (val link: Link = state.link) {
            is Link.Opening -> if (state.settle != null) {
                // The end of an earlier link can come now. The timer tells if this link opens.
                row(Row.L11)
            } else {
                openFailed(link = link, reason = "The voice link of the Bluetooth device did not open")
            }
            is Link.Closing -> askAfterClose(link = link)
            is Link.Up -> closed(device = link.device)
            is Link.None, is Link.Retrying, is Link.Parked, is Link.Released, is Link.Suspended -> row(Row.LI)
        }
    }

    /** An open link ended while the device stays connected. */
    private fun closed(device: String) {
        val reason = "The voice link of the Bluetooth device closed while the device stays connected"
        val settle: Settle? = state.settle
        when {
            // Without a room Android can take the link away: it is no action of the user.
            state.life is Life.Kept -> {
                row(Row.L24)
                warning(message = "$reason, and the app has no room. The app asks for it again with the next room")
                link(link = Link.Parked(device = device))
            }
            settle != null -> {
                row(Row.L20)
                retry(device = device, done = 0, tries = settle.tries, reason = reason)
            }
            else -> {
                row(Row.L21)
                warning(message = "$reason. The app uses another device until the user asks for this one")
                link(link = Link.Released(device = device, recent = newTimer()))
            }
        }
    }

    private fun openFailed(link: Link.Opening, reason: String) {
        if (link.done < link.tries.waits.size) {
            row(Row.L13)
            retry(device = link.device, done = link.done, tries = link.tries, reason = reason)
        } else if (state.life is Life.Kept) {
            // Without a room the app does not give the device up: the next room asks again.
            row(Row.L16)
            warning(message = "$reason, and the app has no room. The app asks for it again with the next room")
            link(link = Link.Parked(device = link.device))
        } else {
            row(Row.L12)
            warning(message = "$reason. The app uses another device until the user asks for this one")
            link(link = Link.Released(device = link.device, recent = null))
        }
    }

    private fun retry(device: String, done: Int, tries: Tries, reason: String) {
        warning(message = "$reason. A try follows in ${tries.waits[done].inWholeSeconds} s")
        link(link = Link.Retrying(device = device, timer = newTimer(), done = done, tries = tries))
    }

    private fun suspendLink() {
        when (val link: Link = state.link) {
            is Link.Opening -> suspended(row = Row.L15, device = link.device)
            is Link.Up -> suspended(row = Row.L23, device = link.device)
            is Link.Retrying -> suspended(row = Row.L34, device = link.device)
            is Link.Closing -> suspended(row = Row.L74, device = link.device)
            is Link.Parked -> suspended(row = Row.L63, device = link.device)
            is Link.Released -> {
                row(Row.L42)
                link(link = Link.Suspended(device = link.device, restore = link.recent != null))
            }
            is Link.None, is Link.Suspended -> Unit
        }
    }

    private fun suspended(row: Row, device: String) {
        row(row)
        link(link = Link.Suspended(device = device, restore = true))
    }

    private fun resumeLink() {
        val link: Link.Suspended = state.link as? Link.Suspended ?: return
        when {
            !link.restore -> {
                row(Row.L52)
                link(link = Link.Released(device = link.device, recent = null))
            }
            state.route == AudioDeviceKind.Bluetooth -> {
                // The report of the end of the link of the call can still come.
                row(Row.L50)
                link(link = Link.Up(device = link.device))
                settle(tries = Tries.Call)
            }
            state.life is Life.Kept -> {
                row(Row.L55)
                link(link = Link.Parked(device = link.device))
            }
            else -> {
                row(Row.L51)
                retry(
                    device = link.device,
                    done = 0,
                    tries = Tries.Call,
                    reason = "The call closed the voice link of the Bluetooth device",
                )
            }
        }
    }
}

/**
 * The transition of the audio of the call. It has no side effect: the caller runs the effects.
 * The selection, the timers and the view are made from the new state, in one place.
 */
internal fun reduce(state: AudioState, event: AudioEvent): Step {
    val transition = Transition(state = state)
    transition.handle(event = event)
    var next: AudioState = transition.state
    val effects: MutableList<AudioEffect> = transition.first.toMutableList()
    val before: Map<AudioTimer, Duration> = timers(state = state)
    val after: Map<AudioTimer, Duration> = timers(state = next)
    (before.keys - after.keys).forEach { effects += AudioEffect.CancelTimer(timer = it) }
    val target: String? = target(state = next)
    if (target != null && target != current(state = next)) {
        // The same selection again does nothing in the device switch: a try needs another selection before it.
        next = next.copy(pending = next.pending + target)
        effects += AudioEffect.Select(deviceId = target)
    }
    (after.keys - before.keys).forEach { effects += AudioEffect.StartTimer(timer = it, duration = after.getValue(it)) }
    val keeps: Boolean = keepsMode(state = next)
    if (keeps != keepsMode(state = state)) {
        effects += AudioEffect.KeepMode(on = keeps)
    }
    if (transition.switchOff) {
        effects += AudioEffect.SwitchOff
    }
    if (transition.watch) {
        effects += AudioEffect.Watch(audio = next.audio)
    }
    val shown: AudioView = view(state = next)
    if (shown != view(state = state)) {
        effects += AudioEffect.Show(view = shown)
    }
    return Step(state = next, effects = effects, rows = transition.rows)
}
