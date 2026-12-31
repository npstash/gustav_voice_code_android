package io.github.npstash.gustav.voicecode.carprojection

import android.content.ComponentName
import android.content.Intent
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import io.github.npstash.gustav.aauto.ProjectionException
import io.github.npstash.gustav.aauto.ScreenSession
import io.github.npstash.gustav.voicecode.core.ports.AppLog

/** The car view lost the front a maximum of this time before the call became active: the call took the front. */
private const val LOSS_BEFORE_CALL_MILLIS: Long = 2_000

/** The car view lost the front a maximum of this time after the call became active: the call took the front. */
private const val LOSS_AFTER_CALL_MILLIS: Long = 5_000

/** Android Auto gets this time to show its view of the call before a request, and to obey a request. */
private const val REQUEST_DELAY_MILLIS: Long = 2_000

/** The number of requests for one call. */
private const val REQUEST_COUNT: Int = 2

/**
 * Brings the car view back to the front. Android Auto shows its own view of a call when the call of the app
 * starts. If the car view was in front then, this object asks Android Auto to start the car view again.
 * All functions run on the main thread.
 */
internal class ScreenReturn(private val log: AppLog) {
    private class Loss(val session: ScreenSession, val time: Long)

    private val handler: Handler = Handler(Looper.getMainLooper())
    private var front: ScreenSession? = null
    private var loss: Loss? = null
    private var callStart: Long? = null

    /** The screen of [session] is in front. */
    fun onFront(session: ScreenSession) {
        front = session
        loss = null
    }

    /** The screen of [session] is not in front. */
    fun onFrontLost(session: ScreenSession) {
        if (front !== session) {
            return
        }
        front = null
        loss = Loss(session = session, time = SystemClock.elapsedRealtime())
        check()
    }

    /** The host destroyed the screen of [session]: it takes no request. */
    fun onGone(session: ScreenSession) {
        if (front === session) {
            front = null
        }
        if (loss?.session === session) {
            log.info(message = "The car view lost the front and Android Auto destroyed it: no request brings it back")
            loss = null
        }
    }

    /** The call of the app is active. */
    fun onCallStart() {
        callStart = SystemClock.elapsedRealtime()
        check()
    }

    private fun check() {
        val start: Long = callStart ?: return
        val lost: Loss = loss ?: return
        if (lost.time - start !in -LOSS_BEFORE_CALL_MILLIS..LOSS_AFTER_CALL_MILLIS) {
            return
        }
        callStart = null
        loss = null
        log.info(message = "The car view lost the front ${lost.time - start} ms after the start of the call")
        ask(session = lost.session, requests = REQUEST_COUNT)
    }

    private fun ask(session: ScreenSession, requests: Int) {
        handler.postDelayed({
            if (front != null) {
                log.info(message = "The car view is in front again")
                return@postDelayed
            }
            if (requests == 0) {
                log.warning(message = "The car view is not in front after $REQUEST_COUNT requests")
                return@postDelayed
            }
            val intent: Intent = Intent(Intent.ACTION_MAIN)
                .setComponent(ComponentName(session.context, ProjectionCarService::class.java))
            try {
                session.startCarScreen(intent = intent)
                log.info(message = "Asked Android Auto for the car view")
            } catch (error: ProjectionException) {
                log.warning(message = "Android Auto did not take the request for the car view: $error")
            }
            ask(session = session, requests = requests - 1)
        }, REQUEST_DELAY_MILLIS)
    }
}
