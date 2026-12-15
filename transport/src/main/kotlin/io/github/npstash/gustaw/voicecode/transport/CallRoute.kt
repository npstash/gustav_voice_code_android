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

/**
 * The maximum time between the end of a voice link and the start of a call, and between the end of a call and
 * the end of a voice link, in which the call is the cause of the end of the link.
 */
internal val CALL_WINDOW: Duration = 3.seconds

/** The wait before each try to open the voice link again after a call. No try follows the last one. */
internal val CALL_RESTORE_WAITS: List<Duration> = listOf(1.seconds, 3.seconds, 6.seconds)

/** The automatic order of the devices. */
private val AUTOMATIC_ORDER: List<AudioDeviceKind> =
    listOf(AudioDeviceKind.Bluetooth, AudioDeviceKind.Wired, AudioDeviceKind.Speaker, AudioDeviceKind.Earpiece)

/**
 * Selects the audio device of the call from the connected devices, the choice of the user and the real route.
 *
 * A Bluetooth device can stay connected and lose its voice link, e.g. when the user moves a headset to another
 * host. The system then reports no removed device. This class sees it in the real route. It selects the next
 * device of the automatic order and leaves the Bluetooth device alone: it makes no try by itself. It uses the
 * device again when the device connects again, when the system reports the link open, or when the user asks.
 *
 * A call is different: it takes the link, and the user did not move the device. After a call, this class opens
 * the link of the device that was in use again, with the tries of [CALL_RESTORE_WAITS]. During a call it sends
 * no selection.
 *
 * All functions run on one thread.
 */
internal class CallRoute(
    private val scope: CoroutineScope,
    private val log: AppLog,
    private val time: TimeSource,
    private val select: (deviceId: String) -> Unit,
    private val publish: (AudioDeviceList) -> Unit,
    private val onCall: (active: Boolean) -> Unit,
) {
    private enum class Link {
        /** The app asked for the link, and the route does not show it yet. */
        Opening,
        Up,

        /** The link is closed. The call of the app uses another device. */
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

    /** Another call has the audio mode of the system, or it took the audio focus for a time. */
    private var modeCall: Boolean = false
    private var focusCall: Boolean = false
    private val inCall: Boolean
        get() = modeCall || focusCall

    /** The Bluetooth device that the call wants, or null if it wants another device. */
    private var linkDevice: String? = null
    private var link: Link = Link.Opening
    private var timer: Job? = null

    /** The device whose link closed without a call, and the time of it: a call that starts then is the cause. */
    private var closedDevice: String? = null
    private var closedAt: TimeMark? = null
    private var callEndedAt: TimeMark? = null

    /** The device that the app uses again after the current call. */
    private var restore: String? = null

    /** The tries after a call run, and the number of tries that did not open the link. */
    private var restoring: Boolean = false
    private var restoreTries: Int = 0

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
        if (device != null && !inCall) {
            if (kind == AudioDeviceKind.Bluetooth) {
                if (link != Link.Up) {
                    log.info(message = "The voice link of the Bluetooth device is open")
                    linkUp()
                    command(deviceId = device)
                }
            } else if (link == Link.Up) {
                closed(device = device)
            }
        }
        show()
    }

    /** The system reports that the voice link is closed, or that it did not open. */
    fun onLinkClosed() {
        val device: String = linkDevice ?: return
        if (inCall || link == Link.Down) {
            return
        }
        if (link == Link.Up) {
            closed(device = device)
        } else {
            down(reason = "The voice link of the Bluetooth device did not open")
        }
        show()
    }

    /** A phone call has the audio mode of the system, or it ends. */
    fun onModeCall(active: Boolean) {
        val before: Boolean = inCall
        modeCall = active
        onCallChange(before = before)
    }

    /** Another app took the audio focus for a time, e.g. for a call, or the focus is back. */
    fun onFocusCall(active: Boolean) {
        val before: Boolean = inCall
        focusCall = active
        onCallChange(before = before)
    }

    /** The user asks for the Bluetooth device that has no voice link. The choice does not change. */
    fun use() {
        val device: String = linkDevice ?: return
        if (link != Link.Down) {
            return
        }
        if (inCall) {
            restore = device
        } else {
            restoring = false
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
        if (wanted != null && wanted.id == linkDevice && link == Link.Down) {
            use()
        }
        evaluate()
    }

    /** Ends the work for this room. */
    fun close() {
        stopTimer()
        linkDevice = null
        devices = emptyList()
        pending.clear()
        if (inCall) {
            modeCall = false
            focusCall = false
            onCall(false)
        }
    }

    private fun onCallChange(before: Boolean) {
        if (inCall == before) {
            return
        }
        stopTimer()
        if (inCall) {
            log.info(message = "A call has the audio: the app sends no audio and selects no device")
            val recent: TimeMark? = closedAt
            restore = when {
                linkDevice != null && (link != Link.Down || restoring) -> linkDevice
                recent != null && recent.elapsedNow() <= CALL_WINDOW -> closedDevice
                else -> null
            }
            restoring = false
            onCall(true)
        } else {
            log.info(message = "The call ended")
            callEndedAt = time.markNow()
            val device: String? = linkDevice
            val wanted: Boolean = device != null && device == restore
            restore = null
            onCall(false)
            if (wanted && routeKind == AudioDeviceKind.Bluetooth) {
                linkUp()
            } else if (wanted) {
                startRestore()
            }
        }
        evaluate()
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
            restoring = false
            wanted?.let { command(deviceId = it.id) }
            show()
            return
        }
        if (linkDevice != wanted.id) {
            // A Bluetooth device connected, or the user selected it: the app uses it.
            stopTimer()
            linkDevice = wanted.id
            restoring = false
            if (routeKind == AudioDeviceKind.Bluetooth && current == wanted.id) {
                link = Link.Up
            } else if (!inCall) {
                open()
            } else {
                link = Link.Down
                restore = wanted.id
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
        restoring = false
        closedAt = null
    }

    /** An open link closed while the device stays connected. A call that ended a moment before is the cause. */
    private fun closed(device: String) {
        val ended: TimeMark? = callEndedAt
        if (ended != null && ended.elapsedNow() <= CALL_WINDOW) {
            restoring = true
            restoreTries = 0
        } else {
            closedDevice = device
            closedAt = time.markNow()
        }
        down(reason = "The voice link of the Bluetooth device closed while the device stays connected")
    }

    /** After a call: the selection goes to the next device, then to the Bluetooth device after a wait. */
    private fun startRestore() {
        restoring = true
        restoreTries = 0
        down(reason = "The call closed the voice link of the Bluetooth device")
    }

    /**
     * The link is closed: the call of the app goes to the next device. Only after a call a new try follows.
     * The same selection again opens nothing: a try needs the selection of the next device before it.
     */
    private fun down(reason: String) {
        stopTimer()
        link = Link.Down
        fallback()?.let { command(deviceId = it.id) }
        val wait: Duration? = if (restoring) CALL_RESTORE_WAITS.getOrNull(index = restoreTries) else null
        if (wait == null) {
            restoring = false
            log.warning(message = "$reason. The app uses another device until the user asks for this one")
            return
        }
        log.warning(message = "$reason. A try follows in ${wait.inWholeSeconds} s")
        timer = scope.launch {
            delay(duration = wait)
            timer = null
            restoreTries += 1
            open()
            show()
        }
    }

    private fun stopTimer() {
        timer?.cancel()
        timer = null
    }

    /** Sends a selection to the device switch, if it does not have it. During a call no selection goes out. */
    private fun command(deviceId: String) {
        if (inCall || deviceId == current) {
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
                waitingId = if (link == Link.Down) device else null,
            ),
        )
    }
}
