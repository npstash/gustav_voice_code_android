package io.github.npstash.gustaw.voicecode.transport

import io.github.npstash.gustaw.voicecode.core.ports.AudioDevice
import io.github.npstash.gustaw.voicecode.core.ports.AudioDeviceKind
import io.github.npstash.gustaw.voicecode.core.ports.AudioDeviceList
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds

/** The maximum wait for the voice link of a Bluetooth device after the app asked for it. */
internal val LINK_OPEN_WAIT: Duration = 4.seconds

/**
 * The time after the start of the audio, after the end of a call and after the app left a voice link, in which an
 * end of a voice link is not an action of the user. Also the maximum time between the end of a voice link and the
 * start of a call in which the call is the cause of the end.
 */
internal val CALL_WINDOW: Duration = 3.seconds

/** The wait before each new try to open the voice link. No try follows the last one. */
internal val CALL_RESTORE_WAITS: List<Duration> = listOf(1.seconds, 3.seconds, 6.seconds)

/** The maximum time without a room in which the audio of the call stays on. */
internal val AUDIO_KEEP_MAX: Duration = 60.seconds

/** The automatic order of the devices. */
private val AUTOMATIC_ORDER: List<AudioDeviceKind> =
    listOf(AudioDeviceKind.Bluetooth, AudioDeviceKind.Wired, AudioDeviceKind.Speaker, AudioDeviceKind.Earpiece)

internal enum class TimerKind {
    /** The audio stays on without a room. */
    Keep,

    /** The app waits for the voice link that it asked for. */
    LinkOpen,

    /** The app waits before the next try to open the voice link. */
    Retry,

    /** An end of a voice link is not an action of the user. */
    Settle,

    /** A call that starts now is the cause of the end of the voice link. */
    Recent,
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
}

/** A call of the system: a phone call has the audio mode, or another app took the audio focus for a time. */
internal data class Call(val mode: Boolean = false, val focus: Boolean = false) {
    val active: Boolean
        get() = mode || focus
}

/** The voice link of the Bluetooth device that the call of the app wants. */
internal sealed interface Link {
    /** The wanted device is no Bluetooth device. */
    data object None : Link

    /** The app asked for the link. `tries` is the number of tries before this one, or null if no try follows. */
    data class Opening(val device: String, val timer: Int, val tries: Int?) : Link

    data class Up(val device: String) : Link

    /** The link did not open or closed, and a new try follows. `done` is the number of tries until now. */
    data class Retrying(val device: String, val timer: Int, val done: Int) : Link

    /**
     * The app leaves the device alone until the user asks. `byUser`: the user released the device.
     * `recent` is the timer of the time in which a call that starts is the cause of the end of the link.
     */
    data class Released(val device: String, val byUser: Boolean, val recent: Int?) : Link

    /** A call of the system has the audio. `restore`: the app uses the device again after the call. */
    data class Suspended(val device: String, val restore: Boolean, val byUser: Boolean) : Link
}

internal val Link.device: String?
    get() = when (this) {
        is Link.None -> null
        is Link.Opening -> device
        is Link.Up -> device
        is Link.Retrying -> device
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
    /** The device that the user selected, or null with the automatic order. */
    val choice: String? = null,
    /** The kind of the device that the system uses for the call, or null if it is not known. */
    val route: AudioDeviceKind? = null,
    /** The timer of the time in which an end of a voice link is not an action of the user, or null. */
    val settle: Int? = null,
    val nextTimer: Int = 1,
)

internal sealed interface AudioEvent {
    /** The session starts the audio for a room. */
    data object Start : AudioEvent

    /** The app left the room and joins again. */
    data object RoomLeft : AudioEvent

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

    /** The system reports that a voice link is closed, or that it did not open. */
    data class LinkClosed(override val audio: Int) : System

    /** A phone call has the audio mode of the system, or it ends. */
    data class ModeCall(override val audio: Int, val active: Boolean) : System

    /** Another app took the audio focus for a time, or the focus is back. */
    data class FocusCall(override val audio: Int, val active: Boolean) : System

    /** The user asks for the Bluetooth device that has no voice link. */
    data object Use : AudioEvent

    /** The user releases the Bluetooth device that the call uses. */
    data object Release : AudioEvent

    /** The user selects a device, or the automatic order with null. */
    data class Choose(val deviceId: String?) : AudioEvent

    data class TimerEnded(val timer: AudioTimer) : AudioEvent
}

internal sealed interface AudioEffect {
    /** Start the device switch and the listeners of the system. They give their events with this number. */
    data class SwitchOn(val audio: Int) : AudioEffect

    data object SwitchOff : AudioEffect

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
    A1("Off, Start: On; switch on; the settle time starts"),
    A2("On, RoomLeft: Kept; the timer Keep starts"),
    A3("Kept, Start: On"),
    A4("Kept, timer Keep ended: Off; switch off"),
    A5("On or Kept, Stop: Off; switch off"),
    A6("Start in On, RoomLeft in Off or Kept, Stop in Off: ignored"),
    C1("No call, a mode call or a focus call starts: the call is active"),
    C2("Call, one of two sources ends or starts: the call stays active"),
    C3("Call, the last source ends: no call; the settle time starts"),
    C4("A call event that changes no source: ignored"),
    F1("Devices: the devices, the selection of the switch and the choice"),
    F2("Route: the kind of the device of the system"),
    F3("Choose: the choice of the user"),
    W1("The timer Settle ended: the settle time is over"),
    L1("Each link state, the wanted device is no Bluetooth device: None"),
    L2("A new wanted Bluetooth device, no call, the route shows it: Up"),
    L3("A new wanted Bluetooth device, no call: Opening"),
    L4("A new wanted Bluetooth device, call: Suspended with restore"),
    L10("Opening, Route Bluetooth: Up"),
    L11("Opening, LinkClosed in the settle time: ignored"),
    L12("Opening, LinkClosed or timer LinkOpen ended, no try left: Released"),
    L13("Opening, LinkClosed or timer LinkOpen ended, a try is left: Retrying"),
    L14("Opening, Release: Released by the user"),
    L15("Opening, a call starts: Suspended with restore"),
    L20("Up, the link ends in the settle time: Retrying"),
    L21("Up, the link ends: Released; the timer Recent starts"),
    L22("Up, Release: Released by the user"),
    L23("Up, a call starts: Suspended with restore"),
    L30("Retrying, timer Retry ended: Opening"),
    L31("Retrying, Route Bluetooth: Up"),
    L32("Retrying, Use or Choose of the device: Opening with no more try"),
    L33("Retrying, Release: Released by the user"),
    L34("Retrying, a call starts: Suspended with restore"),
    L40("Released, Use or Choose of the device: Opening with no more try"),
    L41("Released not by the user, Route Bluetooth: Up"),
    L42("Released, a call starts: Suspended; restore only in the time of the timer Recent"),
    L43("Released, timer Recent ended: a later call is not the cause"),
    L50("Suspended with restore, the call ends, the route shows Bluetooth: Up"),
    L51("Suspended with restore, the call ends: Retrying"),
    L52("Suspended without restore, the call ends: Released"),
    L53("Suspended without restore, Use or Choose of the device: restore"),
    L54("Suspended, Release: no restore, by the user"),
    LI("An event that the link state does not handle: ignored"),
    X1("Off, an event of the system or of the user: ignored"),
    X2("An event of the system of an earlier start of the audio: ignored"),
    X3("A timer that the state does not have: ignored"),
    X4("Choose of a device that is not in the list: ignored"),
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
    if (state.life is Life.Off || state.call.active) {
        return null
    }
    return when (val link: Link = state.link) {
        is Link.None -> wanted(state = state)?.id
        is Link.Opening -> link.device
        is Link.Up -> link.device
        is Link.Retrying, is Link.Released -> fallback(state = state)?.id
        is Link.Suspended -> null
    }
}

/** The timers that run in this state. Each kind has a maximum of one timer. */
internal fun timers(state: AudioState): Map<AudioTimer, Duration> = buildMap {
    (state.life as? Life.Kept)?.let { put(AudioTimer(kind = TimerKind.Keep, id = it.timer), AUDIO_KEEP_MAX) }
    when (val link: Link = state.link) {
        is Link.Opening -> put(AudioTimer(kind = TimerKind.LinkOpen, id = link.timer), LINK_OPEN_WAIT)
        is Link.Retrying -> put(AudioTimer(kind = TimerKind.Retry, id = link.timer), CALL_RESTORE_WAITS[link.done])
        is Link.Released -> link.recent?.let { put(AudioTimer(kind = TimerKind.Recent, id = it), CALL_WINDOW) }
        is Link.None, is Link.Up, is Link.Suspended -> Unit
    }
    state.settle?.let { put(AudioTimer(kind = TimerKind.Settle, id = it), CALL_WINDOW) }
}

/** The list of the devices for the views, and the voice gate. */
internal fun view(state: AudioState): AudioView {
    if (state.life is Life.Off) {
        return AudioView(list = AudioDeviceList(active = false, devices = emptyList(), selectedId = null), gateOpen = true)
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
    val waiting: Boolean = link is Link.Released || link is Link.Retrying || (link is Link.Suspended && !link.restore)
    return AudioView(
        list = AudioDeviceList(
            active = true,
            devices = state.devices,
            selectedId = selectedId,
            waitingId = if (waiting) link.device else null,
            releaseId = (link as? Link.Up)?.device,
        ),
        gateOpen = !state.call.active,
    )
}

/** The work of one transition: the new state, the rows of the table and the lines of the log. */
private class Transition(var state: AudioState) {
    val first: MutableList<AudioEffect> = mutableListOf()
    val rows: MutableList<Row> = mutableListOf()
    var switchOff: Boolean = false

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
    fun settle() {
        val id: Int = newTimer()
        state = state.copy(settle = id)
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
                is Life.Off -> {
                    row(Row.A1)
                    state = AudioState(life = Life.On, audio = state.audio + 1, nextTimer = state.nextTimer)
                    settle()
                    info(message = "The audio of the call is on")
                    first += AudioEffect.SwitchOn(audio = state.audio)
                }
                is Life.On -> row(Row.A6)
                is Life.Kept -> {
                    row(Row.A3)
                    state = state.copy(life = Life.On)
                }
            }
            is AudioEvent.RoomLeft -> if (state.life is Life.On) {
                row(Row.A2)
                val id: Int = newTimer()
                state = state.copy(life = Life.Kept(timer = id))
            } else {
                row(Row.A6)
            }
            is AudioEvent.Stop -> if (state.life is Life.Off) row(Row.A6) else off(row = Row.A5)
            is AudioEvent.TimerEnded -> onTimer(timer = event.timer)
            is AudioEvent.System -> when {
                state.life is Life.Off -> row(Row.X1)
                event.audio != state.audio -> row(Row.X2)
                else -> onSystem(event = event)
            }
            is AudioEvent.Use -> if (state.life is Life.Off) row(Row.X1) else ask()
            is AudioEvent.Release -> if (state.life is Life.Off) row(Row.X1) else release()
            is AudioEvent.Choose -> if (state.life is Life.Off) row(Row.X1) else choose(deviceId = event.deviceId)
        }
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
            TimerKind.Settle -> if (state.settle == timer.id) {
                row(Row.W1)
                state = state.copy(settle = null)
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
            TimerKind.Retry -> if (link is Link.Retrying && link.timer == timer.id) {
                row(Row.L30)
                link(link = Link.Opening(device = link.device, timer = newTimer(), tries = link.done + 1))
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
                    choice = state.choice?.takeIf { choice -> event.devices.any { it.id == choice } },
                )
                retarget(byUser = false)
            }
            is AudioEvent.Route -> {
                row(Row.F2)
                state = state.copy(route = event.kind)
                onRoute(bluetooth = event.kind == AudioDeviceKind.Bluetooth)
            }
            is AudioEvent.LinkClosed -> onLinkClosed()
            is AudioEvent.ModeCall -> onCall(call = state.call.copy(mode = event.active))
            is AudioEvent.FocusCall -> onCall(call = state.call.copy(focus = event.active))
        }
    }

    private fun onCall(call: Call) {
        val before: Call = state.call
        if (call == before) {
            row(Row.C4)
            return
        }
        state = state.copy(call = call)
        when {
            !before.active -> {
                row(Row.C1)
                info(message = "A call has the audio: the app sends no audio and selects no device")
                suspendLink()
            }
            !call.active -> {
                row(Row.C3)
                info(message = "The call ended")
                settle()
                resumeLink()
            }
            else -> row(Row.C2)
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
        val tries: Int? = if (!byUser && state.settle != null) 0 else null
        when {
            state.call.active -> {
                row(Row.L4)
                link(link = Link.Suspended(device = wanted.id, restore = true, byUser = false))
            }
            state.route == AudioDeviceKind.Bluetooth && current(state = state) == wanted.id -> {
                row(Row.L2)
                link(link = Link.Up(device = wanted.id))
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

    /** The user asks for the device of the link. */
    private fun ask() {
        when (val link: Link = state.link) {
            is Link.Released -> {
                row(Row.L40)
                link(link = Link.Opening(device = link.device, timer = newTimer(), tries = null))
            }
            is Link.Retrying -> {
                row(Row.L32)
                link(link = Link.Opening(device = link.device, timer = newTimer(), tries = null))
            }
            is Link.Suspended -> if (link.restore) {
                row(Row.LI)
            } else {
                row(Row.L53)
                link(link = link.copy(restore = true, byUser = false))
            }
            is Link.None, is Link.Opening, is Link.Up -> row(Row.LI)
        }
    }

    private fun release() {
        val message = "The user released the Bluetooth device. The app uses another device until the user asks for this one"
        when (val link: Link = state.link) {
            is Link.Up -> released(row = Row.L22, device = link.device, message = message)
            is Link.Opening -> released(row = Row.L14, device = link.device, message = message)
            is Link.Retrying -> {
                row(Row.L33)
                info(message = message)
                link(link = Link.Released(device = link.device, byUser = true, recent = null))
            }
            is Link.Suspended -> if (link.byUser && !link.restore) {
                row(Row.LI)
            } else {
                row(Row.L54)
                info(message = message)
                link(link = link.copy(restore = false, byUser = true))
            }
            is Link.None, is Link.Released -> row(Row.LI)
        }
    }

    private fun released(row: Row, device: String, message: String) {
        row(row)
        info(message = message)
        link(link = Link.Released(device = device, byUser = true, recent = null))
        settle()
    }

    private fun onRoute(bluetooth: Boolean) {
        val link: Link = state.link
        when {
            link is Link.Opening && bluetooth -> up(row = Row.L10, device = link.device)
            link is Link.Retrying && bluetooth -> up(row = Row.L31, device = link.device)
            link is Link.Released && bluetooth && !link.byUser -> up(row = Row.L41, device = link.device)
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
            is Link.Up -> closed(device = link.device)
            is Link.None, is Link.Retrying, is Link.Released, is Link.Suspended -> row(Row.LI)
        }
    }

    /** An open link ended while the device stays connected. */
    private fun closed(device: String) {
        val reason = "The voice link of the Bluetooth device closed while the device stays connected"
        if (state.settle != null) {
            row(Row.L20)
            retry(device = device, done = 0, reason = reason)
        } else {
            row(Row.L21)
            warning(message = "$reason. The app uses another device until the user asks for this one")
            link(link = Link.Released(device = device, byUser = false, recent = newTimer()))
        }
    }

    private fun openFailed(link: Link.Opening, reason: String) {
        val tries: Int? = link.tries
        if (tries != null && tries < CALL_RESTORE_WAITS.size) {
            row(Row.L13)
            retry(device = link.device, done = tries, reason = reason)
        } else {
            row(Row.L12)
            warning(message = "$reason. The app uses another device until the user asks for this one")
            link(link = Link.Released(device = link.device, byUser = false, recent = null))
        }
    }

    private fun retry(device: String, done: Int, reason: String) {
        warning(message = "$reason. A try follows in ${CALL_RESTORE_WAITS[done].inWholeSeconds} s")
        link(link = Link.Retrying(device = device, timer = newTimer(), done = done))
    }

    private fun suspendLink() {
        when (val link: Link = state.link) {
            is Link.Opening -> suspended(row = Row.L15, device = link.device)
            is Link.Up -> suspended(row = Row.L23, device = link.device)
            is Link.Retrying -> suspended(row = Row.L34, device = link.device)
            is Link.Released -> {
                row(Row.L42)
                link(link = Link.Suspended(device = link.device, restore = link.recent != null, byUser = link.byUser))
            }
            is Link.None, is Link.Suspended -> Unit
        }
    }

    private fun suspended(row: Row, device: String) {
        row(row)
        link(link = Link.Suspended(device = device, restore = true, byUser = false))
    }

    private fun resumeLink() {
        val link: Link.Suspended = state.link as? Link.Suspended ?: return
        when {
            !link.restore -> {
                row(Row.L52)
                link(link = Link.Released(device = link.device, byUser = link.byUser, recent = null))
            }
            state.route == AudioDeviceKind.Bluetooth -> {
                row(Row.L50)
                link(link = Link.Up(device = link.device))
            }
            else -> {
                row(Row.L51)
                retry(device = link.device, done = 0, reason = "The call closed the voice link of the Bluetooth device")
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
    if (transition.switchOff) {
        effects += AudioEffect.SwitchOff
    }
    val shown: AudioView = view(state = next)
    if (shown != view(state = state)) {
        effects += AudioEffect.Show(view = shown)
    }
    return Step(state = next, effects = effects, rows = transition.rows)
}
