package io.github.npstash.gustav.voicecode.transport

import android.annotation.SuppressLint
import android.content.ComponentName
import android.content.Context
import android.net.Uri
import android.os.Bundle
import android.os.OutcomeReceiver
import android.telecom.CallAttributes
import android.telecom.CallControl
import android.telecom.CallControlCallback
import android.telecom.CallEndpoint
import android.telecom.CallEventCallback
import android.telecom.CallException
import android.telecom.DisconnectCause
import android.telecom.PhoneAccount
import android.telecom.PhoneAccountHandle
import android.telecom.TelecomManager
import io.github.npstash.gustav.voicecode.core.ports.AppLog
import io.github.npstash.gustav.voicecode.core.ports.AudioDeviceKind
import java.util.concurrent.Executor
import java.util.function.Consumer

/** The Bluetooth device of a call: the ID in the list of the app, and each name that Android can use for it. */
internal data class CallDevice(val id: String, val names: Set<String>)

/** What the call system tells about the call of the app. */
internal sealed interface CallReport {
    /** The call is active: the app can use the microphone and the sound of the device. */
    data object Active : CallReport

    /** The call uses a device of this kind now. Bluetooth is only the device that the app asked for. */
    data class Route(val kind: AudioDeviceKind?) : CallReport

    /** The call did not start, or it did not get the device. */
    data object Refused : CallReport

    /** The user pushed the button of the car or of the headset that ends a call. */
    data object HungUp : CallReport

    /** Another call takes the audio. The call of the app ends. */
    data object Interrupted : CallReport

    /** The call is over, and the call system gave the audio back. */
    data object Ended : CallReport
}

/** The kind of the device of the call. A Bluetooth device that the app did not ask for can be a hearing aid. */
internal fun endpointKind(name: String, type: Int, wanted: CallDevice, hearingAids: Set<String>): AudioDeviceKind? = when (type) {
    CallEndpoint.TYPE_BLUETOOTH -> when (name) {
        in wanted.names -> AudioDeviceKind.Bluetooth
        in hearingAids -> AudioDeviceKind.HearingAid
        else -> null
    }
    CallEndpoint.TYPE_EARPIECE -> AudioDeviceKind.Earpiece
    CallEndpoint.TYPE_SPEAKER -> AudioDeviceKind.Speaker
    CallEndpoint.TYPE_WIRED_HEADSET -> AudioDeviceKind.Wired
    else -> null
}

/**
 * The call of the app in the call system of Android. A car and a headset open their voice link for it as for a
 * phone call, also while hearing aids are connected. There is a maximum of one call. All functions run on the main thread.
 */
internal class SystemCall(
    private val context: Context,
    private val log: AppLog,
    private val executor: Executor,
    private val hearingAids: () -> Set<String>,
    private val otherCall: () -> Boolean,
    private val report: (CallReport) -> Unit,
) {
    private inner class Placed(var wanted: CallDevice) : CallControlCallback, CallEventCallback {
        var control: CallControl? = null
        var endpoints: List<CallEndpoint> = emptyList()
        var now: CallEndpoint? = null
        var asked: CallDevice? = null
        var active: Boolean = false

        /** The app or the call system ends the call: its later reports do not count. */
        var ending: Boolean = false

        fun moveToDevice() {
            val open: CallControl = control ?: return
            val target: CallEndpoint = endpoints.firstOrNull { it.wantedBy(device = wanted) } ?: return
            if (!active || ending || asked == wanted) {
                return
            }
            asked = wanted
            open.requestCallEndpointChange(target, executor, outcome(name = "The change of the device of the call") { failed ->
                if (failed && !ending) report(CallReport.Refused)
            })
        }

        fun showRoute() {
            val used: CallEndpoint = now ?: return
            if (active && !ending) {
                report(
                    CallReport.Route(
                        kind = endpointKind(
                            name = used.endpointName.toString(),
                            type = used.endpointType,
                            wanted = wanted,
                            hearingAids = hearingAids(),
                        ),
                    ),
                )
            }
        }

        override fun onSetActive(wasCompleted: Consumer<Boolean>) = wasCompleted.accept(!ending)

        override fun onSetInactive(wasCompleted: Consumer<Boolean>) {
            wasCompleted.accept(true)
            if (!ending) {
                log.info(message = "Another call takes the audio: the call of the app ends")
                report(CallReport.Interrupted)
                end(call = this)
            }
        }

        override fun onAnswer(videoState: Int, wasCompleted: Consumer<Boolean>) = wasCompleted.accept(false)

        override fun onDisconnect(disconnectCause: DisconnectCause, wasCompleted: Consumer<Boolean>) {
            wasCompleted.accept(true)
            if (ending) {
                return
            }
            ending = true
            val interrupted: Boolean = otherCall()
            log.info(message = "The call of the app was ended from outside (${disconnectCause.code}, other call: $interrupted)")
            report(if (interrupted) CallReport.Interrupted else CallReport.HungUp)
            over(call = this)
        }

        override fun onCallStreamingStarted(wasCompleted: Consumer<Boolean>) = wasCompleted.accept(false)

        override fun onCallEndpointChanged(newCallEndpoint: CallEndpoint) {
            log.info(message = "The call uses ${newCallEndpoint.endpointName} (type ${newCallEndpoint.endpointType})")
            now = newCallEndpoint
            showRoute()
        }

        override fun onAvailableCallEndpointsChanged(availableEndpoints: List<CallEndpoint>) {
            endpoints = availableEndpoints
            moveToDevice()
        }

        override fun onMuteStateChanged(isMuted: Boolean) = Unit

        override fun onCallStreamingFailed(reason: Int) = Unit

        override fun onEvent(event: String, extras: Bundle) = Unit
    }

    private var current: Placed? = null

    /** The device of the next call: the call before it is not over yet. */
    private var next: CallDevice? = null

    /** The device that the app asked for, or null without a call. */
    val deviceId: String?
        get() = next?.id ?: current?.takeIf { !it.ending }?.wanted?.id

    /** The app has a call in the call system, also while it starts or ends: the call system has the audio focus. */
    val present: Boolean
        get() = current != null

    /** Starts the call for the device, or moves the call to it. */
    fun open(device: CallDevice) {
        val call: Placed? = current
        when {
            call == null -> place(device = device)
            call.ending -> next = device
            call.wanted.id != device.id -> {
                call.wanted = device
                call.moveToDevice()
                call.showRoute()
            }
        }
    }

    fun close() {
        next = null
        current?.let { end(call = it) }
    }

    @SuppressLint("MissingPermission")
    private fun place(device: CallDevice) {
        val telecom: TelecomManager = context.getSystemService(TelecomManager::class.java)
        val account = PhoneAccountHandle(ComponentName(context, SystemCall::class.java), ACCOUNT_ID)
        val label: CharSequence = context.applicationInfo.loadLabel(context.packageManager)
        val call = Placed(wanted = device)
        current = call
        try {
            telecom.registerPhoneAccount(
                PhoneAccount.builder(account, label)
                    .setCapabilities(
                        PhoneAccount.CAPABILITY_SELF_MANAGED or PhoneAccount.CAPABILITY_SUPPORTS_TRANSACTIONAL_OPERATIONS,
                    )
                    .setExtras(Bundle().apply { putBoolean(PhoneAccount.EXTRA_LOG_SELF_MANAGED_CALLS, false) })
                    .build(),
            )
            telecom.addCall(
                CallAttributes.Builder(account, CallAttributes.DIRECTION_OUTGOING, label, Uri.parse(CALL_ADDRESS))
                    .setCallType(CallAttributes.AUDIO_CALL)
                    .setCallCapabilities(CallAttributes.SUPPORTS_SET_INACTIVE)
                    .build(),
                executor,
                added(call = call),
                call,
                call,
            )
        } catch (error: SecurityException) {
            failed(call = call, reason = error.toString())
        } catch (error: IllegalArgumentException) {
            failed(call = call, reason = error.toString())
        } catch (error: UnsupportedOperationException) {
            failed(call = call, reason = error.toString())
        }
    }

    private fun added(call: Placed): OutcomeReceiver<CallControl, CallException> =
        object : OutcomeReceiver<CallControl, CallException> {
            override fun onResult(result: CallControl) {
                call.control = result
                if (call.ending) {
                    disconnect(call = call)
                    return
                }
                result.setActive(executor, outcome(name = "The start of the call") { failed ->
                    when {
                        call.ending -> Unit
                        failed -> {
                            report(CallReport.Refused)
                            end(call = call)
                        }
                        else -> {
                            log.info(message = "The call of the app is active")
                            call.active = true
                            report(CallReport.Active)
                            call.showRoute()
                            call.moveToDevice()
                        }
                    }
                })
            }

            override fun onError(error: CallException) = failed(call = call, reason = "code ${error.code}")
        }

    private fun failed(call: Placed, reason: String) {
        log.warning(message = "Android did not add the call of the app: $reason")
        val wanted: Boolean = !call.ending
        call.ending = true
        if (wanted) {
            report(CallReport.Refused)
        }
        over(call = call)
    }

    private fun end(call: Placed) {
        if (call.ending) {
            return
        }
        call.ending = true
        // Without a control, the answer of the call system ends the call.
        if (call.control != null) {
            disconnect(call = call)
        }
    }

    private fun disconnect(call: Placed) {
        val control: CallControl = call.control ?: return
        control.disconnect(DisconnectCause(DisconnectCause.LOCAL), executor, outcome(name = "The end of the call") { over(call = call) })
    }

    /** The call system is done with the call. */
    private fun over(call: Placed) {
        if (current !== call) {
            return
        }
        current = null
        log.info(message = "The call of the app is over")
        report(CallReport.Ended)
        val device: CallDevice? = next
        next = null
        if (device != null && current == null) {
            place(device = device)
        }
    }

    private fun CallEndpoint.wantedBy(device: CallDevice): Boolean =
        endpointType == CallEndpoint.TYPE_BLUETOOTH && endpointName.toString() in device.names

    private fun outcome(name: String, done: (failed: Boolean) -> Unit): OutcomeReceiver<Void, CallException> =
        object : OutcomeReceiver<Void, CallException> {
            override fun onResult(result: Void?) = done(false)

            override fun onError(error: CallException) {
                log.warning(message = "$name failed: code ${error.code}")
                done(true)
            }
        }

    private companion object {
        const val ACCOUNT_ID: String = "voice"

        /** The call system needs an address. The app calls no number. */
        const val CALL_ADDRESS: String = "sip:voice@localhost"
    }
}
