package io.github.npstash.gustaw.voicecode.transport

import io.github.npstash.gustaw.voicecode.core.ports.AppLog
import io.github.npstash.gustaw.voicecode.core.ports.AudioDevice
import io.github.npstash.gustaw.voicecode.core.ports.AudioDeviceKind
import io.github.npstash.gustaw.voicecode.core.ports.AudioDeviceList
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.AbstractLongTimeSource
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds
import kotlin.time.DurationUnit
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestCoroutineScheduler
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

private class SchedulerTime(private val scheduler: TestCoroutineScheduler) :
    AbstractLongTimeSource(unit = DurationUnit.MILLISECONDS) {
    override fun read(): Long = scheduler.currentTime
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

    val route: CallRoute = CallRoute(
        scope = scope.backgroundScope,
        log = log,
        time = SchedulerTime(scheduler = scope.testScheduler),
        select = { deviceId -> onSelect(deviceId = deviceId) },
        publish = { lists += it },
        onCall = { calls += it },
    )

    val list: AudioDeviceList
        get() = lists.last()

    val now: Double
        get() = scope.testScheduler.currentTime / 1000.0

    /** The names of the selections since the last call. */
    fun newSelections(): List<String> = selections.map { it.second }.also { selections.clear() }

    fun start() {
        route.onModeCall(active = false)
        route.onRoute(kind = AudioDeviceKind.Speaker)
        route.onDevices(devices = devices, selectedId = selected)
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
        runCurrent()
        return system
    }

    /** A system with the headset in use. */
    private fun TestScope.withHeadset(): FakeSystem {
        val system: FakeSystem = started()
        system.connect(device = HEADSET)
        advanceTimeBy(delayTime = 2.seconds)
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
        // The car connects its hands-free profile, and it refuses the voice link.
        system.headset = FakeSystem.Headset.Refuses
        system.connect(device = CAR)
        advanceTimeBy(delayTime = 5.minutes)
        assertEquals(expected = listOf(SPEAKER.id), actual = system.newSelections())
        assertEquals(expected = SPEAKER.id, actual = system.list.selectedId)
        assertEquals(expected = CAR.id, actual = system.list.waitingId)
        assertTrue(actual = system.log.warnings.single().contains(other = "did not open"))

        // A car that does not answer: the wait for the link ends after 4 s.
        system.headset = FakeSystem.Headset.Away
        val asked: Double = system.now
        system.route.use()
        advanceTimeBy(delayTime = 5.minutes)
        assertEquals(expected = listOf(asked to CAR.id, asked + 4.0 to SPEAKER.id), actual = system.selections)
        system.newSelections()

        system.headset = FakeSystem.Headset.Here
        system.route.use()
        advanceTimeBy(delayTime = 1.seconds)
        assertEquals(expected = listOf(CAR.id), actual = system.newSelections())
        assertEquals(expected = CAR.id, actual = system.list.selectedId)
        assertNull(actual = system.list.waitingId)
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
        // Three tries: 1 s after the end, then 3 s and 6 s after a try that did not open the link in 4 s.
        assertEquals(
            expected = listOf(1.0, 8.0, 18.0),
            actual = system.selections.filter { it.second == HEADSET.id }.map { it.first - ended },
        )
        assertEquals(
            expected = listOf(0.0, 5.0, 12.0, 22.0),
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

        // The end of the room during a call ends the call for the app.
        system.route.onFocusCall(active = true)
        system.route.close()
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
}
