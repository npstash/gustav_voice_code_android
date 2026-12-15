package io.github.npstash.gustaw.voicecode.transport

import io.github.npstash.gustaw.voicecode.core.ports.AudioDevice
import io.github.npstash.gustaw.voicecode.core.ports.AudioDeviceKind
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.seconds

private val SPEAKER: AudioDevice = AudioDevice(id = "Speaker:Speakerphone", name = "Speakerphone", kind = AudioDeviceKind.Speaker)
private val EARPIECE: AudioDevice = AudioDevice(id = "Earpiece:Earpiece", name = "Earpiece", kind = AudioDeviceKind.Earpiece)
private val HEADSET: AudioDevice =
    AudioDevice(id = "Bluetooth:Headphones (BT)", name = "Headphones (BT)", kind = AudioDeviceKind.Bluetooth)
private val PHONE: List<AudioDevice> = listOf(SPEAKER, EARPIECE)
private val ALL: List<AudioDevice> = listOf(SPEAKER, EARPIECE, HEADSET)

/** The number of the start of the audio in the states of the table. */
private const val AUDIO: Int = 1

/** One case of the transition table: a state, an event, the row that the transition must use, and the result. */
private class Case(
    val row: Row,
    val given: AudioState,
    val event: AudioEvent,
    val check: (Step) -> Unit,
)

class CallAudioMachineTest {
    /** The audio is on, with the headset in the list, and the device switch has this device selected. */
    private fun on(link: Link, selected: AudioDevice, route: AudioDeviceKind? = selected.kind): AudioState = AudioState(
        life = Life.On,
        link = link,
        audio = AUDIO,
        devices = ALL,
        switchSelected = selected.id,
        route = route,
        nextTimer = 20,
    )

    private val opening: Link.Opening = Link.Opening(device = HEADSET.id, timer = 5, tries = null)
    private val up: Link.Up = Link.Up(device = HEADSET.id)
    private val retrying: Link.Retrying = Link.Retrying(device = HEADSET.id, timer = 7, done = 1)
    private val released: Link.Released = Link.Released(device = HEADSET.id, byUser = false, recent = null)
    private val suspended: Link.Suspended = Link.Suspended(device = HEADSET.id, restore = true, byUser = false)

    private val whileOpening: AudioState = on(link = opening, selected = HEADSET, route = AudioDeviceKind.Earpiece)
    private val whileUp: AudioState = on(link = up, selected = HEADSET)
    private val whileRetrying: AudioState = on(link = retrying, selected = SPEAKER)
    private val whileReleased: AudioState = on(link = released, selected = SPEAKER)
    private val inCall: AudioState =
        on(link = suspended, selected = HEADSET, route = AudioDeviceKind.Earpiece).copy(call = Call(mode = true))
    private val noHeadset: AudioState =
        AudioState(life = Life.On, audio = AUDIO, devices = PHONE, switchSelected = SPEAKER.id, route = AudioDeviceKind.Speaker, nextTimer = 20)

    private fun timer(kind: TimerKind, id: Int): AudioEvent.TimerEnded =
        AudioEvent.TimerEnded(timer = AudioTimer(kind = kind, id = id))

    private fun selects(step: Step): List<String> = step.effects.filterIsInstance<AudioEffect.Select>().map { it.deviceId }

    private fun started(step: Step): Map<TimerKind, Long> = step.effects.filterIsInstance<AudioEffect.StartTimer>()
        .associate { it.timer.kind to it.duration.inWholeSeconds }

    private fun cancelled(step: Step): List<TimerKind> =
        step.effects.filterIsInstance<AudioEffect.CancelTimer>().map { it.timer.kind }

    private fun unchanged(given: AudioState): (Step) -> Unit = { step ->
        assertEquals(expected = given, actual = step.state)
        assertEquals(expected = emptyList(), actual = step.effects)
    }

    private fun devices(list: List<AudioDevice>, selected: AudioDevice): AudioEvent.Devices =
        AudioEvent.Devices(audio = AUDIO, devices = list, selectedId = selected.id)

    private fun route(kind: AudioDeviceKind): AudioEvent.Route = AudioEvent.Route(audio = AUDIO, kind = kind)

    private val closed: AudioEvent.LinkClosed = AudioEvent.LinkClosed(audio = AUDIO)
    private val callStarts: AudioEvent.ModeCall = AudioEvent.ModeCall(audio = AUDIO, active = true)
    private val callEnds: AudioEvent.ModeCall = AudioEvent.ModeCall(audio = AUDIO, active = false)

    private fun ignored(row: Row, given: AudioState, event: AudioEvent): Case =
        Case(row = row, given = given, event = event, check = unchanged(given = given))

    private val cases: List<Case> = listOf(
        // The life of the audio.
        Case(row = Row.A1, given = AudioState(), event = AudioEvent.Start) { step ->
            assertEquals(expected = Life.On, actual = step.state.life)
            assertEquals(expected = 1, actual = step.state.audio)
            assertTrue(actual = AudioEffect.SwitchOn(audio = 1) in step.effects)
            assertEquals(expected = mapOf(TimerKind.Settle to 3L), actual = started(step = step))
            assertTrue(actual = step.effects.filterIsInstance<AudioEffect.Show>().single().view.list.active)
        },
        Case(row = Row.A2, given = whileUp, event = AudioEvent.RoomLeft) { step ->
            assertTrue(actual = step.state.life is Life.Kept)
            assertEquals(expected = up, actual = step.state.link)
            assertEquals(expected = mapOf(TimerKind.Keep to 60L), actual = started(step = step))
            assertEquals(expected = 1, actual = step.effects.size)
        },
        Case(row = Row.A3, given = whileUp.copy(life = Life.Kept(timer = 9)), event = AudioEvent.Start) { step ->
            assertEquals(expected = Life.On, actual = step.state.life)
            assertEquals(expected = up, actual = step.state.link)
            assertEquals(expected = listOf<AudioEffect>(AudioEffect.CancelTimer(timer = AudioTimer(kind = TimerKind.Keep, id = 9))), actual = step.effects)
        },
        Case(row = Row.A4, given = whileUp.copy(life = Life.Kept(timer = 9)), event = timer(kind = TimerKind.Keep, id = 9)) { step ->
            assertEquals(expected = AudioState(audio = AUDIO, nextTimer = 20), actual = step.state)
            assertTrue(actual = AudioEffect.SwitchOff in step.effects)
            assertFalse(actual = step.effects.filterIsInstance<AudioEffect.Show>().single().view.list.active)
            assertTrue(actual = step.effects.filterIsInstance<AudioEffect.Log>().any { it.warning && it.message.contains(other = "the audio of the call goes off") })
        },
        Case(row = Row.A5, given = inCall.copy(settle = 3), event = AudioEvent.Stop) { step ->
            assertEquals(expected = AudioState(audio = AUDIO, nextTimer = 20), actual = step.state)
            assertTrue(actual = AudioEffect.SwitchOff in step.effects)
            assertEquals(expected = listOf(TimerKind.Settle), actual = cancelled(step = step))
            // The end of the audio during a call opens the voice gate.
            assertTrue(actual = step.effects.filterIsInstance<AudioEffect.Show>().single().view.gateOpen)
        },
        ignored(row = Row.A6, given = whileUp, event = AudioEvent.Start),
        ignored(row = Row.A6, given = AudioState(), event = AudioEvent.RoomLeft),
        ignored(row = Row.A6, given = AudioState(), event = AudioEvent.Stop),
        ignored(row = Row.A6, given = whileUp.copy(life = Life.Kept(timer = 9)), event = AudioEvent.RoomLeft),
        // The call.
        Case(row = Row.C1, given = noHeadset, event = callStarts) { step ->
            assertTrue(actual = step.state.call.active)
            assertFalse(actual = step.effects.filterIsInstance<AudioEffect.Show>().single().view.gateOpen)
        },
        Case(row = Row.C2, given = inCall, event = AudioEvent.FocusCall(audio = AUDIO, active = true)) { step ->
            assertEquals(expected = Call(mode = true, focus = true), actual = step.state.call)
            assertEquals(expected = suspended, actual = step.state.link)
            assertEquals(expected = emptyList(), actual = step.effects)
        },
        Case(row = Row.C2, given = inCall.copy(call = Call(mode = true, focus = true)), event = callEnds) { step ->
            assertEquals(expected = Call(mode = false, focus = true), actual = step.state.call)
            assertEquals(expected = suspended, actual = step.state.link)
            assertEquals(expected = emptyList(), actual = step.effects)
        },
        Case(row = Row.C3, given = noHeadset.copy(call = Call(focus = true)), event = AudioEvent.FocusCall(audio = AUDIO, active = false)) { step ->
            assertFalse(actual = step.state.call.active)
            assertNotNull(actual = step.state.settle)
            assertTrue(actual = step.effects.filterIsInstance<AudioEffect.Show>().single().view.gateOpen)
        },
        ignored(row = Row.C4, given = whileUp, event = callEnds),
        ignored(row = Row.C4, given = inCall, event = callStarts),
        // The facts.
        Case(row = Row.F1, given = whileReleased.copy(switchSelected = HEADSET.id, pending = listOf(SPEAKER.id)), event = devices(list = ALL, selected = SPEAKER)) { step ->
            // The device switch answered the selection of the app: no selection waits, and no new one goes out.
            assertEquals(expected = emptyList(), actual = step.state.pending)
            assertEquals(expected = SPEAKER.id, actual = step.state.switchSelected)
            assertEquals(expected = emptyList(), actual = selects(step = step))
        },
        Case(row = Row.F1, given = noHeadset.copy(choice = EARPIECE.id, switchSelected = EARPIECE.id), event = devices(list = listOf(SPEAKER), selected = SPEAKER)) { step ->
            // The device of the choice is gone: the automatic order applies.
            assertNull(actual = step.state.choice)
        },
        Case(row = Row.F2, given = noHeadset, event = route(kind = AudioDeviceKind.Earpiece)) { step ->
            assertEquals(expected = AudioDeviceKind.Earpiece, actual = step.state.route)
            assertEquals(expected = EARPIECE.id, actual = step.effects.filterIsInstance<AudioEffect.Show>().single().view.list.selectedId)
        },
        Case(row = Row.F3, given = whileUp, event = AudioEvent.Choose(deviceId = EARPIECE.id)) { step ->
            assertEquals(expected = EARPIECE.id, actual = step.state.choice)
            assertEquals(expected = listOf(EARPIECE.id), actual = selects(step = step))
        },
        Case(row = Row.W1, given = whileUp.copy(settle = 4), event = timer(kind = TimerKind.Settle, id = 4)) { step ->
            assertNull(actual = step.state.settle)
            assertEquals(expected = up, actual = step.state.link)
        },
        // The voice link: a new wanted device.
        Case(row = Row.L1, given = whileUp, event = devices(list = PHONE, selected = SPEAKER)) { step ->
            assertEquals(expected = Link.None, actual = step.state.link)
            // The app left an open link: its end can come later.
            assertNotNull(actual = step.state.settle)
            assertEquals(expected = emptyList(), actual = selects(step = step))
        },
        Case(row = Row.L1, given = whileReleased, event = AudioEvent.Choose(deviceId = SPEAKER.id)) { step ->
            assertEquals(expected = Link.None, actual = step.state.link)
            assertNull(actual = step.state.settle)
        },
        Case(row = Row.L2, given = noHeadset.copy(route = AudioDeviceKind.Bluetooth), event = devices(list = ALL, selected = HEADSET)) { step ->
            assertEquals(expected = up, actual = step.state.link)
            assertEquals(expected = emptyList(), actual = selects(step = step))
        },
        Case(row = Row.L3, given = noHeadset, event = devices(list = ALL, selected = HEADSET)) { step ->
            assertEquals(expected = Link.Opening(device = HEADSET.id, timer = 20, tries = null), actual = step.state.link)
            assertEquals(expected = mapOf(TimerKind.LinkOpen to 4L), actual = started(step = step))
            // The device switch selected the device itself: the app sends no selection.
            assertEquals(expected = emptyList(), actual = selects(step = step))
        },
        Case(row = Row.L3, given = noHeadset.copy(settle = 3), event = devices(list = ALL, selected = SPEAKER)) { step ->
            // At the start of the audio a link that does not open gets new tries.
            assertEquals(expected = Link.Opening(device = HEADSET.id, timer = 20, tries = 0), actual = step.state.link)
            assertEquals(expected = listOf(HEADSET.id), actual = selects(step = step))
        },
        Case(row = Row.L3, given = on(link = Link.None, selected = SPEAKER).copy(choice = SPEAKER.id, settle = 3), event = AudioEvent.Choose(deviceId = null)) { step ->
            // The user asked: no new try follows, also in the settle time.
            assertEquals(expected = Link.Opening(device = HEADSET.id, timer = 20, tries = null), actual = step.state.link)
        },
        Case(row = Row.L4, given = noHeadset.copy(call = Call(mode = true)), event = devices(list = ALL, selected = SPEAKER)) { step ->
            assertEquals(expected = suspended, actual = step.state.link)
            assertEquals(expected = emptyList(), actual = selects(step = step))
        },
        // Opening.
        Case(row = Row.L10, given = whileOpening, event = route(kind = AudioDeviceKind.Bluetooth)) { step ->
            assertEquals(expected = up, actual = step.state.link)
            assertEquals(expected = listOf(TimerKind.LinkOpen), actual = cancelled(step = step))
            assertEquals(expected = HEADSET.id, actual = step.effects.filterIsInstance<AudioEffect.Show>().single().view.list.releaseId)
        },
        Case(row = Row.L11, given = whileOpening.copy(settle = 3), event = closed, check = unchanged(given = whileOpening.copy(settle = 3))),
        Case(row = Row.L12, given = whileOpening, event = closed) { step ->
            assertEquals(expected = released, actual = step.state.link)
            assertEquals(expected = listOf(SPEAKER.id), actual = selects(step = step))
            assertEquals(expected = emptyMap(), actual = started(step = step))
        },
        Case(row = Row.L12, given = whileOpening.copy(link = opening.copy(tries = 3)), event = timer(kind = TimerKind.LinkOpen, id = 5)) { step ->
            assertEquals(expected = released, actual = step.state.link)
        },
        Case(row = Row.L12, given = whileOpening.copy(settle = 3), event = timer(kind = TimerKind.LinkOpen, id = 5)) { step ->
            // The timer tells that the link did not open, also in the settle time.
            assertEquals(expected = released, actual = step.state.link)
        },
        Case(row = Row.L13, given = whileOpening.copy(link = opening.copy(tries = 0)), event = timer(kind = TimerKind.LinkOpen, id = 5)) { step ->
            assertEquals(expected = Link.Retrying(device = HEADSET.id, timer = 20, done = 0), actual = step.state.link)
            assertEquals(expected = mapOf(TimerKind.Retry to 1L), actual = started(step = step))
            assertEquals(expected = listOf(SPEAKER.id), actual = selects(step = step))
        },
        Case(row = Row.L13, given = whileOpening.copy(link = opening.copy(tries = 2)), event = closed) { step ->
            assertEquals(expected = mapOf(TimerKind.Retry to 6L), actual = started(step = step))
        },
        Case(row = Row.L14, given = whileOpening, event = AudioEvent.Release) { step ->
            assertEquals(expected = released.copy(byUser = true), actual = step.state.link)
            assertEquals(expected = listOf(SPEAKER.id), actual = selects(step = step))
        },
        Case(row = Row.L15, given = whileOpening, event = callStarts) { step ->
            assertEquals(expected = suspended, actual = step.state.link)
            assertEquals(expected = listOf(TimerKind.LinkOpen), actual = cancelled(step = step))
            assertEquals(expected = emptyList(), actual = selects(step = step))
        },
        // Up.
        Case(row = Row.L20, given = whileUp.copy(settle = 3), event = closed) { step ->
            assertEquals(expected = Link.Retrying(device = HEADSET.id, timer = 20, done = 0), actual = step.state.link)
            assertEquals(expected = listOf(SPEAKER.id), actual = selects(step = step))
        },
        Case(row = Row.L20, given = whileUp.copy(settle = 3), event = route(kind = AudioDeviceKind.Earpiece)) { step ->
            assertEquals(expected = Link.Retrying(device = HEADSET.id, timer = 20, done = 0), actual = step.state.link)
        },
        Case(row = Row.L21, given = whileUp, event = route(kind = AudioDeviceKind.Earpiece)) { step ->
            assertEquals(expected = released.copy(recent = 20), actual = step.state.link)
            assertEquals(expected = mapOf(TimerKind.Recent to 3L), actual = started(step = step))
            assertEquals(expected = listOf(SPEAKER.id), actual = selects(step = step))
            val list = step.effects.filterIsInstance<AudioEffect.Show>().single().view.list
            assertEquals(expected = HEADSET.id, actual = list.waitingId)
            assertNull(actual = list.releaseId)
        },
        Case(row = Row.L21, given = whileUp, event = closed) { step ->
            assertEquals(expected = released.copy(recent = 20), actual = step.state.link)
        },
        Case(row = Row.L22, given = whileUp, event = AudioEvent.Release) { step ->
            assertEquals(expected = released.copy(byUser = true), actual = step.state.link)
            assertEquals(expected = listOf(SPEAKER.id), actual = selects(step = step))
            assertEquals(expected = mapOf(TimerKind.Settle to 3L), actual = started(step = step))
            // The release is no change of the choice.
            assertNull(actual = step.state.choice)
            val list = step.effects.filterIsInstance<AudioEffect.Show>().single().view.list
            assertEquals(expected = HEADSET.id, actual = list.waitingId)
            assertNull(actual = list.releaseId)
        },
        Case(row = Row.L23, given = whileUp, event = AudioEvent.FocusCall(audio = AUDIO, active = true)) { step ->
            assertEquals(expected = suspended, actual = step.state.link)
        },
        // Retrying.
        Case(row = Row.L30, given = whileRetrying, event = timer(kind = TimerKind.Retry, id = 7)) { step ->
            assertEquals(expected = Link.Opening(device = HEADSET.id, timer = 20, tries = 2), actual = step.state.link)
            assertEquals(expected = listOf(HEADSET.id), actual = selects(step = step))
        },
        Case(row = Row.L31, given = whileRetrying, event = route(kind = AudioDeviceKind.Bluetooth)) { step ->
            assertEquals(expected = up, actual = step.state.link)
            assertEquals(expected = listOf(HEADSET.id), actual = selects(step = step))
        },
        Case(row = Row.L32, given = whileRetrying, event = AudioEvent.Use) { step ->
            assertEquals(expected = Link.Opening(device = HEADSET.id, timer = 20, tries = null), actual = step.state.link)
        },
        Case(row = Row.L33, given = whileRetrying, event = AudioEvent.Release) { step ->
            assertEquals(expected = released.copy(byUser = true), actual = step.state.link)
            assertEquals(expected = listOf(TimerKind.Retry), actual = cancelled(step = step))
        },
        Case(row = Row.L34, given = whileRetrying, event = callStarts) { step ->
            assertEquals(expected = suspended, actual = step.state.link)
        },
        // Released.
        Case(row = Row.L40, given = whileReleased, event = AudioEvent.Use) { step ->
            assertEquals(expected = Link.Opening(device = HEADSET.id, timer = 20, tries = null), actual = step.state.link)
            assertEquals(expected = listOf(HEADSET.id), actual = selects(step = step))
        },
        Case(row = Row.L40, given = whileReleased.copy(link = released.copy(byUser = true)), event = AudioEvent.Choose(deviceId = HEADSET.id)) { step ->
            assertEquals(expected = Link.Opening(device = HEADSET.id, timer = 20, tries = null), actual = step.state.link)
        },
        Case(row = Row.L41, given = whileReleased, event = route(kind = AudioDeviceKind.Bluetooth)) { step ->
            assertEquals(expected = up, actual = step.state.link)
        },
        Case(row = Row.L42, given = whileReleased.copy(link = released.copy(recent = 6)), event = callStarts) { step ->
            assertEquals(expected = suspended, actual = step.state.link)
        },
        Case(row = Row.L42, given = whileReleased.copy(link = released.copy(byUser = true)), event = callStarts) { step ->
            assertEquals(expected = Link.Suspended(device = HEADSET.id, restore = false, byUser = true), actual = step.state.link)
        },
        Case(row = Row.L43, given = whileReleased.copy(link = released.copy(recent = 6)), event = timer(kind = TimerKind.Recent, id = 6)) { step ->
            assertEquals(expected = released, actual = step.state.link)
        },
        // Suspended.
        Case(row = Row.L50, given = inCall.copy(route = AudioDeviceKind.Bluetooth), event = callEnds) { step ->
            assertEquals(expected = up, actual = step.state.link)
            assertNotNull(actual = step.state.settle)
        },
        Case(row = Row.L51, given = inCall, event = callEnds) { step ->
            assertEquals(expected = Link.Retrying(device = HEADSET.id, timer = 21, done = 0), actual = step.state.link)
            assertEquals(expected = listOf(SPEAKER.id), actual = selects(step = step))
        },
        Case(row = Row.L52, given = inCall.copy(link = suspended.copy(restore = false, byUser = true)), event = callEnds) { step ->
            assertEquals(expected = released.copy(byUser = true), actual = step.state.link)
            assertEquals(expected = listOf(SPEAKER.id), actual = selects(step = step))
        },
        Case(row = Row.L53, given = inCall.copy(link = suspended.copy(restore = false, byUser = true)), event = AudioEvent.Use) { step ->
            assertEquals(expected = suspended, actual = step.state.link)
            assertEquals(expected = emptyList(), actual = selects(step = step))
        },
        Case(row = Row.L54, given = inCall, event = AudioEvent.Release) { step ->
            assertEquals(expected = suspended.copy(restore = false, byUser = true), actual = step.state.link)
        },
        // Ignored on purpose.
        ignored(row = Row.LI, given = whileUp, event = AudioEvent.Use),
        ignored(row = Row.LI, given = whileUp, event = route(kind = AudioDeviceKind.Bluetooth)),
        ignored(row = Row.LI, given = whileOpening, event = AudioEvent.Use),
        ignored(row = Row.LI, given = whileOpening, event = route(kind = AudioDeviceKind.Earpiece)),
        ignored(row = Row.LI, given = whileRetrying, event = closed),
        ignored(row = Row.LI, given = whileReleased, event = closed),
        ignored(row = Row.LI, given = whileReleased, event = AudioEvent.Release),
        ignored(row = Row.LI, given = whileReleased.copy(link = released.copy(byUser = true), route = AudioDeviceKind.Earpiece), event = route(kind = AudioDeviceKind.Earpiece)),
        ignored(row = Row.LI, given = inCall, event = closed),
        ignored(row = Row.LI, given = inCall, event = AudioEvent.Use),
        ignored(row = Row.LI, given = noHeadset, event = AudioEvent.Use),
        ignored(row = Row.LI, given = noHeadset, event = AudioEvent.Release),
        ignored(row = Row.LI, given = noHeadset, event = closed),
        ignored(row = Row.X1, given = AudioState(), event = AudioEvent.Use),
        ignored(row = Row.X1, given = AudioState(), event = AudioEvent.Release),
        ignored(row = Row.X1, given = AudioState(), event = AudioEvent.Choose(deviceId = null)),
        ignored(row = Row.X1, given = AudioState(audio = AUDIO), event = route(kind = AudioDeviceKind.Bluetooth)),
        ignored(row = Row.X2, given = whileOpening.copy(audio = 2), event = route(kind = AudioDeviceKind.Bluetooth)),
        ignored(row = Row.X2, given = whileUp.copy(audio = 2), event = closed),
        ignored(row = Row.X3, given = whileOpening, event = timer(kind = TimerKind.LinkOpen, id = 4)),
        ignored(row = Row.X3, given = whileUp, event = timer(kind = TimerKind.Retry, id = 7)),
        ignored(row = Row.X3, given = whileUp, event = timer(kind = TimerKind.Keep, id = 9)),
        ignored(row = Row.X3, given = whileUp, event = timer(kind = TimerKind.Settle, id = 3)),
        ignored(row = Row.X3, given = whileReleased, event = timer(kind = TimerKind.Recent, id = 6)),
        ignored(row = Row.X4, given = whileUp, event = AudioEvent.Choose(deviceId = "Bluetooth:Other")),
    )

    @Test
    fun eachRowOfTheTransitionTableGivesItsStateAndItsEffects() {
        for (case in cases) {
            val step: Step = reduce(state = case.given, event = case.event)
            assertTrue(actual = case.row in step.rows, message = "${case.row} (${case.row.text}) for ${case.event}: got ${step.rows}")
            case.check(step)
        }
        assertEquals(expected = emptySet(), actual = Row.entries.toSet() - cases.map { it.row }.toSet(), message = "rows without a case")
    }

    @Test
    fun aReleasedDeviceOfTheUserIsNotTakenByARouteOfTheSystem() {
        // The route of the system shows a Bluetooth device after a release of the user: the app leaves it alone.
        val given: AudioState = whileReleased.copy(link = released.copy(byUser = true), route = AudioDeviceKind.Speaker)
        val step: Step = reduce(state = given, event = route(kind = AudioDeviceKind.Bluetooth))
        assertEquals(expected = given.link, actual = step.state.link)
        assertEquals(expected = emptyList(), actual = selects(step = step))
    }

    /** The state with the numbers of the timers and of the audio removed: two such states act in the same way. */
    private fun shape(state: AudioState): AudioState = state.copy(
        life = if (state.life is Life.Kept) Life.Kept(timer = 0) else state.life,
        link = when (val link: Link = state.link) {
            is Link.Opening -> link.copy(timer = 0)
            is Link.Retrying -> link.copy(timer = 0)
            is Link.Released -> link.copy(recent = link.recent?.let { 0 })
            else -> link
        },
        audio = 0,
        settle = state.settle?.let { 0 },
        nextTimer = 0,
    )

    /** Each event that can come in the state: of the session, of the user, of the system, also late ones. */
    private fun alphabet(state: AudioState): List<AudioEvent> {
        val audio: Int = state.audio
        return listOf(
            AudioEvent.Start,
            AudioEvent.RoomLeft,
            AudioEvent.Stop,
            AudioEvent.Use,
            AudioEvent.Release,
            AudioEvent.Choose(deviceId = null),
            AudioEvent.Choose(deviceId = HEADSET.id),
            AudioEvent.Choose(deviceId = SPEAKER.id),
            AudioEvent.Devices(audio = audio, devices = PHONE, selectedId = SPEAKER.id),
            AudioEvent.Devices(audio = audio, devices = ALL, selectedId = HEADSET.id),
            AudioEvent.Devices(audio = audio, devices = ALL, selectedId = SPEAKER.id),
            AudioEvent.Route(audio = audio, kind = AudioDeviceKind.Bluetooth),
            AudioEvent.Route(audio = audio, kind = AudioDeviceKind.Speaker),
            AudioEvent.LinkClosed(audio = audio),
            AudioEvent.ModeCall(audio = audio, active = true),
            AudioEvent.ModeCall(audio = audio, active = false),
            AudioEvent.FocusCall(audio = audio, active = true),
            AudioEvent.FocusCall(audio = audio, active = false),
            // Events of an earlier start of the audio, and a timer of an earlier state.
            AudioEvent.Route(audio = audio - 1, kind = AudioDeviceKind.Bluetooth),
            AudioEvent.LinkClosed(audio = audio - 1),
            timer(kind = TimerKind.LinkOpen, id = 0),
        ) + timers(state = state).keys.map { AudioEvent.TimerEnded(timer = it) }
    }

    private fun check(before: AudioState, event: AudioEvent, step: Step) {
        val after: AudioState = step.state
        val link: Link = after.link
        val shown = view(state = after)
        val where = "after $event in $before -> $after"
        assertTrue(actual = step.rows.isNotEmpty(), message = "no row $where")

        // Everything is off after the end of the audio, and a stop always ends it.
        if (after.life is Life.Off) {
            assertEquals(expected = AudioState(audio = after.audio, nextTimer = after.nextTimer), actual = after, message = where)
            assertEquals(expected = emptyMap(), actual = timers(state = after), message = where)
            assertFalse(actual = shown.list.active, message = where)
            assertTrue(actual = shown.gateOpen, message = where)
            assertNull(actual = target(state = after), message = where)
        }
        if (event is AudioEvent.Stop) {
            assertEquals(expected = Life.Off, actual = after.life, message = where)
            assertEquals(expected = before.life !is Life.Off, actual = AudioEffect.SwitchOff in step.effects, message = where)
        }

        // The timers of the caller are the timers of the state: one of each kind, and a timer that ended is gone.
        val running: MutableSet<AudioTimer> = timers(state = before).keys.toMutableSet()
        for (effect in step.effects) {
            when (effect) {
                is AudioEffect.CancelTimer -> assertTrue(actual = running.remove(effect.timer), message = where)
                is AudioEffect.StartTimer -> assertTrue(actual = running.add(effect.timer), message = where)
                else -> Unit
            }
        }
        assertEquals(expected = timers(state = after).keys, actual = running, message = where)
        assertEquals(expected = running.size, actual = running.map { it.kind }.toSet().size, message = where)
        if (event is AudioEvent.TimerEnded && event.timer in timers(state = before)) {
            assertFalse(actual = event.timer in timers(state = after), message = "a timer that ended still runs $where")
        }

        // No state is a dead end: a state that waits has its timer or its call.
        when (link) {
            is Link.Opening -> assertTrue(actual = AudioTimer(kind = TimerKind.LinkOpen, id = link.timer) in running, message = where)
            is Link.Retrying -> assertTrue(actual = AudioTimer(kind = TimerKind.Retry, id = link.timer) in running, message = where)
            is Link.Suspended -> assertTrue(actual = after.call.active, message = where)
            is Link.Released -> {
                val asked: Link = reduce(state = after, event = AudioEvent.Use).state.link
                assertTrue(actual = asked is Link.Opening, message = "Use does not open $where")
            }
            is Link.None, is Link.Up -> Unit
        }
        if (after.life is Life.Kept) {
            assertTrue(actual = running.any { it.kind == TimerKind.Keep }, message = where)
        }
        if (after.call.active) {
            assertTrue(actual = link is Link.None || link is Link.Suspended, message = where)
        }
        link.device?.let { device -> assertTrue(actual = after.devices.any { it.id == device }, message = where) }

        // During a call no audio of the microphone goes out and no selection goes to the device switch.
        val selections: List<String> = selects(step = step)
        if (after.life !is Life.Off) {
            assertEquals(expected = !after.call.active, actual = shown.gateOpen, message = where)
        }
        if (after.call.active || after.life is Life.Off) {
            assertEquals(expected = emptyList(), actual = selections, message = where)
        }
        for (selected in selections) {
            assertTrue(actual = after.devices.any { it.id == selected }, message = where)
            // The app selects a Bluetooth device only for a link that opens or is up.
            if (selected == HEADSET.id) {
                assertTrue(actual = (link is Link.Opening || link is Link.Up) && link.device == selected, message = where)
            }
        }

        // A device that the user released is used again only when the user asks, or when it connects again.
        val was: Link = before.link
        val asks: Boolean = event is AudioEvent.Use || event is AudioEvent.Choose
        if (was is Link.Released && was.byUser && link != was) {
            val gone: Boolean = link is Link.None
            val call: Boolean = link is Link.Suspended && !link.restore && link.byUser
            assertTrue(actual = gone || call || (asks && link is Link.Opening), message = "a released device is taken $where")
        }
        if (was is Link.Suspended && was.byUser && !was.restore && link != was) {
            val gone: Boolean = link is Link.None
            val left: Boolean = link is Link.Released && link.byUser
            assertTrue(actual = gone || left || (asks && link is Link.Suspended), message = "a released device is taken $where")
        }

        // The shown device is the device in use.
        shown.list.selectedId?.let { id -> assertTrue(actual = after.devices.any { it.id == id }, message = where) }
        when (link) {
            is Link.Up -> {
                assertEquals(expected = link.device, actual = shown.list.selectedId, message = where)
                assertEquals(expected = link.device, actual = shown.list.releaseId, message = where)
                assertEquals(expected = link.device, actual = target(state = after), message = where)
                assertNull(actual = shown.list.waitingId, message = where)
            }
            is Link.Released, is Link.Retrying -> {
                assertTrue(actual = shown.list.selectedId != link.device, message = where)
                assertEquals(expected = link.device, actual = shown.list.waitingId, message = where)
                assertNull(actual = shown.list.releaseId, message = where)
            }
            is Link.Opening -> {
                assertTrue(actual = shown.list.selectedId != link.device, message = where)
                assertNull(actual = shown.list.waitingId, message = where)
                assertNull(actual = shown.list.releaseId, message = where)
            }
            is Link.None, is Link.Suspended -> assertNull(actual = shown.list.releaseId, message = where)
        }
        // The view changes only with an effect.
        val show: AudioEffect.Show? = step.effects.filterIsInstance<AudioEffect.Show>().singleOrNull()
        assertEquals(expected = shown != view(state = before), actual = show != null, message = where)
        show?.let { assertEquals(expected = shown, actual = it.view, message = where) }
    }

    @Test
    fun eachSequenceOfEventsKeepsTheRulesOfTheAudio() {
        // Each different state that a sequence of up to EXPLORE_DEPTH events reaches, with each event in it.
        val seen: MutableSet<AudioState> = mutableSetOf(shape(state = AudioState()))
        var level: List<AudioState> = listOf(AudioState())
        val rows: MutableSet<Row> = mutableSetOf()
        var transitions = 0
        repeat(times = EXPLORE_DEPTH) {
            val next: MutableList<AudioState> = mutableListOf()
            for (state in level) {
                for (event in alphabet(state = state)) {
                    val step: Step = reduce(state = state, event = event)
                    check(before = state, event = event, step = step)
                    rows += step.rows
                    transitions += 1
                    if (seen.add(shape(state = step.state))) {
                        next += step.state
                    }
                }
            }
            level = next
        }
        assertTrue(actual = transitions > 10_000, message = "only $transitions transitions")
        // Each row of the table is a transition that a sequence of events reaches.
        assertEquals(expected = emptySet(), actual = Row.entries.toSet() - rows, message = "rows that no sequence reached")
    }

    @Test
    fun eachTimeOfTheMachineHasItsValue() {
        assertEquals(expected = 4.seconds, actual = LINK_OPEN_WAIT)
        assertEquals(expected = 3.seconds, actual = CALL_WINDOW)
        assertEquals(expected = listOf(1.seconds, 3.seconds, 6.seconds), actual = CALL_RESTORE_WAITS)
        assertEquals(expected = 60.seconds, actual = AUDIO_KEEP_MAX)
    }

    private companion object {
        const val EXPLORE_DEPTH: Int = 9
    }
}
