package io.github.npstash.gustaw.voicecode.transport

import io.github.npstash.gustaw.voicecode.core.ports.AppLog
import io.github.npstash.gustaw.voicecode.core.ports.AudioDevice
import io.github.npstash.gustaw.voicecode.core.ports.AudioDeviceKind
import io.github.npstash.gustaw.voicecode.core.ports.AudioDeviceList
import kotlin.test.Test
import kotlin.test.assertEquals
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
    var headset: Headset = Headset.Here
    var devices: List<AudioDevice> = listOf(SPEAKER, EARPIECE)
    private var selected: String = SPEAKER.id

    val route: CallRoute = CallRoute(
        scope = scope.backgroundScope,
        log = log,
        time = SchedulerTime(scheduler = scope.testScheduler),
        select = { deviceId -> onSelect(deviceId = deviceId) },
        publish = { lists += it },
    )

    val list: AudioDeviceList
        get() = lists.last()

    val now: Double
        get() = scope.testScheduler.currentTime / 1000.0

    /** The names of the selections since the last call. */
    fun newSelections(): List<String> = selections.map { it.second }.also { selections.clear() }

    fun start() {
        route.onPhoneCall(active = false)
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

    /** The voice link closes and the profile stays connected. The system goes to the earpiece and tells nobody else. */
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
        advanceTimeBy(delayTime = 1.seconds)
        assertEquals(expected = HEADSET.id, actual = system.list.selectedId)
        assertNull(actual = system.list.waitingId)
        system.newSelections()
        return system
    }

    @Test
    fun aHeadsetThatGoesToAnotherHostAndComesBackGetsItsVoiceLinkAgain() = runTest {
        val system: FakeSystem = started()
        assertEquals(expected = SPEAKER.id, actual = system.list.selectedId)
        assertNull(actual = system.list.waitingId)

        // The headphones connect. Until the voice link is open, the call is on the speaker.
        system.connect(device = HEADSET)
        runCurrent()
        assertEquals(expected = SPEAKER.id, actual = system.list.selectedId)
        assertEquals(expected = HEADSET.id, actual = system.list.waitingId)
        advanceTimeBy(delayTime = 1.seconds)
        assertEquals(expected = HEADSET.id, actual = system.list.selectedId)
        assertNull(actual = system.list.waitingId)
        assertEquals(expected = emptyList(), actual = system.newSelections())

        // 63 s later the owner moves the headphones to the PC. Only the voice link closes.
        advanceTimeBy(delayTime = 62.seconds)
        val closed: Double = system.now
        system.headset = FakeSystem.Headset.Away
        system.closeLink()
        runCurrent()
        assertEquals(expected = listOf(closed to SPEAKER.id), actual = system.selections)
        assertEquals(expected = SPEAKER.id, actual = system.list.selectedId)
        assertEquals(expected = HEADSET.id, actual = system.list.waitingId)
        assertEquals(expected = listOf(SPEAKER, EARPIECE, HEADSET), actual = system.list.devices)
        assertTrue(actual = system.log.warnings.single().contains(other = "closed while the device stays connected"))

        // The tries: after 2 s, 5 s and 15 s, then each 30 s. Each try waits 4 s for the link, then the speaker is back.
        advanceTimeBy(delayTime = 135.seconds)
        val tries: List<Double> = system.selections.filter { it.second == HEADSET.id }.map { it.first - closed }
        assertEquals(expected = listOf(2.0, 11.0, 30.0, 64.0, 98.0, 132.0), actual = tries)
        val back: List<Double> = system.selections.drop(n = 1).filter { it.second == SPEAKER.id }.map { it.first - closed }
        assertEquals(expected = listOf(6.0, 15.0, 34.0, 68.0, 102.0), actual = back)
        assertEquals(expected = HEADSET.id, actual = system.list.waitingId)

        // The owner moves the headphones back to the phone: the next try opens the link.
        system.headset = FakeSystem.Headset.Here
        advanceTimeBy(delayTime = 35.seconds)
        assertEquals(expected = closed + 166.0 to HEADSET.id, actual = system.selections.last())
        assertEquals(expected = HEADSET.id, actual = system.list.selectedId)
        assertNull(actual = system.list.waitingId)
        system.newSelections()
        advanceTimeBy(delayTime = 10.minutes)
        assertEquals(expected = emptyList(), actual = system.newSelections())

        // The next loss starts with the short waits again.
        val again: Double = system.now
        system.headset = FakeSystem.Headset.Away
        system.closeLink()
        advanceTimeBy(delayTime = 3.seconds)
        assertEquals(expected = listOf(again to SPEAKER.id, again + 2.0 to HEADSET.id), actual = system.selections)
    }

    @Test
    fun aSelectionOfTheUserTriesAtOnce() = runTest {
        val system: FakeSystem = withHeadset()
        system.headset = FakeSystem.Headset.Away
        system.closeLink()
        advanceTimeBy(delayTime = 40.seconds)
        system.newSelections()

        // The headphones are back. The user selects them: no wait for the next try.
        system.headset = FakeSystem.Headset.Here
        system.route.choose(deviceId = HEADSET.id)
        runCurrent()
        assertEquals(expected = listOf(HEADSET.id), actual = system.newSelections())
        advanceTimeBy(delayTime = 1.seconds)
        assertEquals(expected = HEADSET.id, actual = system.list.selectedId)

        // The same for the automatic order.
        system.headset = FakeSystem.Headset.Away
        system.closeLink()
        advanceTimeBy(delayTime = 40.seconds)
        system.newSelections()
        system.headset = FakeSystem.Headset.Here
        system.route.choose(deviceId = null)
        runCurrent()
        assertEquals(expected = listOf(HEADSET.id), actual = system.newSelections())
        advanceTimeBy(delayTime = 1.seconds)
        assertNull(actual = system.list.waitingId)

        // The user selects the speaker while the link is closed: the tries end.
        system.headset = FakeSystem.Headset.Away
        system.closeLink()
        runCurrent()
        system.route.choose(deviceId = SPEAKER.id)
        system.newSelections()
        advanceTimeBy(delayTime = 5.minutes)
        assertEquals(expected = emptyList(), actual = system.newSelections())
        assertEquals(expected = SPEAKER.id, actual = system.list.selectedId)
        assertNull(actual = system.list.waitingId)
        // A device that is not in the list changes nothing.
        system.route.choose(deviceId = "Bluetooth:Other")
        runCurrent()
        assertEquals(expected = emptyList(), actual = system.newSelections())
    }

    @Test
    fun aVoiceLinkThatComesBackByItselfIsUsed() = runTest {
        val system: FakeSystem = withHeadset()
        system.headset = FakeSystem.Headset.Away
        system.closeLink()
        advanceTimeBy(delayTime = 20.seconds)
        system.newSelections()
        assertEquals(expected = SPEAKER.id, actual = system.list.selectedId)

        // The headset opens the link from its side: the system reports it in the route.
        system.headset = FakeSystem.Headset.Here
        system.route.onRoute(kind = AudioDeviceKind.Bluetooth)
        runCurrent()
        assertEquals(expected = listOf(HEADSET.id), actual = system.newSelections())
        assertEquals(expected = HEADSET.id, actual = system.list.selectedId)
        assertNull(actual = system.list.waitingId)
        advanceTimeBy(delayTime = 10.minutes)
        assertEquals(expected = emptyList(), actual = system.newSelections())
    }

    @Test
    fun aHeadsetThatReallyDisconnectsEndsTheTries() = runTest {
        // The profile disconnects while the link is open.
        val open: FakeSystem = withHeadset()
        open.disconnect(device = HEADSET)
        advanceTimeBy(delayTime = 5.minutes)
        assertEquals(expected = emptyList(), actual = open.newSelections())
        assertEquals(expected = SPEAKER.id, actual = open.list.selectedId)
        assertNull(actual = open.list.waitingId)
        assertEquals(expected = listOf(SPEAKER, EARPIECE), actual = open.list.devices)

        // The profile disconnects while the app waits for the link. A wired headset is the next device of the order.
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
    fun aCarKitWhoseVoiceLinkDoesNotOpenGetsTheSpeakerAndNewTries() = runTest {
        val system: FakeSystem = started()
        // The car connects its hands-free profile, and it refuses the first voice link.
        system.headset = FakeSystem.Headset.Refuses
        system.connect(device = CAR)
        advanceTimeBy(delayTime = 1.seconds)
        assertEquals(expected = listOf(SPEAKER.id), actual = system.newSelections())
        assertEquals(expected = SPEAKER.id, actual = system.list.selectedId)
        assertEquals(expected = CAR.id, actual = system.list.waitingId)
        assertTrue(actual = system.log.warnings.single().contains(other = "did not open"))

        // The try after 2 s works.
        system.headset = FakeSystem.Headset.Here
        advanceTimeBy(delayTime = 3.seconds)
        assertEquals(expected = listOf(CAR.id), actual = system.newSelections())
        assertEquals(expected = CAR.id, actual = system.list.selectedId)
        assertNull(actual = system.list.waitingId)
    }

    @Test
    fun aPhoneCallGetsNoSelectionAndTheLinkOpensAgainAfterIt() = runTest {
        val system: FakeSystem = withHeadset()
        // The phone call takes the voice link, and closes it at its end.
        system.route.onPhoneCall(active = true)
        system.headset = FakeSystem.Headset.Away
        system.closeLink()
        advanceTimeBy(delayTime = 3.minutes)
        assertEquals(expected = emptyList(), actual = system.newSelections())
        system.route.choose(deviceId = HEADSET.id)
        advanceTimeBy(delayTime = 1.minutes)
        assertEquals(expected = emptyList(), actual = system.newSelections())

        // The call ends: the app asks for the link at once. The selection goes over the speaker.
        system.headset = FakeSystem.Headset.Here
        system.route.onPhoneCall(active = false)
        runCurrent()
        assertEquals(expected = listOf(SPEAKER.id, HEADSET.id), actual = system.newSelections())
        advanceTimeBy(delayTime = 1.seconds)
        assertEquals(expected = HEADSET.id, actual = system.list.selectedId)
        assertNull(actual = system.list.waitingId)

        // A phone call that keeps the link open changes nothing.
        system.route.onPhoneCall(active = true)
        advanceTimeBy(delayTime = 1.minutes)
        system.route.onPhoneCall(active = false)
        advanceTimeBy(delayTime = 1.minutes)
        assertEquals(expected = emptyList(), actual = system.newSelections())
        assertEquals(expected = HEADSET.id, actual = system.list.selectedId)

        // A phone call that starts while the app waits for the link stops the tries until its end.
        system.headset = FakeSystem.Headset.Away
        system.closeLink()
        runCurrent()
        system.newSelections()
        system.route.onPhoneCall(active = true)
        advanceTimeBy(delayTime = 3.minutes)
        assertEquals(expected = emptyList(), actual = system.newSelections())
        system.route.onPhoneCall(active = false)
        runCurrent()
        assertEquals(expected = listOf(HEADSET.id), actual = system.newSelections())
    }

    @Test
    fun aChangeOfTheDevicesOfTheSystemGivesATryAtOnce() = runTest {
        val system: FakeSystem = withHeadset()
        system.headset = FakeSystem.Headset.Away
        system.closeLink()
        runCurrent()
        system.newSelections()
        // The changes that come with the loss of the link give no try.
        system.route.onHint()
        advanceTimeBy(delayTime = 1.seconds)
        assertEquals(expected = emptyList(), actual = system.newSelections())

        advanceTimeBy(delayTime = 40.seconds)
        system.newSelections()
        val before: Double = system.now
        system.headset = FakeSystem.Headset.Here
        system.route.onHint()
        runCurrent()
        assertEquals(expected = listOf(before to HEADSET.id), actual = system.selections)
        advanceTimeBy(delayTime = 1.seconds)
        assertEquals(expected = HEADSET.id, actual = system.list.selectedId)
        // With an open link, a change gives nothing.
        system.newSelections()
        system.route.onHint()
        advanceTimeBy(delayTime = 1.minutes)
        assertEquals(expected = emptyList(), actual = system.newSelections())
    }

    @Test
    fun theUserCanSelectAnotherDeviceThanTheBluetoothDevice() = runTest {
        val system: FakeSystem = withHeadset()
        system.route.choose(deviceId = EARPIECE.id)
        runCurrent()
        assertEquals(expected = listOf(EARPIECE.id), actual = system.newSelections())
        assertEquals(expected = EARPIECE.id, actual = system.list.selectedId)
        assertNull(actual = system.list.waitingId)
        // The route follows the selection: no try for the headset.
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
