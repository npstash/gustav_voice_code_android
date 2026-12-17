package io.github.npstash.gustaw.voicecode.transport

import io.github.npstash.gustaw.voicecode.core.ports.AudioDevice
import io.github.npstash.gustaw.voicecode.core.ports.AudioDeviceKind
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.milliseconds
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

    /** The voice is off, and the user selected the headset before. */
    private val paused: AudioState = AudioState(life = Life.Paused, audio = 2, choice = HEADSET.id, nextTimer = 20)

    private val opening: Link.Opening = Link.Opening(device = HEADSET.id, timer = 5)
    private val up: Link.Up = Link.Up(device = HEADSET.id)
    private val retrying: Link.Retrying = Link.Retrying(device = HEADSET.id, timer = 7, done = 1, tries = Tries.Call)
    private val closing: Link.Closing = Link.Closing(device = HEADSET.id, timer = 8, done = 2, tries = Tries.Call)
    private val released: Link.Released = Link.Released(device = HEADSET.id, recent = null)
    private val parked: Link.Parked = Link.Parked(device = HEADSET.id)
    private val suspended: Link.Suspended = Link.Suspended(device = HEADSET.id, restore = true)

    private val whileOpening: AudioState = on(link = opening, selected = HEADSET, route = AudioDeviceKind.Earpiece)
    private val whileUp: AudioState = on(link = up, selected = HEADSET)
    private val whileRetrying: AudioState = on(link = retrying, selected = SPEAKER)
    private val whileClosing: AudioState = on(link = closing, selected = SPEAKER).copy(linkBusy = true)
    private val whileReleased: AudioState = on(link = released, selected = SPEAKER)
    private val whileParked: AudioState =
        on(link = parked, selected = HEADSET, route = AudioDeviceKind.Earpiece).copy(life = Life.Kept(timer = 9))
    private val keptUp: AudioState = whileUp.copy(life = Life.Kept(timer = 9))
    private val inCall: AudioState =
        on(link = suspended, selected = HEADSET, route = AudioDeviceKind.Earpiece).copy(call = Call(mode = SystemMode.InCall))
    /** The audio started, and the first reading of the recordings did not come yet. */
    private val started: AudioState = AudioState(
        life = Life.On,
        call = Call(recordingsRead = false),
        audio = AUDIO,
        devices = PHONE,
        switchSelected = SPEAKER.id,
        route = AudioDeviceKind.Speaker,
        nextTimer = 20,
    )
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

    private val closed: AudioEvent.LinkState = AudioEvent.LinkState(audio = AUDIO, report = LinkReport.Closed)
    private val opened: AudioEvent.LinkState = AudioEvent.LinkState(audio = AUDIO, report = LinkReport.Open)
    private val callStarts: AudioEvent.Mode = AudioEvent.Mode(audio = AUDIO, mode = SystemMode.InCall)
    private val callEnds: AudioEvent.Mode = AudioEvent.Mode(audio = AUDIO, mode = SystemMode.Normal)

    private fun focus(change: FocusChange): AudioEvent.FocusChanged = AudioEvent.FocusChanged(audio = AUDIO, change = change)

    private fun recordings(voice: Int): AudioEvent.Recordings = AudioEvent.Recordings(audio = AUDIO, voice = voice)

    private fun gateOpen(step: Step): Boolean = step.effects.filterIsInstance<AudioEffect.Show>().single().view.gateOpen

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
            // No audio of the microphone goes out before the first reading of the recordings.
            assertFalse(actual = step.state.call.recordingsRead)
            assertFalse(actual = gateOpen(step = step))
        },
        Case(row = Row.C8, given = started, event = recordings(voice = 1)) { step ->
            // Another app records when the audio starts: a call at once, with no timer. The gate did not open.
            assertEquals(expected = Call(voiceRecordings = 1, otherRecords = true), actual = step.state.call)
            assertEquals(expected = emptyMap(), actual = started(step = step))
            assertEquals(expected = emptyList(), actual = step.effects.filterIsInstance<AudioEffect.Show>())
            assertFalse(actual = view(state = step.state).gateOpen)
            assertTrue(actual = step.effects.filterIsInstance<AudioEffect.Log>().any { it.message.contains(other = "another app records") })
        },
        Case(row = Row.C8, given = started.copy(call = Call(ownRecordings = 1, ownStopping = 1, recordingsRead = false)), event = recordings(voice = 3)) { step ->
            assertTrue(actual = step.state.call.otherRecords)
        },
        Case(row = Row.C6, given = started.copy(call = Call(ownStopping = 1, recordingsRead = false)), event = recordings(voice = 1)) { step ->
            // The recorder of a room that ended can still be in the first reading: no call at once, only the wait.
            assertEquals(expected = Call(voiceRecordings = 1, ownStopping = 1, otherSince = 20), actual = step.state.call)
            assertTrue(actual = gateOpen(step = step))
        },
        Case(row = Row.C5, given = started.copy(call = Call(ownRecordings = 1, recordingsRead = false)), event = recordings(voice = 1)) { step ->
            // The one recording of the first reading is the own one.
            assertEquals(expected = Call(voiceRecordings = 1, ownRecordings = 1), actual = step.state.call)
            assertTrue(actual = gateOpen(step = step))
        },
        Case(row = Row.C5, given = started, event = recordings(voice = 0)) { step ->
            // The first reading shows no recording: the gate opens.
            assertEquals(expected = Call(), actual = step.state.call)
            assertTrue(actual = gateOpen(step = step))
            assertEquals(expected = 1, actual = step.effects.size)
        },
        Case(row = Row.C6, given = noHeadset.copy(call = Call(voiceRecordings = 0)), event = recordings(voice = 1)) { step ->
            // A later reading keeps the wait.
            assertFalse(actual = step.state.call.otherRecords)
            assertEquals(expected = 20, actual = step.state.call.otherSince)
        },
        Case(row = Row.A2, given = whileUp, event = AudioEvent.RoomLeft) { step ->
            assertTrue(actual = step.state.life is Life.Kept)
            assertEquals(expected = up, actual = step.state.link)
            assertEquals(expected = mapOf(TimerKind.Keep to 60L), actual = started(step = step))
            // Without a room the app plays silence: Android leaves the audio mode to it.
            assertTrue(actual = AudioEffect.KeepMode(on = true) in step.effects)
            assertEquals(expected = 2, actual = step.effects.size)
        },
        Case(row = Row.A3, given = keptUp, event = AudioEvent.Start) { step ->
            assertEquals(expected = Life.On, actual = step.state.life)
            assertEquals(expected = up, actual = step.state.link)
            assertEquals(
                expected = listOf(AudioEffect.CancelTimer(timer = AudioTimer(kind = TimerKind.Keep, id = 9)), AudioEffect.KeepMode(on = false)),
                actual = step.effects,
            )
        },
        Case(row = Row.A3, given = keptUp.copy(call = Call(focus = Focus.Lost)), event = AudioEvent.Start) { step ->
            // A rejoin does not take the focus back: the music of the user goes on.
            assertEquals(expected = Focus.Lost, actual = step.state.call.focus)
            assertEquals(expected = 2, actual = step.effects.size)
        },
        Case(row = Row.A4, given = whileUp.copy(life = Life.Kept(timer = 9)), event = timer(kind = TimerKind.Keep, id = 9)) { step ->
            assertEquals(expected = AudioState(audio = AUDIO, nextTimer = 20), actual = step.state)
            assertTrue(actual = AudioEffect.SwitchOff in step.effects)
            assertFalse(actual = step.effects.filterIsInstance<AudioEffect.Show>().single().view.list.active)
            assertTrue(actual = AudioEffect.KeepMode(on = false) in step.effects)
            assertTrue(actual = step.effects.filterIsInstance<AudioEffect.Log>().any { it.warning && it.message.contains(other = "the audio of the call goes off") })
        },
        Case(row = Row.A5, given = inCall.copy(settle = Settle(timer = 3, tries = Tries.Start)), event = AudioEvent.Stop) { step ->
            assertEquals(expected = AudioState(audio = AUDIO, nextTimer = 20), actual = step.state)
            assertTrue(actual = AudioEffect.SwitchOff in step.effects)
            assertEquals(expected = listOf(TimerKind.Settle), actual = cancelled(step = step))
            // The end of the audio during a call opens the voice gate.
            assertTrue(actual = step.effects.filterIsInstance<AudioEffect.Show>().single().view.gateOpen)
        },
        ignored(row = Row.A6, given = whileUp, event = AudioEvent.Start),
        ignored(row = Row.A6, given = AudioState(), event = AudioEvent.RoomLeft),
        ignored(row = Row.A6, given = AudioState(), event = AudioEvent.Stop),
        ignored(row = Row.A6, given = paused, event = AudioEvent.Pause),
        ignored(row = Row.A6, given = paused, event = AudioEvent.RoomLeft),
        // The voice of the user.
        Case(row = Row.A7, given = keptUp.copy(choice = HEADSET.id), event = AudioEvent.Pause) { step ->
            assertEquals(expected = paused.copy(call = Call(recordingsRead = false)), actual = step.state)
            // The device switch stops before the listeners of the calls start again.
            assertEquals(
                expected = listOf(AudioEffect.KeepMode(on = false), AudioEffect.SwitchOff, AudioEffect.Watch(audio = 2)),
                actual = step.effects.filter { it is AudioEffect.KeepMode || it is AudioEffect.SwitchOff || it is AudioEffect.Watch },
            )
            assertEquals(expected = listOf(TimerKind.Keep), actual = cancelled(step = step))
            val list = step.effects.filterIsInstance<AudioEffect.Show>().single().view.list
            assertFalse(actual = list.active)
            assertEquals(expected = HEADSET.id, actual = list.chosenId)
        },
        Case(row = Row.A7, given = AudioState(), event = AudioEvent.Pause) { step ->
            assertFalse(actual = AudioEffect.SwitchOff in step.effects)
            assertTrue(actual = AudioEffect.Watch(audio = 1) in step.effects)
        },
        Case(row = Row.A8, given = paused, event = AudioEvent.Start) { step ->
            assertEquals(expected = Life.On, actual = step.state.life)
            assertEquals(expected = HEADSET.id, actual = step.state.choice)
            assertEquals(
                expected = listOf(AudioEffect.SwitchOff, AudioEffect.SwitchOn(audio = 3)),
                actual = step.effects.filter { it is AudioEffect.SwitchOff || it is AudioEffect.SwitchOn },
            )
        },
        Case(row = Row.C1, given = paused, event = AudioEvent.Mode(audio = 2, mode = SystemMode.InCall)) { step ->
            // The app sees a call also while the voice is off.
            assertFalse(actual = gateOpen(step = step))
            assertEquals(expected = emptyList(), actual = selects(step = step))
        },
        Case(row = Row.F1, given = on(link = Link.None, selected = SPEAKER).copy(choice = HEADSET.id, settle = Settle(timer = 3, tries = Tries.Start)), event = AudioEvent.Devices(audio = AUDIO, devices = PHONE, selectedId = SPEAKER.id)) { step ->
            // The device switch finds a Bluetooth device some time after its start: the choice waits for it.
            assertEquals(expected = HEADSET.id, actual = step.state.choice)
        },
        Case(row = Row.W1, given = on(link = Link.None, selected = SPEAKER).copy(devices = PHONE, choice = HEADSET.id, settle = Settle(timer = 3, tries = Tries.Start)), event = timer(kind = TimerKind.Settle, id = 3)) { step ->
            assertNull(actual = step.state.choice)
        },
        ignored(row = Row.A6, given = whileUp.copy(life = Life.Kept(timer = 9)), event = AudioEvent.RoomLeft),
        // The call.
        Case(row = Row.C1, given = noHeadset, event = callStarts) { step ->
            assertTrue(actual = step.state.call.active)
            assertFalse(actual = gateOpen(step = step))
        },
        Case(row = Row.C1, given = noHeadset, event = AudioEvent.Mode(audio = AUDIO, mode = SystemMode.Ringtone)) { step ->
            assertFalse(actual = gateOpen(step = step))
        },
        Case(row = Row.C1, given = noHeadset, event = AudioEvent.Mode(audio = AUDIO, mode = SystemMode.CallScreening)) { step ->
            assertFalse(actual = gateOpen(step = step))
        },
        Case(row = Row.C1, given = noHeadset, event = focus(change = FocusChange.LossForATime)) { step ->
            assertFalse(actual = gateOpen(step = step))
        },
        Case(row = Row.C1, given = noHeadset.copy(call = Call(voiceRecordings = 1, otherSince = 6)), event = timer(kind = TimerKind.OtherRecording, id = 6)) { step ->
            // The recording of another app showed for the whole wait: it is a call, also with the own microphone off.
            assertEquals(expected = Call(voiceRecordings = 1, otherRecords = true), actual = step.state.call)
            assertFalse(actual = gateOpen(step = step))
            assertTrue(actual = step.effects.filterIsInstance<AudioEffect.Log>().any { it.message.contains(other = "another app records") })
        },
        Case(row = Row.C1, given = noHeadset.copy(call = Call(focus = Focus.Lost, voiceRecordings = 2, ownRecordings = 1, otherSince = 6)), event = timer(kind = TimerKind.OtherRecording, id = 6)) { step ->
            // After a loss of the focus with no end the app still sees a call of another app that records.
            assertFalse(actual = gateOpen(step = step))
        },
        Case(row = Row.C6, given = noHeadset.copy(call = Call(voiceRecordings = 1, ownRecordings = 1)), event = recordings(voice = 2)) { step ->
            // A second recording shows: it is no call yet.
            assertEquals(expected = Call(voiceRecordings = 2, ownRecordings = 1, otherSince = 20), actual = step.state.call)
            assertEquals(expected = listOf<AudioEffect>(AudioEffect.StartTimer(timer = AudioTimer(kind = TimerKind.OtherRecording, id = 20), duration = 500.milliseconds)), actual = step.effects)
        },
        Case(row = Row.C6, given = noHeadset, event = recordings(voice = 1)) { step ->
            // The report of Android can come before the report of the own recorder.
            assertEquals(expected = 20, actual = step.state.call.otherSince)
            assertFalse(actual = step.state.call.active)
        },
        Case(row = Row.C6, given = noHeadset.copy(call = Call(voiceRecordings = 1, ownRecordings = 1)), event = AudioEvent.OwnRecordings(audio = AUDIO, running = 0)) { step ->
            // The own recorder stopped, and Android did not report it yet.
            assertEquals(expected = 20, actual = step.state.call.otherSince)
            assertFalse(actual = step.state.call.active)
        },
        Case(row = Row.C7, given = noHeadset.copy(call = Call(voiceRecordings = 1, otherSince = 6)), event = AudioEvent.OwnRecordings(audio = AUDIO, running = 1)) { step ->
            // The recording was the own one.
            assertEquals(expected = Call(voiceRecordings = 1, ownRecordings = 1), actual = step.state.call)
            assertEquals(expected = listOf(TimerKind.OtherRecording), actual = cancelled(step = step))
            assertEquals(expected = 1, actual = step.effects.size)
        },
        Case(row = Row.C7, given = noHeadset.copy(call = Call(voiceRecordings = 1, otherSince = 6)), event = recordings(voice = 0)) { step ->
            assertEquals(expected = Call(), actual = step.state.call)
        },
        Case(row = Row.C2, given = noHeadset.copy(call = Call(voiceRecordings = 2, ownRecordings = 1, otherRecords = true)), event = AudioEvent.OwnRecordings(audio = AUDIO, running = 0)) { step ->
            // The closed gate mutes the track, and the SDK stops the own recorder: the call stays.
            assertTrue(actual = step.state.call.active)
            assertEquals(expected = emptyList(), actual = step.effects)
            val reported: Step = reduce(state = step.state, event = recordings(voice = 1))
            assertTrue(actual = Row.C2 in reported.rows)
            assertTrue(actual = reported.state.call.active)
            assertEquals(expected = emptyList(), actual = reported.effects)
        },
        Case(row = Row.C2, given = inCall, event = focus(change = FocusChange.LossForATime)) { step ->
            assertEquals(expected = Call(mode = SystemMode.InCall, focus = Focus.LostForATime), actual = step.state.call)
            assertEquals(expected = suspended, actual = step.state.link)
            assertEquals(expected = emptyList(), actual = step.effects)
        },
        Case(row = Row.C2, given = inCall.copy(call = Call(mode = SystemMode.InCall, focus = Focus.LostForATime)), event = callEnds) { step ->
            assertEquals(expected = Call(focus = Focus.LostForATime), actual = step.state.call)
            assertEquals(expected = suspended, actual = step.state.link)
            assertEquals(expected = emptyList(), actual = step.effects)
        },
        Case(row = Row.C2, given = noHeadset.copy(call = Call(focus = Focus.LostForATime, voiceRecordings = 1, otherRecords = true)), event = focus(change = FocusChange.Loss)) { step ->
            // A loss with no end after a loss for a time: the other app still records, and the gate stays closed.
            assertTrue(actual = step.state.call.active)
            assertEquals(expected = emptyList(), actual = step.effects.filterIsInstance<AudioEffect.Show>())
            assertFalse(actual = view(state = step.state).gateOpen)
        },
        Case(row = Row.C3, given = noHeadset.copy(call = Call(focus = Focus.LostForATime)), event = focus(change = FocusChange.Gain)) { step ->
            assertFalse(actual = step.state.call.active)
            assertTrue(actual = gateOpen(step = step))
        },
        Case(row = Row.C3, given = noHeadset.copy(call = Call(focus = Focus.LostForATime)), event = focus(change = FocusChange.Loss)) { step ->
            // The platform shows no call of another app: music alone does not stop the microphone.
            assertEquals(expected = Focus.Lost, actual = step.state.call.focus)
            assertTrue(actual = gateOpen(step = step))
        },
        Case(row = Row.C6, given = noHeadset.copy(call = Call(voiceRecordings = 2, ownRecordings = 1, otherRecords = true)), event = recordings(voice = 1)) { step ->
            // The own recorder stopped at the mute, and the report of Android came first: the call stays.
            assertTrue(actual = step.state.call.active)
            assertEquals(expected = 20, actual = step.state.call.otherSince)
            val own: Step = reduce(state = step.state, event = AudioEvent.OwnRecordings(audio = AUDIO, running = 0))
            assertTrue(actual = Row.C7 in own.rows)
            assertEquals(expected = Call(voiceRecordings = 1, otherRecords = true), actual = own.state.call)
            assertEquals(expected = listOf(TimerKind.OtherRecording), actual = cancelled(step = own))
        },
        Case(row = Row.C3, given = noHeadset.copy(call = Call(focus = Focus.Lost, otherRecords = true, otherSince = 6)), event = timer(kind = TimerKind.OtherRecording, id = 6)) { step ->
            // The other app records no more: the gate opens. The app asks for no focus.
            assertEquals(expected = Call(focus = Focus.Lost), actual = step.state.call)
            assertTrue(actual = gateOpen(step = step))
            assertEquals(expected = emptyMap(), actual = started(step = step))
        },
        Case(row = Row.C3, given = inCall.copy(route = AudioDeviceKind.Bluetooth), event = callEnds) { step ->
            assertNotNull(actual = step.state.settle)
        },
        Case(row = Row.C3, given = noHeadset.copy(call = Call(mode = SystemMode.InCall)), event = callEnds) { step ->
            // Only a link that the route shows as up after the call gets a settle time.
            assertNull(actual = step.state.settle)
        },
        ignored(row = Row.C4, given = whileUp, event = callEnds),
        ignored(row = Row.C4, given = inCall, event = callStarts),
        ignored(row = Row.C4, given = whileUp, event = focus(change = FocusChange.Gain)),
        Case(row = Row.C5, given = whileUp, event = focus(change = FocusChange.Loss)) { step ->
            // A music player took the focus: no call, the link and the gate stay.
            assertEquals(expected = Focus.Lost, actual = step.state.call.focus)
            assertEquals(expected = up, actual = step.state.link)
            assertEquals(expected = listOf(false), actual = step.effects.map { it !is AudioEffect.Log })
            assertTrue(actual = view(state = step.state).gateOpen)
        },
        Case(row = Row.C5, given = whileUp.copy(call = Call(ownRecordings = 1)), event = recordings(voice = 1)) { step ->
            // The one recording is the own one.
            assertEquals(expected = emptyList(), actual = step.effects)
        },
        Case(row = Row.C5, given = whileUp.copy(call = Call(voiceRecordings = 2, ownRecordings = 1, otherSince = 6)), event = AudioEvent.OwnRecordings(audio = AUDIO, running = 2)) { step ->
            // The recorders of two rooms of the app run at the same time: no recording of another app.
            assertTrue(actual = Row.C7 in step.rows)
            assertEquals(expected = Call(voiceRecordings = 2, ownRecordings = 2), actual = step.state.call)
        },
        Case(row = Row.C6, given = whileUp.copy(call = Call(voiceRecordings = 2, ownRecordings = 2)), event = AudioEvent.OwnRecordings(audio = AUDIO, running = 1)) { step ->
            // One of them stopped, and Android did not report it yet: no call in the wait.
            assertFalse(actual = step.state.call.active)
            val reported: Step = reduce(state = step.state, event = recordings(voice = 1))
            assertEquals(expected = Call(voiceRecordings = 1, ownRecordings = 1), actual = reported.state.call)
        },
        Case(row = Row.C5, given = whileUp, event = AudioEvent.OwnRecordings(audio = AUDIO, running = 1)) { step ->
            assertEquals(expected = emptyList(), actual = step.effects)
        },
        Case(row = Row.C5, given = whileUp, event = AudioEvent.Mode(audio = AUDIO, mode = SystemMode.InCommunication)) { step ->
            // The audio mode of the app itself, or of another app: Android does not tell which. It is no call.
            assertFalse(actual = step.state.call.active)
        },
        Case(row = Row.C5, given = whileUp.copy(call = Call(focus = Focus.Lost)), event = focus(change = FocusChange.Gain)) { step ->
            assertEquals(expected = Focus.Held, actual = step.state.call.focus)
        },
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
        Case(row = Row.F4, given = inCall.copy(route = AudioDeviceKind.Bluetooth), event = closed) { step ->
            // The route is not a Bluetooth route any more: the end of the call does not take the link as up.
            assertNull(actual = step.state.route)
            assertEquals(expected = suspended, actual = step.state.link)
            val ended: Step = reduce(state = step.state, event = callEnds)
            assertTrue(actual = Row.L51 in ended.rows)
            assertTrue(actual = ended.state.link is Link.Retrying)
        },
        Case(row = Row.F4, given = inCall.copy(route = AudioDeviceKind.Bluetooth), event = AudioEvent.LinkState(audio = AUDIO, report = LinkReport.Error)) { step ->
            assertNull(actual = step.state.route)
        },
        Case(row = Row.W1, given = whileUp.copy(settle = Settle(timer = 4, tries = Tries.Start)), event = timer(kind = TimerKind.Settle, id = 4)) { step ->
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
            assertEquals(expected = Link.Opening(device = HEADSET.id, timer = 20), actual = step.state.link)
            assertEquals(expected = mapOf(TimerKind.LinkOpen to 5L), actual = started(step = step))
            // The device switch selected the device itself: the app sends no selection.
            assertEquals(expected = emptyList(), actual = selects(step = step))
        },
        Case(row = Row.L3, given = noHeadset.copy(settle = Settle(timer = 3, tries = Tries.Start)), event = devices(list = ALL, selected = SPEAKER)) { step ->
            // At the start of the audio a link that does not open gets one new try.
            assertEquals(expected = Link.Opening(device = HEADSET.id, timer = 20, tries = Tries.Start), actual = step.state.link)
            assertEquals(expected = listOf(HEADSET.id), actual = selects(step = step))
        },
        Case(row = Row.L3, given = on(link = Link.None, selected = SPEAKER).copy(choice = SPEAKER.id, settle = Settle(timer = 3, tries = Tries.Start)), event = AudioEvent.Choose(deviceId = null)) { step ->
            // The user asked: no new try follows, also in the settle time.
            assertEquals(expected = Link.Opening(device = HEADSET.id, timer = 20), actual = step.state.link)
        },
        Case(row = Row.L4, given = noHeadset.copy(call = Call(mode = SystemMode.InCall)), event = devices(list = ALL, selected = SPEAKER)) { step ->
            assertEquals(expected = suspended, actual = step.state.link)
            assertEquals(expected = emptyList(), actual = selects(step = step))
        },
        // Opening.
        Case(row = Row.L5, given = on(link = Link.None, selected = SPEAKER).copy(choice = SPEAKER.id, linkBusy = true), event = AudioEvent.Choose(deviceId = HEADSET.id)) { step ->
            assertEquals(expected = Link.Closing(device = HEADSET.id, timer = 20), actual = step.state.link)
            assertEquals(expected = emptyList(), actual = selects(step = step))
        },
        Case(row = Row.L10, given = whileOpening, event = route(kind = AudioDeviceKind.Bluetooth)) { step ->
            assertEquals(expected = up, actual = step.state.link)
            assertEquals(expected = listOf(TimerKind.LinkOpen), actual = cancelled(step = step))
        },
        Case(row = Row.L11, given = whileOpening.copy(settle = Settle(timer = 3, tries = Tries.Start)), event = closed, check = unchanged(given = whileOpening.copy(settle = Settle(timer = 3, tries = Tries.Start)))),
        Case(row = Row.L12, given = whileOpening, event = closed) { step ->
            assertEquals(expected = released, actual = step.state.link)
            assertEquals(expected = listOf(SPEAKER.id), actual = selects(step = step))
            assertEquals(expected = emptyMap(), actual = started(step = step))
        },
        Case(row = Row.L12, given = whileOpening.copy(link = opening.copy(done = 3, tries = Tries.Call)), event = timer(kind = TimerKind.LinkOpen, id = 5)) { step ->
            assertEquals(expected = released, actual = step.state.link)
        },
        Case(row = Row.L12, given = whileOpening.copy(link = opening.copy(done = 1, tries = Tries.Start)), event = timer(kind = TimerKind.LinkOpen, id = 5)) { step ->
            // At the start of the audio the link gets one new try, not more.
            assertEquals(expected = released, actual = step.state.link)
        },
        Case(row = Row.L12, given = whileOpening.copy(settle = Settle(timer = 3, tries = Tries.Start)), event = timer(kind = TimerKind.LinkOpen, id = 5)) { step ->
            // The timer tells that the link did not open, also in the settle time.
            assertEquals(expected = released, actual = step.state.link)
        },
        Case(row = Row.L13, given = whileOpening.copy(link = opening.copy(tries = Tries.Start)), event = timer(kind = TimerKind.LinkOpen, id = 5)) { step ->
            assertEquals(expected = Link.Retrying(device = HEADSET.id, timer = 20, done = 0, tries = Tries.Start), actual = step.state.link)
            assertEquals(expected = mapOf(TimerKind.Retry to 1L), actual = started(step = step))
            assertEquals(expected = listOf(SPEAKER.id), actual = selects(step = step))
        },
        Case(row = Row.L13, given = whileOpening.copy(link = opening.copy(done = 2, tries = Tries.Call)), event = closed) { step ->
            assertEquals(expected = mapOf(TimerKind.Retry to 6L), actual = started(step = step))
        },
        Case(row = Row.L16, given = whileOpening.copy(life = Life.Kept(timer = 9)), event = timer(kind = TimerKind.LinkOpen, id = 5)) { step ->
            // Without a room the app does not give the device up.
            assertEquals(expected = parked, actual = step.state.link)
            assertEquals(expected = emptyList(), actual = selects(step = step))
        },
        Case(row = Row.L16, given = whileOpening.copy(life = Life.Kept(timer = 9), link = opening.copy(done = 3, tries = Tries.Call)), event = closed) { step ->
            assertEquals(expected = parked, actual = step.state.link)
        },
        Case(row = Row.L15, given = whileOpening, event = callStarts) { step ->
            assertEquals(expected = suspended, actual = step.state.link)
            assertEquals(expected = listOf(TimerKind.LinkOpen), actual = cancelled(step = step))
            assertEquals(expected = emptyList(), actual = selects(step = step))
        },
        Case(row = Row.L17, given = whileOpening, event = opened) { step ->
            // The link is open and the route does not show it yet: the app goes on with its wait.
            assertEquals(expected = opening.copy(timer = 20, extended = true), actual = step.state.link)
            assertEquals(expected = mapOf(TimerKind.LinkOpen to 5L), actual = started(step = step))
            assertEquals(expected = listOf(TimerKind.LinkOpen), actual = cancelled(step = step))
            assertEquals(expected = emptyList(), actual = selects(step = step))
        },
        Case(row = Row.F5, given = whileOpening.copy(link = opening.copy(extended = true)), event = opened) { step ->
            // The wait starts again one time only.
            assertEquals(expected = opening.copy(extended = true), actual = step.state.link)
            assertEquals(expected = emptyList(), actual = step.effects)
        },
        Case(row = Row.F5, given = whileUp, event = opened) { step ->
            assertEquals(expected = whileUp.copy(linkBusy = true), actual = step.state)
            assertEquals(expected = emptyList(), actual = step.effects)
        },
        Case(row = Row.F5, given = whileOpening, event = AudioEvent.LinkState(audio = AUDIO, report = LinkReport.Opening)) { step ->
            assertEquals(expected = whileOpening.copy(linkBusy = true), actual = step.state)
            assertEquals(expected = emptyList(), actual = step.effects)
        },
        // Up.
        Case(row = Row.L20, given = whileUp.copy(settle = Settle(timer = 3, tries = Tries.Call)), event = closed) { step ->
            assertEquals(expected = Link.Retrying(device = HEADSET.id, timer = 20, done = 0, tries = Tries.Call), actual = step.state.link)
            assertEquals(expected = listOf(SPEAKER.id), actual = selects(step = step))
        },
        Case(row = Row.L20, given = whileUp.copy(settle = Settle(timer = 3, tries = Tries.Start)), event = route(kind = AudioDeviceKind.Earpiece)) { step ->
            assertEquals(expected = Link.Retrying(device = HEADSET.id, timer = 20, done = 0, tries = Tries.Start), actual = step.state.link)
        },
        Case(row = Row.L24, given = keptUp, event = closed) { step ->
            // Without a room Android can take the link away: the user did not move the device.
            assertEquals(expected = parked, actual = step.state.link)
            assertEquals(expected = emptyList(), actual = selects(step = step))
            val list = step.effects.filterIsInstance<AudioEffect.Show>().single().view.list
            assertNull(actual = list.waitingId)
        },
        Case(row = Row.L24, given = keptUp, event = route(kind = AudioDeviceKind.Speaker)) { step ->
            assertEquals(expected = parked, actual = step.state.link)
        },
        Case(row = Row.L24, given = keptUp.copy(settle = Settle(timer = 3, tries = Tries.Start)), event = closed) { step ->
            assertEquals(expected = parked, actual = step.state.link)
        },
        Case(row = Row.L21, given = whileUp, event = route(kind = AudioDeviceKind.Earpiece)) { step ->
            assertEquals(expected = released.copy(recent = 20), actual = step.state.link)
            assertEquals(expected = mapOf(TimerKind.Recent to 3L), actual = started(step = step))
            assertEquals(expected = listOf(SPEAKER.id), actual = selects(step = step))
            val list = step.effects.filterIsInstance<AudioEffect.Show>().single().view.list
            assertEquals(expected = HEADSET.id, actual = list.waitingId)
        },
        Case(row = Row.L21, given = whileUp, event = closed) { step ->
            assertEquals(expected = released.copy(recent = 20), actual = step.state.link)
        },
        Case(row = Row.L23, given = whileUp, event = AudioEvent.FocusChanged(audio = AUDIO, change = FocusChange.LossForATime)) { step ->
            assertEquals(expected = suspended, actual = step.state.link)
        },
        // Retrying.
        Case(row = Row.L30, given = whileRetrying, event = timer(kind = TimerKind.Retry, id = 7)) { step ->
            assertEquals(expected = Link.Opening(device = HEADSET.id, timer = 20, done = 2, tries = Tries.Call), actual = step.state.link)
            assertEquals(expected = listOf(HEADSET.id), actual = selects(step = step))
        },
        Case(row = Row.L31, given = whileRetrying, event = route(kind = AudioDeviceKind.Bluetooth)) { step ->
            assertEquals(expected = up, actual = step.state.link)
            assertEquals(expected = listOf(HEADSET.id), actual = selects(step = step))
        },
        Case(row = Row.L32, given = whileRetrying, event = AudioEvent.Choose(deviceId = null)) { step ->
            assertEquals(expected = Link.Opening(device = HEADSET.id, timer = 20), actual = step.state.link)
            // The report of the end of the try before can still come: it is ignored.
            assertNotNull(actual = step.state.settle)
            val late: Step = reduce(state = step.state, event = closed)
            assertTrue(actual = Row.L11 in late.rows)
            assertEquals(expected = step.state.link, actual = late.state.link)
        },
        Case(row = Row.L34, given = whileRetrying, event = callStarts) { step ->
            assertEquals(expected = suspended, actual = step.state.link)
        },
        Case(row = Row.L35, given = whileRetrying.copy(linkBusy = true), event = timer(kind = TimerKind.Retry, id = 7)) { step ->
            // The earlier link did not close yet: the app does not ask now.
            assertEquals(expected = closing.copy(timer = 20), actual = step.state.link)
            assertEquals(expected = mapOf(TimerKind.LinkClose to 3L), actual = started(step = step))
            assertEquals(expected = emptyList(), actual = selects(step = step))
        },
        Case(row = Row.L36, given = whileRetrying.copy(linkBusy = true), event = AudioEvent.Choose(deviceId = null)) { step ->
            assertEquals(expected = Link.Closing(device = HEADSET.id, timer = 20), actual = step.state.link)
        },
        Case(row = Row.L36, given = whileReleased.copy(linkBusy = true), event = AudioEvent.Choose(deviceId = HEADSET.id)) { step ->
            assertEquals(expected = Link.Closing(device = HEADSET.id, timer = 20), actual = step.state.link)
            assertEquals(expected = emptyList(), actual = selects(step = step))
        },
        // Closing.
        Case(row = Row.L70, given = whileClosing, event = closed) { step ->
            assertEquals(expected = Link.Opening(device = HEADSET.id, timer = 20, done = 2, tries = Tries.Call), actual = step.state.link)
            assertFalse(actual = step.state.linkBusy)
            assertEquals(expected = listOf(HEADSET.id), actual = selects(step = step))
        },
        Case(row = Row.L70, given = whileClosing, event = timer(kind = TimerKind.LinkClose, id = 8)) { step ->
            // The report of the end does not come: the app asks after the maximum wait.
            assertEquals(expected = Link.Opening(device = HEADSET.id, timer = 20, done = 2, tries = Tries.Call), actual = step.state.link)
            assertEquals(expected = listOf(HEADSET.id), actual = selects(step = step))
            // The late report of the end does not end the new ask.
            val late: Step = reduce(state = step.state, event = closed)
            assertTrue(actual = Row.L11 in late.rows)
            assertEquals(expected = step.state.link, actual = late.state.link)
        },
        Case(row = Row.L71, given = whileClosing, event = route(kind = AudioDeviceKind.Bluetooth)) { step ->
            assertEquals(expected = up, actual = step.state.link)
            assertEquals(expected = listOf(HEADSET.id), actual = selects(step = step))
        },
        Case(row = Row.L72, given = whileClosing, event = AudioEvent.Choose(deviceId = null)) { step ->
            assertEquals(expected = Link.Closing(device = HEADSET.id, timer = 8), actual = step.state.link)
        },
        Case(row = Row.L74, given = whileClosing, event = callStarts) { step ->
            assertEquals(expected = suspended, actual = step.state.link)
        },
        // Released.
        Case(row = Row.L40, given = whileReleased, event = AudioEvent.Choose(deviceId = null)) { step ->
            assertEquals(expected = Link.Opening(device = HEADSET.id, timer = 20), actual = step.state.link)
            assertEquals(expected = listOf(HEADSET.id), actual = selects(step = step))
            assertEquals(expected = Settle(timer = 21, tries = Tries.Start), actual = step.state.settle)
        },
        Case(row = Row.L40, given = whileReleased.copy(link = released), event = AudioEvent.Choose(deviceId = HEADSET.id)) { step ->
            assertEquals(expected = Link.Opening(device = HEADSET.id, timer = 20), actual = step.state.link)
        },
        Case(row = Row.L41, given = whileReleased, event = route(kind = AudioDeviceKind.Bluetooth)) { step ->
            assertEquals(expected = up, actual = step.state.link)
        },
        Case(row = Row.L42, given = whileReleased.copy(link = released.copy(recent = 6)), event = callStarts) { step ->
            assertEquals(expected = suspended, actual = step.state.link)
        },
        Case(row = Row.L42, given = whileReleased.copy(link = released), event = callStarts) { step ->
            assertEquals(expected = Link.Suspended(device = HEADSET.id, restore = false), actual = step.state.link)
        },
        Case(row = Row.L43, given = whileReleased.copy(link = released.copy(recent = 6)), event = timer(kind = TimerKind.Recent, id = 6)) { step ->
            assertEquals(expected = released, actual = step.state.link)
        },
        // Suspended.
        Case(row = Row.L50, given = inCall.copy(route = AudioDeviceKind.Bluetooth), event = callEnds) { step ->
            assertEquals(expected = up, actual = step.state.link)
            assertEquals(expected = Settle(timer = 20, tries = Tries.Call), actual = step.state.settle)
        },
        Case(row = Row.L51, given = inCall, event = callEnds) { step ->
            assertEquals(expected = Link.Retrying(device = HEADSET.id, timer = 20, done = 0, tries = Tries.Call), actual = step.state.link)
            assertNull(actual = step.state.settle)
            assertEquals(expected = listOf(SPEAKER.id), actual = selects(step = step))
        },
        Case(row = Row.L52, given = inCall.copy(link = suspended.copy(restore = false)), event = callEnds) { step ->
            assertEquals(expected = released, actual = step.state.link)
            assertEquals(expected = listOf(SPEAKER.id), actual = selects(step = step))
        },
        Case(row = Row.L53, given = inCall.copy(link = suspended.copy(restore = false)), event = AudioEvent.Choose(deviceId = null)) { step ->
            assertEquals(expected = suspended, actual = step.state.link)
            assertEquals(expected = emptyList(), actual = selects(step = step))
        },
        Case(row = Row.L55, given = inCall.copy(life = Life.Kept(timer = 9)), event = callEnds) { step ->
            // A call that ends without a room starts no tries: the next room asks.
            assertEquals(expected = parked, actual = step.state.link)
            assertEquals(expected = emptyList(), actual = selects(step = step))
            assertEquals(expected = emptyMap(), actual = started(step = step))
        },
        // Parked.
        Case(row = Row.L60, given = whileParked, event = AudioEvent.Start) { step ->
            assertEquals(expected = Life.On, actual = step.state.life)
            assertEquals(expected = Link.Retrying(device = HEADSET.id, timer = 20, done = 0, tries = Tries.Call), actual = step.state.link)
            assertEquals(expected = listOf(SPEAKER.id), actual = selects(step = step))
            assertEquals(expected = mapOf(TimerKind.Retry to 1L), actual = started(step = step))
        },
        Case(row = Row.L61, given = whileParked, event = route(kind = AudioDeviceKind.Bluetooth)) { step ->
            assertEquals(expected = up, actual = step.state.link)
        },
        Case(row = Row.L63, given = whileParked, event = callStarts) { step ->
            assertEquals(expected = suspended, actual = step.state.link)
        },
        // Ignored on purpose.
        ignored(row = Row.LI, given = whileParked, event = closed),
        ignored(row = Row.LI, given = whileParked, event = route(kind = AudioDeviceKind.Earpiece)),
        ignored(row = Row.X5, given = whileUp, event = AudioEvent.LinkState(audio = AUDIO, report = LinkReport.Other)),
        ignored(row = Row.X3, given = whileUp, event = timer(kind = TimerKind.LinkClose, id = 8)),
        ignored(row = Row.X5, given = whileUp, event = focus(change = FocusChange.LossWithDuck)),
        ignored(row = Row.X5, given = whileUp, event = focus(change = FocusChange.Other)),
        ignored(row = Row.LI, given = whileUp, event = route(kind = AudioDeviceKind.Bluetooth)),
        ignored(row = Row.LI, given = whileOpening, event = route(kind = AudioDeviceKind.Earpiece)),
        ignored(row = Row.LI, given = whileRetrying, event = closed),
        ignored(row = Row.LI, given = whileReleased, event = closed),
        ignored(row = Row.LI, given = whileReleased.copy(link = released, route = AudioDeviceKind.Earpiece), event = route(kind = AudioDeviceKind.Earpiece)),
        ignored(row = Row.LI, given = inCall, event = closed),
        ignored(row = Row.LI, given = noHeadset, event = closed),
        ignored(row = Row.X1, given = AudioState(), event = AudioEvent.Choose(deviceId = null)),
        ignored(row = Row.X1, given = paused, event = AudioEvent.Choose(deviceId = null)),
        ignored(row = Row.X1, given = paused, event = AudioEvent.Devices(audio = 2, devices = ALL, selectedId = HEADSET.id)),
        ignored(row = Row.X1, given = paused, event = AudioEvent.Route(audio = 2, kind = AudioDeviceKind.Bluetooth)),
        ignored(row = Row.X1, given = AudioState(audio = AUDIO), event = route(kind = AudioDeviceKind.Bluetooth)),
        ignored(row = Row.X2, given = whileOpening.copy(audio = 2), event = route(kind = AudioDeviceKind.Bluetooth)),
        ignored(row = Row.X2, given = whileUp.copy(audio = 2), event = closed),
        ignored(row = Row.X3, given = whileOpening, event = timer(kind = TimerKind.LinkOpen, id = 4)),
        ignored(row = Row.X3, given = whileUp, event = timer(kind = TimerKind.Retry, id = 7)),
        ignored(row = Row.X3, given = whileUp, event = timer(kind = TimerKind.Keep, id = 9)),
        ignored(row = Row.X3, given = whileUp, event = timer(kind = TimerKind.Settle, id = 3)),
        ignored(row = Row.X3, given = whileUp.copy(settle = Settle(timer = 4, tries = Tries.Start)), event = timer(kind = TimerKind.Settle, id = 3)),
        ignored(row = Row.X3, given = whileReleased, event = timer(kind = TimerKind.Recent, id = 6)),
        ignored(row = Row.X3, given = whileUp, event = timer(kind = TimerKind.OtherRecording, id = 6)),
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

    /** The state with the numbers of the timers and of the audio removed: two such states act in the same way. */
    private fun shape(state: AudioState): AudioState = state.copy(
        life = if (state.life is Life.Kept) Life.Kept(timer = 0) else state.life,
        link = when (val link: Link = state.link) {
            is Link.Opening -> link.copy(timer = 0)
            is Link.Closing -> link.copy(timer = 0)
            is Link.Retrying -> link.copy(timer = 0)
            is Link.Released -> link.copy(recent = link.recent?.let { 0 })
            else -> link
        },
        audio = 0,
        settle = state.settle?.copy(timer = 0),
        call = state.call.copy(otherSince = state.call.otherSince?.let { 0 }),
        nextTimer = 0,
    )

    /** Each event that can come in the state: of the session, of the user, of the system, also late ones. */
    private fun alphabet(state: AudioState): List<AudioEvent> {
        val audio: Int = state.audio
        return listOf(
            AudioEvent.Start,
            AudioEvent.RoomLeft,
            AudioEvent.Stop,
            AudioEvent.Pause,
            AudioEvent.Choose(deviceId = null),
            AudioEvent.Choose(deviceId = HEADSET.id),
            AudioEvent.Choose(deviceId = SPEAKER.id),
            AudioEvent.Devices(audio = audio, devices = PHONE, selectedId = SPEAKER.id),
            AudioEvent.Devices(audio = audio, devices = ALL, selectedId = HEADSET.id),
            AudioEvent.Devices(audio = audio, devices = ALL, selectedId = SPEAKER.id),
            AudioEvent.Route(audio = audio, kind = AudioDeviceKind.Bluetooth),
            AudioEvent.Route(audio = audio, kind = AudioDeviceKind.Speaker),
            AudioEvent.LinkState(audio = audio, report = LinkReport.Closed),
            AudioEvent.Mode(audio = audio, mode = SystemMode.InCall),
            AudioEvent.Mode(audio = audio, mode = SystemMode.Normal),
            AudioEvent.FocusChanged(audio = audio, change = FocusChange.LossForATime),
            AudioEvent.FocusChanged(audio = audio, change = FocusChange.Gain),
            AudioEvent.FocusChanged(audio = audio, change = FocusChange.Loss),
            AudioEvent.Recordings(audio = audio, voice = 0),
            AudioEvent.OwnRecordings(audio = audio, running = 1),
            AudioEvent.OwnRecordings(audio = audio, running = 0),
            AudioEvent.OwnRecordings(audio = audio, running = 2),
            AudioEvent.OwnRecordings(audio = audio, running = 0, stopping = 1),
            AudioEvent.Recordings(audio = audio, voice = 1),
            AudioEvent.Recordings(audio = audio, voice = 2),
            AudioEvent.LinkState(audio = audio, report = LinkReport.Open),
            AudioEvent.LinkState(audio = audio, report = LinkReport.Other),
            // Events of an earlier start of the audio, and a timer of an earlier state.
            AudioEvent.Route(audio = audio - 1, kind = AudioDeviceKind.Bluetooth),
            AudioEvent.LinkState(audio = audio - 1, report = LinkReport.Closed),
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
        // While the voice is off, the app uses no device and waits only for the reports of a call.
        if (after.life is Life.Paused) {
            assertEquals(expected = Link.None, actual = link, message = where)
            assertEquals(expected = emptyList(), actual = after.devices, message = where)
            assertFalse(actual = shown.list.active, message = where)
            assertNull(actual = target(state = after), message = where)
            assertTrue(actual = timers(state = after).keys.all { it.kind == TimerKind.OtherRecording }, message = where)
        }
        if (event is AudioEvent.Pause) {
            assertEquals(expected = Life.Paused, actual = after.life, message = where)
            assertEquals(expected = before.choice, actual = after.choice, message = where)
        }
        // A choice that is not in the list has an end.
        if (after.choice != null && after.life !is Life.Paused) {
            assertTrue(actual = after.settle != null || after.devices.any { it.id == after.choice }, message = where)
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
            is Link.Closing -> assertTrue(actual = AudioTimer(kind = TimerKind.LinkClose, id = link.timer) in running, message = where)
            is Link.Retrying -> assertTrue(actual = AudioTimer(kind = TimerKind.Retry, id = link.timer) in running, message = where)
            is Link.Suspended -> assertTrue(actual = after.call.active, message = where)
            is Link.Released -> {
                val asked: Link = reduce(state = after, event = AudioEvent.Choose(deviceId = null)).state.link
                assertTrue(actual = asked is Link.Opening || asked is Link.Closing, message = "a selection does not open $where")
            }
            // The next room, a call or the end of the time without a room ends the wait.
            is Link.Parked -> {
                assertTrue(actual = after.life is Life.Kept, message = where)
                val joined: Link = reduce(state = after, event = AudioEvent.Start).state.link
                assertTrue(actual = joined is Link.Retrying, message = "the next room does not ask $where")
            }
            is Link.None, is Link.Up -> Unit
        }
        // Without a room no step gives the device up.
        if (before.life is Life.Kept && link is Link.Released) {
            val was: Link = before.link
            val before: Boolean = was is Link.Released || (was is Link.Suspended && !was.restore)
            assertTrue(actual = before, message = "the device is given up without a room $where")
        }
        // The source "another app records" changes only at the end of its timer, and the timer runs exactly
        // while the reports do not agree with the source.
        val call: Call = after.call
        if (after.life !is Life.Off) {
            assertEquals(expected = call.otherShows != call.otherRecords, actual = call.otherSince != null, message = where)
        }
        val ended: Boolean = event is AudioEvent.TimerEnded && event.timer.kind == TimerKind.OtherRecording
        val firstReading: Boolean = event is AudioEvent.Recordings && !before.call.recordingsRead
        // The facts of the system start again when the voice goes off or on.
        val sameStart: Boolean = before.audio == after.audio
        if (before.life !is Life.Off && after.life !is Life.Off && sameStart && !ended && !firstReading) {
            assertEquals(expected = before.call.otherRecords, actual = call.otherRecords, message = where)
        }
        // A loss of the focus with no end alone is no call: music does not stop the microphone.
        if (!after.call.phone && !after.call.otherRecords && after.call.focus != Focus.LostForATime) {
            assertFalse(actual = after.call.active, message = where)
        }
        // The app plays silence exactly while the audio is on without a room.
        val silence: List<Boolean> = step.effects.filterIsInstance<AudioEffect.KeepMode>().map { it.on }
        val kept: Boolean = after.life is Life.Kept
        assertEquals(expected = if (kept != (before.life is Life.Kept)) listOf(kept) else emptyList(), actual = silence, message = where)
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
            // The gate is closed during a call, and before the first reading of the recordings after the start.
            assertEquals(expected = !after.call.active && after.call.recordingsRead, actual = shown.gateOpen, message = where)
            if (event is AudioEvent.Recordings) {
                assertTrue(actual = after.call.recordingsRead, message = where)
            }
        }
        if (after.call.active || after.life is Life.Off || after.life is Life.Paused) {
            assertEquals(expected = emptyList(), actual = selections, message = where)
        }
        for (selected in selections) {
            assertTrue(actual = after.devices.any { it.id == selected }, message = where)
            // The app selects a Bluetooth device only for a link that opens or is up.
            if (selected == HEADSET.id) {
                assertTrue(actual = (link is Link.Opening || link is Link.Up) && link.device == selected, message = where)
            }
        }

        // After a try that failed, the app asks for the link only when no earlier link is busy.
        if ((before.link is Link.Retrying || before.link is Link.Released || before.link is Link.Closing) &&
            link is Link.Opening && link.device == before.link.device
        ) {
            assertFalse(actual = after.linkBusy, message = where)
        }

        // The shown device is the device in use.
        shown.list.selectedId?.let { id -> assertTrue(actual = after.devices.any { it.id == id }, message = where) }
        when (link) {
            is Link.Up -> {
                assertEquals(expected = link.device, actual = shown.list.selectedId, message = where)
                assertEquals(expected = link.device, actual = target(state = after), message = where)
                assertNull(actual = shown.list.waitingId, message = where)
            }
            is Link.Released -> {
                assertTrue(actual = shown.list.selectedId != link.device, message = where)
                assertEquals(expected = link.device, actual = shown.list.waitingId, message = where)
            }
            is Link.Closing, is Link.Retrying -> {
                assertTrue(actual = shown.list.selectedId != link.device, message = where)
                assertEquals(expected = link.device, actual = shown.list.waitingId, message = where)
            }
            is Link.Opening, is Link.Parked -> {
                assertTrue(actual = shown.list.selectedId != link.device, message = where)
                assertNull(actual = shown.list.waitingId, message = where)
            }
            is Link.None, is Link.Suspended -> Unit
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
        assertEquals(expected = 5.seconds, actual = LINK_OPEN_WAIT)
        assertEquals(expected = 3.seconds, actual = LINK_CLOSE_WAIT)
        assertEquals(expected = 3.seconds, actual = CALL_WINDOW)
        assertEquals(expected = listOf(1.seconds), actual = START_RESTORE_WAITS)
        assertEquals(expected = 500.milliseconds, actual = OTHER_RECORDING_WAIT)
        assertEquals(expected = listOf(1.seconds, 3.seconds, 6.seconds), actual = CALL_RESTORE_WAITS)
        assertEquals(expected = 60.seconds, actual = AUDIO_KEEP_MAX)
    }

    private companion object {
        const val EXPLORE_DEPTH: Int = 9
    }
}
