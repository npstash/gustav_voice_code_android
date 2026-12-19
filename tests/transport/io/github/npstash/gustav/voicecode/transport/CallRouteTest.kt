package io.github.npstash.gustav.voicecode.transport

import io.github.npstash.gustav.voicecode.core.ports.AppLog
import io.github.npstash.gustav.voicecode.core.ports.AudioDevice
import io.github.npstash.gustav.voicecode.core.ports.AudioDeviceKind
import io.github.npstash.gustav.voicecode.core.ports.AudioDeviceList
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest

private class WarningLog : AppLog {
    val warnings: MutableList<String> = mutableListOf()

    override fun debug(message: String) = Unit

    override fun info(message: String) = Unit

    override fun warning(message: String) {
        warnings += message
    }
}

private val SPEAKER: AudioDevice = AudioDevice(id = "Speaker:Speakerphone", name = "Speakerphone", kind = AudioDeviceKind.Speaker)
private val EARPIECE: AudioDevice = AudioDevice(id = "Earpiece:Earpiece", name = "Earpiece", kind = AudioDeviceKind.Earpiece)
private val WIRED: AudioDevice = AudioDevice(id = "Wired:Wired Headset", name = "Wired Headset", kind = AudioDeviceKind.Wired)
private val HEADSET: AudioDevice =
    AudioDevice(id = "Bluetooth:Headphones (BT)", name = "Headphones (BT)", kind = AudioDeviceKind.Bluetooth)
private val CAR: AudioDevice = AudioDevice(id = "Bluetooth:CAR", name = "CAR", kind = AudioDeviceKind.Bluetooth)

/** The time that the fake system needs to open a voice link, or to refuse it. */
private val LINK_TIME: Duration = 600.milliseconds

/**
 * The device switch and the system, as the log of an S23 with Android 16 shows them. The switch selects a
 * Bluetooth device when it connects, and answers each selection with its list. The system reports the real
 * route. A Bluetooth device gets the route only if its voice link opens.
 */
private class FakeSystem(private val scope: TestScope) {
    enum class Headset {
        /** The headset takes the voice link. */
        Here,

        /** The headset is at another host: it does not answer. */
        Away,

        /** The headset refuses the voice link at once. */
        Refuses,
    }

    val log: WarningLog = WarningLog()
    val lists: MutableList<AudioDeviceList> = mutableListOf()

    /** Each selection that the route sent, with its time in seconds. */
    val selections: MutableList<Pair<Double, String>> = mutableListOf()

    /** The starts and the ends of a call of the system, as the route reported them. */
    val calls: MutableList<Boolean> = mutableListOf()
    var headset: Headset = Headset.Here
    var devices: List<AudioDevice> = listOf(SPEAKER, EARPIECE)
    private var selected: String = SPEAKER.id

    /** The starts and the stops of the silence. */
    val silence: MutableList<Boolean> = mutableListOf()

    /** The recordings of other apps for voice communication. Android reports each change at once. */
    var otherRecordings: Int = 0
        set(value) {
            field = value
            reportRecordings()
        }

    /** The microphone switch of the user. */
    var micOn: Boolean = true
        set(value) {
            field = value
            recorder()
        }

    /** The report of Android of a change of the own recording comes before the report of the recorder. */
    var androidFirst: Boolean = false

    /** Android has a recording of the app in its list. */
    private var ownRecording: Boolean = false

    /** The room of the app, with its recorder. */
    private var room: RoomKey = RoomKey()

    /** The numbers of the starts of the device switch, and the number of its stops. */
    val starts: MutableList<Int> = mutableListOf()
    var stops: Int = 0

    /** The numbers of the starts of the listeners of the calls while the voice is off. */
    val watches: MutableList<Int> = mutableListOf()

    /** The number of the start of the audio whose listeners give the events of the system. */
    private var audio: Int = 0
    private var gateOpen: Boolean = true
    val machine: CallRoute = CallRoute(
        scope = scope.backgroundScope,
        log = log,
        switchOn = {
            audio = it
            starts += it
        },
        watch = {
            audio = it
            watches += it
        },
        switchOff = {
            stops += 1
            reports.audioEnded()
        },
        select = { deviceId -> onSelect(deviceId = deviceId) },
        keepMode = { on -> silence += on },
        show = { view ->
            lists += view.list
            if (view.gateOpen != gateOpen) {
                gateOpen = view.gateOpen
                calls += !gateOpen
                recorder()
            }
        },
    )

    /** The events of the system and of the user, as the audio devices of the app give them to the machine. */
    inner class Events {
        fun onDevices(devices: List<AudioDevice>, selectedId: String?) =
            machine.send(event = AudioEvent.Devices(audio = audio, devices = devices, selectedId = selectedId))

        fun onRoute(kind: AudioDeviceKind?) = machine.send(event = AudioEvent.Route(audio = audio, kind = kind))

        fun onLinkOpen() = machine.send(event = AudioEvent.LinkState(audio = audio, report = LinkReport.Open))

        fun onLinkClosed() = machine.send(event = AudioEvent.LinkState(audio = audio, report = LinkReport.Closed))

        fun onModeCall(active: Boolean) = machine.send(
            event = AudioEvent.Mode(audio = audio, mode = if (active) SystemMode.InCall else SystemMode.Normal),
        )

        fun onFocus(change: FocusChange) = machine.send(event = AudioEvent.FocusChanged(audio = audio, change = change))

        fun onFocusCall(active: Boolean) = onFocus(change = if (active) FocusChange.LossForATime else FocusChange.Gain)

        fun onOwnRecording(active: Boolean) = reports.ownRecording(room = room, running = active)

        /** The user taps the Bluetooth device in the list. */
        fun use() = choose(deviceId = list.devices.firstOrNull { it.kind == AudioDeviceKind.Bluetooth }?.id ?: HEADSET.id)

        fun choose(deviceId: String?) = machine.send(event = AudioEvent.Choose(deviceId = deviceId))
    }

    val route: Events = Events()

    /** The real class of the audio devices for the reports of the recordings. */
    private val reports: RecordingReports = RecordingReports(send = { event -> machine.send(event = event) }).also {
        it.roomStarted(room = room)
    }

    val list: AudioDeviceList
        get() = lists.last()

    val now: Double
        get() = scope.testScheduler.currentTime / 1000.0

    /** The names of the selections since the last call. */
    fun newSelections(): List<String> = selections.map { it.second }.also { selections.clear() }

    /** The user switches the voice off. The listeners of the calls give the state of the system. */
    fun pause() {
        machine.send(event = AudioEvent.Pause)
        route.onModeCall(active = false)
        reports.audioStarted(audio = audio, voice = listed())
    }

    fun start() {
        machine.send(event = AudioEvent.Start)
        route.onModeCall(active = false)
        reports.audioStarted(audio = audio, voice = listed())
        route.onRoute(kind = AudioDeviceKind.Speaker)
        route.onDevices(devices = devices, selectedId = selected)
        recorder()
    }

    /**
     * The recorder of the SDK, as the log of the S23 shows it: it runs only while the track is not muted. The
     * session mutes the track while the voice gate is closed or the microphone switch is off. The recorder and
     * Android report a change some time after it, in one of two orders.
     */
    private fun recorder() {
        val on: Boolean = gateOpen && micOn
        scope.backgroundScope.launch {
            delay(duration = 50.milliseconds)
            if (on == ownRecording) {
                return@launch
            }
            ownRecording = on
            if (androidFirst) reportRecordings() else route.onOwnRecording(active = on)
            delay(duration = 100.milliseconds)
            if (androidFirst) route.onOwnRecording(active = ownRecording) else reportRecordings()
        }
    }

    /** The recordings of all apps that Android has in its list at this time. */
    private fun listed(): Int = otherRecordings + if (ownRecording) 1 else 0

    /** The report of Android. */
    private fun reportRecordings() = reports.recordings(voice = listed())

    /**
     * The app leaves its room while the recorder runs, and the recorder does not stop: Android still has its
     * recording. The next room has a new recorder. Gives the room that ended.
     */
    fun leaveRoomWithARecorderThatDoesNotStop(): RoomKey {
        val ended: RoomKey = room
        reports.roomEnded(room = ended)
        room = RoomKey().also { reports.roomStarted(room = it) }
        return ended
    }

    /** The recorder of a room that ended stops at last. */
    fun lateStop(ended: RoomKey) {
        ownRecording = false
        reports.ownRecording(room = ended, running = false)
        reportRecordings()
    }

    /** Android removes the recording of a recorder whose stop the app never gets. */
    fun recordingGoneWithNoStop() {
        ownRecording = false
        reportRecordings()
    }

    /** The profile of a Bluetooth device connects: the switch selects the device and asks for the voice link. */
    fun connect(device: AudioDevice) {
        devices = devices + device
        selected = device.id
        route.onDevices(devices = devices, selectedId = selected)
        openLink()
    }

    /** The profile of the device disconnects: the switch goes to the speaker. */
    fun disconnect(device: AudioDevice) {
        devices = devices - device
        selected = SPEAKER.id
        route.onDevices(devices = devices, selectedId = selected)
        route.onRoute(kind = AudioDeviceKind.Speaker)
    }

    /** The voice link closes and the profile stays connected. The system goes to the earpiece and removes no device. */
    fun closeLink() {
        route.onRoute(kind = AudioDeviceKind.Earpiece)
        route.onLinkClosed()
    }

    private fun onSelect(deviceId: String) {
        selections += now to deviceId
        selected = deviceId
        val device: AudioDevice = devices.first { it.id == deviceId }
        scope.backgroundScope.launch {
            route.onDevices(devices = devices, selectedId = deviceId)
            if (device.kind == AudioDeviceKind.Bluetooth) openLink() else route.onRoute(kind = device.kind)
        }
    }

    private fun openLink() {
        val answer: Headset = headset
        scope.backgroundScope.launch {
            delay(duration = LINK_TIME)
            when (answer) {
                Headset.Here -> route.onRoute(kind = AudioDeviceKind.Bluetooth)
                Headset.Refuses -> route.onLinkClosed()
                Headset.Away -> Unit
            }
        }
    }
}

class CallRouteTest {
    private fun TestScope.started(): FakeSystem {
        val system = FakeSystem(scope = this)
        system.start()
        // The gate is closed from the start of the audio until the first number of the recordings.
        assertEquals(expected = listOf(true, false), actual = system.calls)
        system.calls.clear()
        runCurrent()
        return system
    }

    /** A system with the headset in use, some time after the start of the audio. */
    private fun TestScope.withHeadset(): FakeSystem {
        val system: FakeSystem = started()
        system.connect(device = HEADSET)
        advanceTimeBy(delayTime = 5.seconds)
        assertEquals(expected = HEADSET.id, actual = system.list.selectedId)
        assertNull(actual = system.list.waitingId)
        system.newSelections()
        return system
    }

    /** The headset is in use again, and the app made no selection after it. */
    private fun TestScope.assertInUse(system: FakeSystem) {
        assertEquals(expected = HEADSET.id, actual = system.list.selectedId)
        assertNull(actual = system.list.waitingId)
        system.newSelections()
        advanceTimeBy(delayTime = 10.minutes)
        assertEquals(expected = emptyList(), actual = system.newSelections())
    }

    @Test
    fun aHeadsetThatTheUserMovesAwayIsLeftAloneUntilItConnectsAgain() = runTest {
        // The order of the log of the S23 with the version 0.1.1, without the try of that version.
        val system: FakeSystem = started()
        assertEquals(expected = SPEAKER.id, actual = system.list.selectedId)
        system.connect(device = HEADSET)
        runCurrent()
        // Until the voice link is open, the call is on the speaker. No line about a missing link shows.
        assertEquals(expected = SPEAKER.id, actual = system.list.selectedId)
        assertNull(actual = system.list.waitingId)
        advanceTimeBy(delayTime = 2.seconds)
        assertEquals(expected = HEADSET.id, actual = system.list.selectedId)
        assertEquals(expected = emptyList(), actual = system.newSelections())

        // The user moves the headphones to the PC with their button: only the voice link closes.
        advanceTimeBy(delayTime = 60.seconds)
        val closed: Double = system.now
        system.headset = FakeSystem.Headset.Away
        system.closeLink()
        runCurrent()
        assertEquals(expected = listOf(closed to SPEAKER.id), actual = system.selections)
        assertEquals(expected = SPEAKER.id, actual = system.list.selectedId)
        assertEquals(expected = HEADSET.id, actual = system.list.waitingId)
        assertEquals(expected = listOf(SPEAKER, EARPIECE, HEADSET), actual = system.list.devices)
        assertTrue(actual = system.log.warnings.single().contains(other = "closed while the device stays connected"))
        // The app leaves the headphones alone.
        advanceTimeBy(delayTime = 3.seconds)
        assertEquals(expected = 1, actual = system.selections.size)

        // The headphones disconnect completely. 15 s later the user moves them back: they connect.
        system.disconnect(device = HEADSET)
        advanceTimeBy(delayTime = 15.seconds)
        assertEquals(expected = 1, actual = system.selections.size)
        assertNull(actual = system.list.waitingId)
        system.headset = FakeSystem.Headset.Here
        system.connect(device = HEADSET)
        advanceTimeBy(delayTime = 2.seconds)
        assertInUse(system = system)
        assertEquals(expected = emptyList(), actual = system.calls)
    }

    @Test
    fun aHeadsetThatStaysConnectedWaitsForTheUser() = runTest {
        // The order of the log of the S23 with the version 0.1.0: the profile stays, and no event shows the return.
        val system: FakeSystem = withHeadset()
        system.headset = FakeSystem.Headset.Away
        system.closeLink()
        advanceTimeBy(delayTime = 30.minutes)
        assertEquals(expected = listOf(SPEAKER.id), actual = system.newSelections())
        assertEquals(expected = SPEAKER.id, actual = system.list.selectedId)
        assertEquals(expected = HEADSET.id, actual = system.list.waitingId)

        // The headphones are back at the phone. The user asks for them with the action of the view.
        system.headset = FakeSystem.Headset.Here
        system.route.use()
        runCurrent()
        assertEquals(expected = listOf(HEADSET.id), actual = system.newSelections())
        advanceTimeBy(delayTime = 1.seconds)
        assertInUse(system = system)

        // The user asks while the headphones are away: one try, then the speaker again, and no other try.
        system.headset = FakeSystem.Headset.Away
        system.closeLink()
        advanceTimeBy(delayTime = 1.minutes)
        system.newSelections()
        system.route.use()
        advanceTimeBy(delayTime = 30.minutes)
        assertEquals(expected = listOf(HEADSET.id, SPEAKER.id), actual = system.newSelections())
        assertEquals(expected = HEADSET.id, actual = system.list.waitingId)

        // A selection in the view Devices, of the device or of the automatic order, asks in the same way.
        system.headset = FakeSystem.Headset.Here
        system.route.choose(deviceId = HEADSET.id)
        runCurrent()
        assertEquals(expected = listOf(HEADSET.id), actual = system.newSelections())
        advanceTimeBy(delayTime = 1.seconds)
        assertInUse(system = system)
        system.closeLink()
        advanceTimeBy(delayTime = 1.minutes)
        system.newSelections()
        system.route.choose(deviceId = null)
        runCurrent()
        assertEquals(expected = listOf(HEADSET.id), actual = system.newSelections())
        advanceTimeBy(delayTime = 1.seconds)
        assertInUse(system = system)

        // The system reports the link open by itself: the app uses the headphones.
        system.closeLink()
        advanceTimeBy(delayTime = 1.minutes)
        system.newSelections()
        system.route.onRoute(kind = AudioDeviceKind.Bluetooth)
        runCurrent()
        assertEquals(expected = listOf(HEADSET.id), actual = system.newSelections())
        assertInUse(system = system)

        // The action changes nothing while the link is open, and a device that is not in the list is not selected.
        system.route.use()
        system.route.choose(deviceId = "Bluetooth:Other")
        runCurrent()
        assertEquals(expected = emptyList(), actual = system.newSelections())
    }

    @Test
    fun aHeadsetThatReallyDisconnectsGivesTheNextDevice() = runTest {
        // The profile disconnects while the link is open.
        val open: FakeSystem = withHeadset()
        open.disconnect(device = HEADSET)
        advanceTimeBy(delayTime = 5.minutes)
        assertEquals(expected = emptyList(), actual = open.newSelections())
        assertEquals(expected = SPEAKER.id, actual = open.list.selectedId)
        assertNull(actual = open.list.waitingId)
        assertEquals(expected = listOf(SPEAKER, EARPIECE), actual = open.list.devices)

        // The profile disconnects while the link is closed. A wired headset is the next device of the order.
        val waiting: FakeSystem = withHeadset()
        waiting.devices = waiting.devices + WIRED
        waiting.route.onDevices(devices = waiting.devices, selectedId = HEADSET.id)
        waiting.headset = FakeSystem.Headset.Away
        waiting.closeLink()
        runCurrent()
        assertEquals(expected = listOf(WIRED.id), actual = waiting.newSelections())
        assertEquals(expected = WIRED.id, actual = waiting.list.selectedId)
        waiting.devices = waiting.devices - HEADSET
        waiting.route.onDevices(devices = waiting.devices, selectedId = WIRED.id)
        advanceTimeBy(delayTime = 5.minutes)
        assertEquals(expected = emptyList(), actual = waiting.newSelections())
        assertEquals(expected = WIRED.id, actual = waiting.list.selectedId)
        assertNull(actual = waiting.list.waitingId)
    }

    @Test
    fun aCarKitWhoseVoiceLinkDoesNotOpenGivesTheSpeakerAndWaitsForTheUser() = runTest {
        val system: FakeSystem = started()
        advanceTimeBy(delayTime = 5.seconds)
        // The car connects its hands-free profile, and it refuses the voice link.
        system.headset = FakeSystem.Headset.Refuses
        system.connect(device = CAR)
        advanceTimeBy(delayTime = 5.minutes)
        assertEquals(expected = listOf(SPEAKER.id), actual = system.newSelections())
        assertEquals(expected = SPEAKER.id, actual = system.list.selectedId)
        assertEquals(expected = CAR.id, actual = system.list.waitingId)
        assertTrue(actual = system.log.warnings.single().contains(other = "did not open"))

        // A car that does not answer: the wait for the link ends after 5 s.
        system.headset = FakeSystem.Headset.Away
        val asked: Double = system.now
        system.route.use()
        advanceTimeBy(delayTime = 5.minutes)
        assertEquals(expected = listOf(asked to CAR.id, asked + 5.0 to SPEAKER.id), actual = system.selections)
        system.newSelections()

        system.headset = FakeSystem.Headset.Here
        system.route.use()
        advanceTimeBy(delayTime = 1.seconds)
        assertEquals(expected = listOf(CAR.id), actual = system.newSelections())
        assertEquals(expected = CAR.id, actual = system.list.selectedId)
        assertNull(actual = system.list.waitingId)
    }

    @Test
    fun aCarThatReportsItsRouteLateIsUsed() = runTest {
        // The times of the log of the S23 with a car: the link opens after 0.92 s, the route shows it after 2.35 s.
        val system: FakeSystem = started()
        advanceTimeBy(delayTime = 5.seconds)
        system.headset = FakeSystem.Headset.Away
        system.connect(device = CAR)
        advanceTimeBy(delayTime = 920.milliseconds)
        system.route.onLinkOpen()
        advanceTimeBy(delayTime = 1430.milliseconds)
        system.route.onRoute(kind = AudioDeviceKind.Bluetooth)
        runCurrent()
        assertEquals(expected = CAR.id, actual = system.list.selectedId)
        assertNull(actual = system.list.waitingId)
        advanceTimeBy(delayTime = 10.minutes)
        assertEquals(expected = emptyList(), actual = system.newSelections())

        // The user selects the speaker and the car again at once, before the link of the car is closed.
        system.route.choose(deviceId = SPEAKER.id)
        advanceTimeBy(delayTime = 500.milliseconds)
        system.route.use()
        advanceTimeBy(delayTime = 1.seconds)
        assertEquals(expected = listOf(SPEAKER.id), actual = system.newSelections())
        system.route.onLinkClosed()
        runCurrent()
        assertEquals(expected = listOf(CAR.id), actual = system.newSelections())

        // This time the link opens after 4 s and the route shows it 4 s later: the open link starts the wait again.
        advanceTimeBy(delayTime = 4.seconds)
        system.route.onLinkOpen()
        advanceTimeBy(delayTime = 4.seconds)
        system.route.onRoute(kind = AudioDeviceKind.Bluetooth)
        runCurrent()
        assertEquals(expected = CAR.id, actual = system.list.selectedId)
        assertEquals(expected = emptyList(), actual = system.newSelections())
    }

    @Test
    fun anOpenLinkWithNoRouteEndsTheWaitOneTime() = runTest {
        // The link opens, the route never shows it, and the link never closes.
        val system: FakeSystem = started()
        advanceTimeBy(delayTime = 5.seconds)
        system.headset = FakeSystem.Headset.Away
        val asked: Double = system.now
        system.connect(device = CAR)
        advanceTimeBy(delayTime = 1.seconds)
        system.route.onLinkOpen()
        advanceTimeBy(delayTime = 1.seconds)
        system.route.onLinkOpen()
        advanceTimeBy(delayTime = 5.minutes)
        assertEquals(expected = listOf(asked + 6.0 to SPEAKER.id), actual = system.selections)
        assertEquals(expected = CAR.id, actual = system.list.waitingId)
        // The app waits 3 s for the report of the end, then it asks.
        system.newSelections()
        val again: Double = system.now
        system.route.use()
        advanceTimeBy(delayTime = 4.seconds)
        assertEquals(expected = listOf(again + 3.0 to CAR.id), actual = system.selections)
    }

    @Test
    fun afterACallTheAppUsesTheHeadsetAgain() = runTest {
        val system: FakeSystem = withHeadset()
        // The phone call takes the voice link, moves between the devices, and closes the link at its end.
        system.route.onModeCall(active = true)
        assertEquals(expected = listOf(true), actual = system.calls)
        system.closeLink()
        system.route.onRoute(kind = AudioDeviceKind.Bluetooth)
        system.route.onRoute(kind = AudioDeviceKind.Earpiece)
        system.route.use()
        advanceTimeBy(delayTime = 3.minutes)
        assertEquals(expected = emptyList(), actual = system.newSelections())

        // The call ends: the speaker at once, and the headset 1 s later.
        val ended: Double = system.now
        system.route.onModeCall(active = false)
        advanceTimeBy(delayTime = 2.seconds)
        assertEquals(expected = listOf(true, false), actual = system.calls)
        assertEquals(expected = listOf(ended to SPEAKER.id, ended + 1.0 to HEADSET.id), actual = system.selections)
        assertInUse(system = system)

        // A call that keeps the link open changes nothing.
        system.route.onModeCall(active = true)
        advanceTimeBy(delayTime = 1.minutes)
        system.route.onModeCall(active = false)
        assertInUse(system = system)

        // The link closes 2 s after the end of a call: the call is the cause.
        system.route.onModeCall(active = true)
        advanceTimeBy(delayTime = 1.minutes)
        system.route.onModeCall(active = false)
        advanceTimeBy(delayTime = 2.seconds)
        val late: Double = system.now
        system.closeLink()
        advanceTimeBy(delayTime = 2.seconds)
        assertEquals(expected = listOf(late to SPEAKER.id, late + 1.0 to HEADSET.id), actual = system.selections)
        assertInUse(system = system)
    }

    @Test
    fun theTriesAfterACallAreLimited() = runTest {
        val system: FakeSystem = withHeadset()
        system.route.onModeCall(active = true)
        system.headset = FakeSystem.Headset.Away
        system.closeLink()
        advanceTimeBy(delayTime = 1.minutes)
        val ended: Double = system.now
        system.route.onModeCall(active = false)
        advanceTimeBy(delayTime = 30.minutes)
        // Three tries: 1 s after the end, then 3 s and 6 s after a try that did not open the link in 5 s.
        assertEquals(
            expected = listOf(1.0, 9.0, 20.0),
            actual = system.selections.filter { it.second == HEADSET.id }.map { it.first - ended },
        )
        assertEquals(
            expected = listOf(0.0, 6.0, 14.0, 25.0),
            actual = system.selections.filter { it.second == SPEAKER.id }.map { it.first - ended },
        )
        assertEquals(expected = SPEAKER.id, actual = system.list.selectedId)
        assertEquals(expected = HEADSET.id, actual = system.list.waitingId)
        // The user can ask for the headset then.
        system.newSelections()
        system.headset = FakeSystem.Headset.Here
        system.route.use()
        advanceTimeBy(delayTime = 1.seconds)
        assertInUse(system = system)
    }

    @Test
    fun aLinkThatClosesAMomentBeforeTheCallIsRestoredAfterIt() = runTest {
        // The link closes 1 s before the system reports the call.
        val system: FakeSystem = withHeadset()
        system.closeLink()
        advanceTimeBy(delayTime = 1.seconds)
        assertEquals(expected = listOf(SPEAKER.id), actual = system.newSelections())
        system.route.onModeCall(active = true)
        advanceTimeBy(delayTime = 1.minutes)
        val ended: Double = system.now
        system.route.onModeCall(active = false)
        advanceTimeBy(delayTime = 2.seconds)
        assertEquals(expected = listOf(ended + 1.0 to HEADSET.id), actual = system.selections)
        assertInUse(system = system)

        // The user moved the headphones away 10 s before a call: the call is not the cause.
        system.headset = FakeSystem.Headset.Away
        system.closeLink()
        advanceTimeBy(delayTime = 10.seconds)
        system.newSelections()
        system.route.onModeCall(active = true)
        advanceTimeBy(delayTime = 1.minutes)
        system.route.onModeCall(active = false)
        advanceTimeBy(delayTime = 10.minutes)
        assertEquals(expected = emptyList(), actual = system.newSelections())
        assertEquals(expected = HEADSET.id, actual = system.list.waitingId)

        // The user asks for the headphones during a call: the app uses them after it.
        system.headset = FakeSystem.Headset.Here
        system.route.onModeCall(active = true)
        system.route.use()
        advanceTimeBy(delayTime = 1.minutes)
        assertEquals(expected = emptyList(), actual = system.newSelections())
        system.route.onModeCall(active = false)
        advanceTimeBy(delayTime = 2.seconds)
        assertEquals(expected = listOf(HEADSET.id), actual = system.newSelections())
        assertInUse(system = system)
    }

    @Test
    fun aDeviceThatIsGoneAtTheEndOfTheCallGivesTheNextDevice() = runTest {
        val system: FakeSystem = withHeadset()
        system.devices = system.devices + WIRED
        system.route.onDevices(devices = system.devices, selectedId = HEADSET.id)
        system.route.onModeCall(active = true)
        // The call moves to the phone, and the headset goes off.
        system.devices = system.devices - HEADSET
        system.route.onDevices(devices = system.devices, selectedId = WIRED.id)
        system.route.onRoute(kind = AudioDeviceKind.Earpiece)
        advanceTimeBy(delayTime = 1.minutes)
        assertEquals(expected = emptyList(), actual = system.newSelections())
        system.route.onModeCall(active = false)
        system.route.onRoute(kind = AudioDeviceKind.Wired)
        advanceTimeBy(delayTime = 10.minutes)
        assertEquals(expected = emptyList(), actual = system.newSelections())
        assertEquals(expected = WIRED.id, actual = system.list.selectedId)
        assertNull(actual = system.list.waitingId)

        // A car that connects during a call is used after it.
        val car: FakeSystem = started()
        car.route.onModeCall(active = true)
        car.devices = car.devices + CAR
        car.route.onDevices(devices = car.devices, selectedId = SPEAKER.id)
        advanceTimeBy(delayTime = 1.minutes)
        assertEquals(expected = emptyList(), actual = car.newSelections())
        car.route.onModeCall(active = false)
        advanceTimeBy(delayTime = 2.seconds)
        assertEquals(expected = listOf(CAR.id), actual = car.newSelections())
        assertEquals(expected = CAR.id, actual = car.list.selectedId)
    }

    @Test
    fun aCallOfAnotherAppThatTakesTheAudioFocusIsACall() = runTest {
        val system: FakeSystem = withHeadset()
        // The focus goes away before the audio mode, and comes back after it.
        system.route.onFocusCall(active = true)
        system.route.onModeCall(active = true)
        system.closeLink()
        advanceTimeBy(delayTime = 1.minutes)
        system.route.onModeCall(active = false)
        advanceTimeBy(delayTime = 10.seconds)
        assertEquals(expected = listOf(true), actual = system.calls)
        assertEquals(expected = emptyList(), actual = system.newSelections())
        val ended: Double = system.now
        system.route.onFocusCall(active = false)
        advanceTimeBy(delayTime = 2.seconds)
        assertEquals(expected = listOf(true, false), actual = system.calls)
        assertEquals(expected = listOf(ended to SPEAKER.id, ended + 1.0 to HEADSET.id), actual = system.selections)
        assertInUse(system = system)

        // A choice of the user during a call goes to the device switch at the end of the call.
        system.route.onModeCall(active = true)
        system.route.choose(deviceId = EARPIECE.id)
        advanceTimeBy(delayTime = 1.minutes)
        assertEquals(expected = emptyList(), actual = system.newSelections())
        system.route.onModeCall(active = false)
        runCurrent()
        assertEquals(expected = listOf(EARPIECE.id), actual = system.newSelections())

        // The end of the audio during a call ends the call for the app.
        system.route.onFocusCall(active = true)
        system.machine.send(event = AudioEvent.Stop)
        assertFalse(actual = system.calls.last())
    }

    @Test
    fun theUserCanSelectAnotherDeviceThanTheBluetoothDevice() = runTest {
        val system: FakeSystem = withHeadset()
        system.route.choose(deviceId = EARPIECE.id)
        runCurrent()
        assertEquals(expected = listOf(EARPIECE.id), actual = system.newSelections())
        assertEquals(expected = EARPIECE.id, actual = system.list.selectedId)
        assertNull(actual = system.list.waitingId)
        advanceTimeBy(delayTime = 5.minutes)
        assertEquals(expected = emptyList(), actual = system.newSelections())

        // The automatic order goes back to the headset and opens its link.
        system.route.choose(deviceId = null)
        runCurrent()
        assertEquals(expected = listOf(HEADSET.id), actual = system.newSelections())
        advanceTimeBy(delayTime = 1.seconds)
        assertEquals(expected = HEADSET.id, actual = system.list.selectedId)
    }

    @Test
    fun theOrderOfTheLogOfTheVersion013AtARejoinKeepsTheHeadset() = runTest {
        // The log of the S23 of 23:20: the audio starts again 0.4 s after the end of the audio before. The end
        // of the old voice link comes 378 ms after the start, the devices 25 ms later, and 57 ms after them the
        // next event. The user did not move the headphones.
        val before = FakeSystem(scope = this)
        before.start()
        advanceTimeBy(delayTime = 378.milliseconds)
        before.route.onLinkClosed()
        advanceTimeBy(delayTime = 25.milliseconds)
        before.connect(device = HEADSET)
        advanceTimeBy(delayTime = 57.milliseconds)
        // A second end of the old link directly after the selection of the headset.
        before.route.onLinkClosed()
        advanceTimeBy(delayTime = 2.seconds)
        assertEquals(expected = emptyList(), actual = before.selections)
        assertEquals(expected = emptyList(), actual = before.log.warnings)
        assertInUse(system = before)

        // The same order, and the system shows the route of the old link before its end.
        val after = FakeSystem(scope = this)
        after.start()
        advanceTimeBy(delayTime = 378.milliseconds)
        after.route.onLinkClosed()
        advanceTimeBy(delayTime = 25.milliseconds)
        after.connect(device = HEADSET)
        advanceTimeBy(delayTime = 57.milliseconds)
        after.route.onRoute(kind = AudioDeviceKind.Bluetooth)
        val closed: Double = after.now
        after.route.onRoute(kind = AudioDeviceKind.Speaker)
        after.route.onLinkClosed()
        advanceTimeBy(delayTime = 3.seconds)
        // The app does not leave the headset alone: a try is planned. The link that the device switch asked for
        // at the start opens 0.6 s after its selection, before the try: the app uses the headset from then.
        assertEquals(expected = listOf(closed to SPEAKER.id, closed + 0.543 to HEADSET.id), actual = after.selections)
        assertEquals(expected = 1, actual = after.log.warnings.size)
        assertTrue(actual = after.log.warnings.single().contains(other = "A try follows in 1 s"))
        assertInUse(system = after)
    }

    @Test
    fun aLinkThatDoesNotOpenAtTheStartOfTheAudioGetsOneNewTry() = runTest {
        // The headphones are at another host when the app connects.
        val away: FakeSystem = started()
        away.headset = FakeSystem.Headset.Away
        away.connect(device = HEADSET)
        advanceTimeBy(delayTime = 30.minutes)
        // The device switch selected the headset at the start. Each ask waits 5 s; the new one comes after 1 s.
        assertEquals(expected = listOf(6.0), actual = away.selections.filter { it.second == HEADSET.id }.map { it.first })
        assertEquals(expected = listOf(5.0, 11.0), actual = away.selections.filter { it.second == SPEAKER.id }.map { it.first })
        assertEquals(expected = SPEAKER.id, actual = away.list.selectedId)
        assertEquals(expected = HEADSET.id, actual = away.list.waitingId)
        assertTrue(actual = away.log.warnings.last().contains(other = "until the user asks"))

        // A headset that refuses the link at the start and takes it at the new try.
        val late: FakeSystem = started()
        val start: Double = late.now
        late.headset = FakeSystem.Headset.Refuses
        late.connect(device = HEADSET)
        advanceTimeBy(delayTime = 5500.milliseconds)
        assertEquals(expected = listOf(start + 5.0 to SPEAKER.id), actual = late.selections)
        late.headset = FakeSystem.Headset.Here
        advanceTimeBy(delayTime = 2.seconds)
        assertEquals(expected = listOf(start + 5.0 to SPEAKER.id, start + 6.0 to HEADSET.id), actual = late.selections)
        assertInUse(system = late)
    }

    @Test
    fun aLateReportOfTheTryBeforeDoesNotEndTheAskOfTheUser() = runTest {
        val system: FakeSystem = started()
        system.headset = FakeSystem.Headset.Away
        system.connect(device = HEADSET)
        advanceTimeBy(delayTime = 12.seconds)
        assertEquals(expected = HEADSET.id, actual = system.list.waitingId)
        system.newSelections()
        // The headphones are back. The report of the end of the try before comes after the tap.
        system.headset = FakeSystem.Headset.Here
        system.route.use()
        advanceTimeBy(delayTime = 200.milliseconds)
        system.route.onLinkClosed()
        runCurrent()
        assertNull(actual = system.list.waitingId)
        advanceTimeBy(delayTime = 1.seconds)
        assertEquals(expected = listOf(HEADSET.id), actual = system.newSelections())
        assertInUse(system = system)
    }

    @Test
    fun aHeadsetThatTheUserTakesAwayAfterACallIsLeftAlone() = runTest {
        val system: FakeSystem = withHeadset()
        system.route.onModeCall(active = true)
        system.closeLink()
        advanceTimeBy(delayTime = 1.minutes)
        system.route.onModeCall(active = false)
        advanceTimeBy(delayTime = 2.seconds)
        assertEquals(expected = HEADSET.id, actual = system.list.selectedId)
        system.newSelections()
        // The user moves the headphones to another host 2 s after the end of the call.
        system.headset = FakeSystem.Headset.Away
        system.closeLink()
        advanceTimeBy(delayTime = 10.minutes)
        assertEquals(expected = listOf(SPEAKER.id), actual = system.newSelections())
        assertEquals(expected = HEADSET.id, actual = system.list.waitingId)
    }

    @Test
    fun aCallThatClosesTheLinkWithNoReportOfTheRouteStillGivesTheHeadsetBack() = runTest {
        val system: FakeSystem = withHeadset()
        system.route.onModeCall(active = true)
        // Only the report of the closed link comes in the call: the route still says Bluetooth.
        system.route.onLinkClosed()
        advanceTimeBy(delayTime = 1.minutes)
        val ended: Double = system.now
        system.route.onModeCall(active = false)
        advanceTimeBy(delayTime = 2.seconds)
        assertEquals(expected = listOf(ended to SPEAKER.id, ended + 1.0 to HEADSET.id), actual = system.selections)
        assertInUse(system = system)
    }

    @Test
    fun withoutARoomTheAppKeepsTheAudioModeAndTheHeadset() = runTest {
        // The log of the S23 of 2026-12-16: 10 s after the end of the room Android took the mode and the link.
        val system: FakeSystem = withHeadset()
        system.machine.send(event = AudioEvent.RoomLeft)
        assertEquals(expected = listOf(true), actual = system.silence)
        advanceTimeBy(delayTime = 10.seconds)
        system.closeLink()
        advanceTimeBy(delayTime = 25.seconds)
        // The user did not move the headphones: the app does not give them up, and it selects nothing.
        assertEquals(expected = emptyList(), actual = system.newSelections())
        assertNull(actual = system.list.waitingId)
        // The next room asks for the link again, as after a call.
        val joined: Double = system.now
        system.machine.send(event = AudioEvent.Start)
        assertEquals(expected = listOf(true, false), actual = system.silence)
        advanceTimeBy(delayTime = 2.seconds)
        assertEquals(expected = listOf(joined to SPEAKER.id, joined + 1.0 to HEADSET.id), actual = system.selections)
        assertInUse(system = system)

        // The end of the time without a room stops the silence too.
        system.machine.send(event = AudioEvent.RoomLeft)
        advanceTimeBy(delayTime = 61.seconds)
        assertEquals(expected = listOf(true, false, true, false), actual = system.silence)
    }

    @Test
    fun aLossOfTheFocusWithNoEndIsACallOnlyWhileAnotherAppRecords() = runTest {
        val system: FakeSystem = withHeadset()
        // A music player takes the focus: the microphone and the headset stay.
        system.route.onFocus(change = FocusChange.Loss)
        advanceTimeBy(delayTime = 1.minutes)
        assertEquals(expected = emptyList(), actual = system.calls)
        assertEquals(expected = emptyList(), actual = system.newSelections())

        // Another app starts a call: it takes the focus for a time, then with no end, and it records.
        system.route.onFocus(change = FocusChange.Gain)
        system.route.onFocus(change = FocusChange.LossForATime)
        system.otherRecordings = 1
        advanceTimeBy(delayTime = 1.seconds)
        system.route.onFocus(change = FocusChange.Loss)
        advanceTimeBy(delayTime = 1.minutes)
        assertEquals(expected = listOf(true), actual = system.calls)
        // The other app records no more: the call is over.
        system.otherRecordings = 0
        advanceTimeBy(delayTime = 600.milliseconds)
        assertEquals(expected = listOf(true, false), actual = system.calls)

        // A call that runs when the audio starts: its recording shows it at once, and the gate did not open.
        system.machine.send(event = AudioEvent.Stop)
        system.calls.clear()
        system.otherRecordings = 1
        system.start()
        assertEquals(expected = listOf(true), actual = system.calls)
        advanceTimeBy(delayTime = 1.minutes)
        assertEquals(expected = listOf(true), actual = system.calls)
        // Its end has the wait, as each later change.
        system.otherRecordings = 0
        advanceTimeBy(delayTime = 400.milliseconds)
        assertEquals(expected = listOf(true), actual = system.calls)
        advanceTimeBy(delayTime = 200.milliseconds)
        assertEquals(expected = listOf(true, false), actual = system.calls)

        // The first start of the audio with a call of another app: the same.
        val late = FakeSystem(scope = this)
        late.otherRecordings = 1
        late.start()
        assertEquals(expected = listOf(true), actual = late.calls)
        // A start with no other recording: the gate is closed only until the first reading.
        val free = FakeSystem(scope = this)
        free.start()
        assertEquals(expected = listOf(true, false), actual = free.calls)
        advanceTimeBy(delayTime = 1.minutes)
        assertEquals(expected = listOf(true, false), actual = free.calls)
    }

    @Test
    fun aRecorderOfARoomThatEndedIsNoOtherAppAtTheNextStartOfTheAudio() = runTest {
        // The app leaves a room whose recorder still runs, and the audio goes off and on again.
        val system: FakeSystem = withHeadset()
        val ended: RoomKey = system.leaveRoomWithARecorderThatDoesNotStop()
        system.machine.send(event = AudioEvent.Stop)
        system.calls.clear()
        system.start()
        // Android still has the one recording of the old recorder: no call, and the gate opens.
        assertEquals(expected = listOf(true, false), actual = system.calls)
        advanceTimeBy(delayTime = 200.milliseconds)
        system.lateStop(ended = ended)
        advanceTimeBy(delayTime = 1.minutes)
        assertEquals(expected = listOf(true, false), actual = system.calls)

        // The stop of a recorder never comes, and Android has no recording any more: the recorder counts no
        // more. A call of another app at the next start of the audio is then a call at once.
        val stuck: FakeSystem = withHeadset()
        stuck.leaveRoomWithARecorderThatDoesNotStop()
        stuck.recordingGoneWithNoStop()
        stuck.machine.send(event = AudioEvent.Stop)
        stuck.calls.clear()
        stuck.otherRecordings = 1
        stuck.start()
        assertEquals(expected = listOf(true), actual = stuck.calls)
    }

    @Test
    fun aRecordingOfAnotherAppClosesTheGateOneTimeAndTheOwnRecorderIsNoOtherApp() = runTest {
        for (androidFirst in listOf(false, true)) {
            val system: FakeSystem = withHeadset()
            system.androidFirst = androidFirst
            // The own recorder runs: no call. A phone call stops it and starts it again: no other call.
            assertEquals(expected = emptyList(), actual = system.calls)
            system.route.onModeCall(active = true)
            advanceTimeBy(delayTime = 5.seconds)
            system.route.onModeCall(active = false)
            advanceTimeBy(delayTime = 10.seconds)
            assertEquals(expected = listOf(true, false), actual = system.calls, message = "androidFirst=$androidFirst")
            system.calls.clear()

            // Another app records. The closed gate stops the own recorder: the gate stays closed.
            system.otherRecordings = 1
            advanceTimeBy(delayTime = 400.milliseconds)
            assertEquals(expected = emptyList(), actual = system.calls)
            advanceTimeBy(delayTime = 200.milliseconds)
            assertEquals(expected = listOf(true), actual = system.calls)
            advanceTimeBy(delayTime = 1.minutes)
            assertEquals(expected = listOf(true), actual = system.calls, message = "androidFirst=$androidFirst")
            // The other app stops: the gate opens, and the start of the own recorder closes it no more.
            system.otherRecordings = 0
            advanceTimeBy(delayTime = 400.milliseconds)
            assertEquals(expected = listOf(true), actual = system.calls)
            advanceTimeBy(delayTime = 200.milliseconds)
            assertEquals(expected = listOf(true, false), actual = system.calls)
            advanceTimeBy(delayTime = 1.minutes)
            assertEquals(expected = listOf(true, false), actual = system.calls, message = "androidFirst=$androidFirst")
            assertEquals(expected = HEADSET.id, actual = system.list.selectedId)
        }

        // The microphone switch is off: the one recording is of another app.
        val muted: FakeSystem = withHeadset()
        muted.micOn = false
        advanceTimeBy(delayTime = 5.seconds)
        assertEquals(expected = emptyList(), actual = muted.calls)
        muted.otherRecordings = 1
        advanceTimeBy(delayTime = 1.seconds)
        assertEquals(expected = listOf(true), actual = muted.calls)
    }

    @Test
    fun withoutARoomNoCallAndNoTryGivesTheHeadsetUp() = runTest {
        // The link closes without a room, and a call starts and ends without a room.
        val system: FakeSystem = withHeadset()
        system.machine.send(event = AudioEvent.RoomLeft)
        system.headset = FakeSystem.Headset.Away
        system.closeLink()
        system.route.onModeCall(active = true)
        advanceTimeBy(delayTime = 5.seconds)
        system.route.onModeCall(active = false)
        advanceTimeBy(delayTime = 40.seconds)
        assertEquals(expected = emptyList(), actual = system.newSelections())
        assertNull(actual = system.list.waitingId)
        system.headset = FakeSystem.Headset.Here
        val joined: Double = system.now
        system.machine.send(event = AudioEvent.Start)
        advanceTimeBy(delayTime = 2.seconds)
        assertEquals(expected = listOf(joined to SPEAKER.id, joined + 1.0 to HEADSET.id), actual = system.selections)
        assertInUse(system = system)

        // The tries after a call run out without a room: the next room asks again.
        system.route.onModeCall(active = true)
        system.headset = FakeSystem.Headset.Away
        system.closeLink()
        advanceTimeBy(delayTime = 5.seconds)
        system.route.onModeCall(active = false)
        system.machine.send(event = AudioEvent.RoomLeft)
        advanceTimeBy(delayTime = 30.seconds)
        assertNull(actual = system.list.waitingId)
        system.newSelections()
        system.headset = FakeSystem.Headset.Here
        system.machine.send(event = AudioEvent.Start)
        advanceTimeBy(delayTime = 2.seconds)
        assertInUse(system = system)
    }

    @Test
    fun theAudioStaysForALimitedTimeWithoutARoomAndStartsAgainAfterIt() = runTest {
        val system: FakeSystem = withHeadset()
        // The app left the room and joins again in time: the device switch and the voice link stay.
        system.machine.send(event = AudioEvent.RoomLeft)
        advanceTimeBy(delayTime = 59.seconds)
        assertTrue(actual = system.list.active)
        assertEquals(expected = HEADSET.id, actual = system.list.selectedId)
        system.machine.send(event = AudioEvent.Start)
        advanceTimeBy(delayTime = 10.minutes)
        assertEquals(expected = listOf(1), actual = system.starts)
        assertEquals(expected = 0, actual = system.stops)
        assertEquals(expected = emptyList(), actual = system.newSelections())
        assertEquals(expected = HEADSET.id, actual = system.list.selectedId)

        // No room comes in AUDIO_KEEP_MAX (60 s): the audio goes off.
        system.machine.send(event = AudioEvent.RoomLeft)
        system.machine.send(event = AudioEvent.RoomLeft)
        advanceTimeBy(delayTime = 59.seconds)
        assertTrue(actual = system.list.active)
        advanceTimeBy(delayTime = 2.seconds)
        assertFalse(actual = system.list.active)
        assertEquals(expected = 1, actual = system.stops)
        assertTrue(actual = system.log.warnings.single().contains(other = "the audio of the call goes off"))
        // A late event of the audio that ended changes nothing.
        val lists: Int = system.lists.size
        system.route.onLinkClosed()
        system.route.onRoute(kind = AudioDeviceKind.Bluetooth)
        system.route.use()
        advanceTimeBy(delayTime = 1.minutes)
        assertEquals(expected = lists, actual = system.lists.size)
        assertEquals(expected = emptyList(), actual = system.newSelections())

        // The next room starts the audio again. The end of the old link comes then: the headset is used.
        system.devices = listOf(SPEAKER, EARPIECE)
        system.start()
        assertEquals(expected = listOf(1, 2), actual = system.starts)
        advanceTimeBy(delayTime = 100.milliseconds)
        system.connect(device = HEADSET)
        system.route.onLinkClosed()
        advanceTimeBy(delayTime = 2.seconds)
        assertEquals(expected = 1, actual = system.log.warnings.size)
        assertInUse(system = system)

        // The end of the connection switches the audio off at once.
        system.machine.send(event = AudioEvent.Stop)
        assertFalse(actual = system.list.active)
        assertEquals(expected = 2, actual = system.stops)
    }

    @Test
    fun theVoiceOffFreesTheHeadsetAndTheVoiceOnTakesTheChoiceAgain() = runTest {
        val system: FakeSystem = withHeadset()
        system.connect(device = CAR)
        system.route.choose(deviceId = CAR.id)
        advanceTimeBy(delayTime = 10.seconds)
        assertEquals(expected = CAR.id, actual = system.list.selectedId)
        system.newSelections()
        val stops: Int = system.stops
        val starts: Int = system.starts.size

        system.pause()
        runCurrent()
        // The device switch is off: each device is free for another host. The choice of the user stays.
        assertEquals(expected = stops + 1, actual = system.stops)
        assertEquals(expected = 1, actual = system.watches.size)
        assertFalse(actual = system.list.active)
        assertEquals(expected = CAR.id, actual = system.list.chosenId)
        advanceTimeBy(delayTime = 30.minutes)
        assertEquals(expected = emptyList(), actual = system.newSelections())

        // The app still sees a call.
        system.calls.clear()
        system.route.onModeCall(active = true)
        system.route.onModeCall(active = false)
        assertEquals(expected = listOf(true, false), actual = system.calls)

        // The voice on: the device switch finds the car some time after its start.
        system.devices = listOf(SPEAKER, EARPIECE, HEADSET)
        system.start()
        advanceTimeBy(delayTime = 1.seconds)
        system.connect(device = CAR)
        advanceTimeBy(delayTime = 2.seconds)
        assertEquals(expected = starts + 1, actual = system.starts.size)
        assertEquals(expected = CAR.id, actual = system.list.selectedId)
        assertEquals(expected = CAR.id, actual = system.list.chosenId)
        assertEquals(expected = emptyList(), actual = system.log.warnings)
    }

    @Test
    fun theOrderOfTheLogOfTheVersion013WithASelectionOfTheSpeakerKeepsTheSpeaker() = runTest {
        // The log of the S23 of 23:23 to 23:25: the user selects the headphones that wait, then the speaker,
        // then moves the headphones to the other host with their button and back.
        val system: FakeSystem = withHeadset()
        system.headset = FakeSystem.Headset.Away
        system.closeLink()
        advanceTimeBy(delayTime = 1.minutes)
        system.newSelections()
        val warnings: Int = system.log.warnings.size
        system.headset = FakeSystem.Headset.Here
        val asked: Double = system.now
        system.route.choose(deviceId = HEADSET.id)
        advanceTimeBy(delayTime = 2134.milliseconds)
        assertEquals(expected = HEADSET.id, actual = system.list.selectedId)
        advanceTimeBy(delayTime = 51124.milliseconds - 2134.milliseconds)
        system.route.choose(deviceId = SPEAKER.id)
        advanceTimeBy(delayTime = 48.milliseconds)
        system.route.onLinkClosed()
        advanceTimeBy(delayTime = 8672.milliseconds)
        // The button of the headphones works now: they leave the phone, and come back 24 s later.
        system.disconnect(device = HEADSET)
        advanceTimeBy(delayTime = 23782.milliseconds)
        system.devices = system.devices + HEADSET
        system.route.onDevices(devices = system.devices, selectedId = SPEAKER.id)
        advanceTimeBy(delayTime = 10.minutes)
        assertEquals(expected = listOf(asked to HEADSET.id, asked + 51.124 to SPEAKER.id), actual = system.selections)
        assertEquals(expected = SPEAKER.id, actual = system.list.selectedId)
        assertNull(actual = system.list.waitingId)
        assertEquals(expected = warnings, actual = system.log.warnings.size)
    }
}
