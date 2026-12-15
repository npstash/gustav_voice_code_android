package io.github.npstash.gustaw.voicecode.transport

import io.github.npstash.gustaw.voicecode.core.ports.AppLog
import io.github.npstash.gustaw.voicecode.core.ports.AudioDevice
import io.github.npstash.gustaw.voicecode.core.ports.AudioDeviceKind
import io.github.npstash.gustaw.voicecode.core.ports.AudioDeviceList
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TimeMark
import kotlin.time.TimeSource
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** The maximum wait for the voice link of a Bluetooth device after the app asked for it. */
internal val LINK_OPEN_WAIT: Duration = 4.seconds

/** The waits before the first tries to open a lost voice link again. */
internal val LINK_RETRY_WAITS: List<Duration> = listOf(2.seconds, 5.seconds, 15.seconds)

/** The wait before each later try. */
internal val LINK_RETRY_INTERVAL: Duration = 30.seconds

/** The minimum time without a voice link before a change of the devices of the system gives a try at once. */
internal val LINK_HINT_GAP: Duration = 5.seconds

/** The automatic order of the devices. */
private val AUTOMATIC_ORDER: List<AudioDeviceKind> =
    listOf(AudioDeviceKind.Bluetooth, AudioDeviceKind.Wired, AudioDeviceKind.Speaker, AudioDeviceKind.Earpiece)

/**
 * Selects the audio device of the call from the connected devices, the choice of the user and the real route.
 *
 * A Bluetooth device can stay connected and lose its voice link, e.g. when a headset goes to another host.
 * The system then reports no removed device. This class sees it in the real route. It selects the next device of
 * the automatic order, and tries to open the link again: after each wait of [LINK_RETRY_WAITS], then at each
 * [LINK_RETRY_INTERVAL]. During a phone call it sends no selection and makes no try.
 *
 * All functions run on one thread.
 */
internal class CallRoute(
    private val scope: CoroutineScope,
    private val log: AppLog,
    private val time: TimeSource,
    private val select: (deviceId: String) -> Unit,
    private val publish: (AudioDeviceList) -> Unit,
) {
    private enum class Link {
        /** The app asked for the link, and the route does not show it yet. */
        Opening,
        Up,

        /** The link is closed. The call uses another device. */
        Down,
    }

    private var devices: List<AudioDevice> = emptyList()

    /** The device that the device switch reported as selected. */
    private var switchSelected: String? = null

    /** The selections that the device switch did not report yet, in their order. */
    private val pending: ArrayDeque<String> = ArrayDeque()

    /** The device that the device switch has after the last selection. */
    private val current: String?
        get() = pending.lastOrNull() ?: switchSelected

    /** The device that the user selected, or null with the automatic order. */
    private var choice: String? = null

    /** The kind of the device that the system uses for the call now, or null if it is not known. */
    private var routeKind: AudioDeviceKind? = null
    private var phoneCall: Boolean = false

    /** The Bluetooth device that the call wants, or null if it wants another device. */
    private var linkDevice: String? = null
    private var link: Link = Link.Opening

    /** The number of tries in sequence that did not open the link. */
    private var tries: Int = 0
    private var timer: Job? = null
    private var downSince: TimeMark? = null

    /** The device switch has these devices, and this one selected. */
    fun onDevices(devices: List<AudioDevice>, selectedId: String?) {
        val answered: Int = pending.indexOf(selectedId)
        if (devices != this.devices) {
            pending.clear()
        } else {
            repeat(times = answered + 1) { pending.removeFirst() }
        }
        this.devices = devices
        switchSelected = selectedId
        if (choice != null && devices.none { it.id == choice }) {
            choice = null
        }
        evaluate()
    }

    /** The system uses a device of this kind for the call now. */
    fun onRoute(kind: AudioDeviceKind?) {
        routeKind = kind
        val device: String? = linkDevice
        if (device != null && !phoneCall) {
            if (kind == AudioDeviceKind.Bluetooth) {
                if (link != Link.Up) {
                    log.info(message = "The voice link of the Bluetooth device is open")
                    linkUp()
                    command(deviceId = device)
                }
            } else if (link == Link.Up) {
                down(reason = "The voice link of the Bluetooth device closed while the device stays connected")
            }
        }
        show()
    }

    /** The system reports that the voice link is closed, or that it did not open. */
    fun onLinkClosed() {
        if (linkDevice == null || phoneCall || link == Link.Down) {
            return
        }
        down(
            reason = if (link == Link.Up) {
                "The voice link of the Bluetooth device closed while the device stays connected"
            } else {
                "The voice link of the Bluetooth device did not open"
            },
        )
        show()
    }

    /** A phone call starts or ends. The phone call has the audio of the system: the app waits for its end. */
    fun onPhoneCall(active: Boolean) {
        if (active == phoneCall) {
            return
        }
        phoneCall = active
        stopTimer()
        if (active) {
            log.info(message = "A phone call has the audio: the device selection waits")
        } else if (linkDevice != null) {
            if (routeKind == AudioDeviceKind.Bluetooth) {
                linkUp()
            } else {
                // The phone call can close the link at its end. The same selection again opens nothing: the
                // selection goes to the next device first.
                link = Link.Down
                fallback()?.let { command(deviceId = it.id) }
                open()
            }
        }
        evaluate()
    }

    /** The devices of the system changed. A device that lost its link can be back. */
    fun onHint() {
        val since: TimeMark = downSince ?: return
        if (link == Link.Down && linkDevice != null && !phoneCall && since.elapsedNow() >= LINK_HINT_GAP) {
            open()
            show()
        }
    }

    /** The user selects a device, or the automatic order with null. A closed link gets a try at once. */
    fun choose(deviceId: String?) {
        if (deviceId != null && devices.none { it.id == deviceId }) {
            return
        }
        choice = deviceId
        val wanted: AudioDevice? = wanted()
        if (wanted != null && wanted.id == linkDevice && link == Link.Down && !phoneCall) {
            tries = 0
            open()
        }
        evaluate()
    }

    /** Ends the work for this room. */
    fun close() {
        stopTimer()
        linkDevice = null
        devices = emptyList()
        pending.clear()
    }

    private fun wanted(): AudioDevice? = devices.firstOrNull { it.id == choice }
        ?: AUTOMATIC_ORDER.firstNotNullOfOrNull { kind -> devices.firstOrNull { it.kind == kind } }

    /** The next device of the automatic order after the Bluetooth devices. */
    private fun fallback(): AudioDevice? = AUTOMATIC_ORDER
        .filter { it != AudioDeviceKind.Bluetooth }
        .firstNotNullOfOrNull { kind -> devices.firstOrNull { it.kind == kind } }

    private fun evaluate() {
        val wanted: AudioDevice? = wanted()
        if (wanted == null || wanted.kind != AudioDeviceKind.Bluetooth) {
            stopTimer()
            linkDevice = null
            tries = 0
            wanted?.let { command(deviceId = it.id) }
            show()
            return
        }
        if (linkDevice != wanted.id) {
            stopTimer()
            linkDevice = wanted.id
            tries = 0
            if (routeKind == AudioDeviceKind.Bluetooth && current == wanted.id) {
                link = Link.Up
            } else if (!phoneCall) {
                open()
            } else {
                link = Link.Opening
            }
        }
        if (link == Link.Down) {
            fallback()?.let { command(deviceId = it.id) }
        } else {
            command(deviceId = wanted.id)
        }
        show()
    }

    /** Asks for the link and waits for it in the real route. */
    private fun open() {
        val device: String = linkDevice ?: return
        stopTimer()
        link = Link.Opening
        command(deviceId = device)
        timer = scope.launch {
            delay(duration = LINK_OPEN_WAIT)
            timer = null
            down(reason = "The voice link of the Bluetooth device did not open in ${LINK_OPEN_WAIT.inWholeSeconds} s")
            show()
        }
    }

    private fun linkUp() {
        stopTimer()
        link = Link.Up
        tries = 0
        downSince = null
    }

    /** The link is closed: the call goes to the next device, and a new try follows after a wait. */
    private fun down(reason: String) {
        stopTimer()
        link = Link.Down
        downSince = time.markNow()
        val wait: Duration = LINK_RETRY_WAITS.getOrElse(index = tries) { LINK_RETRY_INTERVAL }
        log.warning(message = "$reason. A new try follows in ${wait.inWholeSeconds} s")
        fallback()?.let { command(deviceId = it.id) }
        timer = scope.launch {
            delay(duration = wait)
            timer = null
            tries += 1
            open()
            show()
        }
    }

    private fun stopTimer() {
        timer?.cancel()
        timer = null
    }

    /** Sends a selection to the device switch, if it does not have it. A phone call gets no selection. */
    private fun command(deviceId: String) {
        if (phoneCall || deviceId == current) {
            return
        }
        pending.addLast(deviceId)
        select(deviceId)
    }

    private fun show() {
        val device: String? = linkDevice
        val real: AudioDevice? = devices.firstOrNull { it.kind == routeKind }
        val up: Boolean = device != null && link == Link.Up
        publish(
            AudioDeviceList(
                active = true,
                devices = devices,
                selectedId = when {
                    up -> device
                    real != null && real.kind != AudioDeviceKind.Bluetooth -> real.id
                    device != null -> fallback()?.id
                    else -> wanted()?.id
                },
                waitingId = if (up) null else device,
            ),
        )
    }
}
