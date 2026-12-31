package io.github.npstash.gustav.voicecode.carprojection

import android.content.ComponentName
import android.content.Intent
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import io.github.npstash.gustav.aauto.ProjectionException
import io.github.npstash.gustav.aauto.ScreenSession
import io.github.npstash.gustav.aauto.ScreenState
import io.github.npstash.gustav.voicecode.core.ports.AppLog

/** The car view lost the front a maximum of this time before the call became active: the call took the front. */
private const val LOSS_BEFORE_CALL_MILLIS: Long = 500

/** The car view lost the front a maximum of this time after the call became active: the call took the front. */
private const val LOSS_AFTER_CALL_MILLIS: Long = 1_000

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
    private val handler: Handler = Handler(Looper.getMainLooper())

    /** The sessions of the screens that the host did not destroy. A request goes through one of them. */
    private val sessions: MutableSet<ScreenSession> = mutableSetOf()
    private var front: ScreenSession? = null
    private var lossTime: Long? = null
    private var callStart: Long? = null

    /** The host made the screen of [session]. */
    fun onCreated(session: ScreenSession) {
        sessions.add(session)
    }

    /** The screen of [session] is in front: no request is necessary. */
    fun onFront(session: ScreenSession) {
        front = session
        lossTime = null
        handler.removeCallbacksAndMessages(null)
    }

    /** The screen of [session] is not in front. */
    fun onFrontLost(session: ScreenSession) {
        if (front !== session) {
            return
        }
        front = null
        lossTime = SystemClock.elapsedRealtime()
        check()
    }

    /** The host destroyed the screen of [session]: it takes no request. */
    fun onGone(session: ScreenSession) {
        sessions.remove(session)
        onFrontLost(session = session)
    }

    /** The call of the app is active. */
    fun onCallStart() {
        callStart = SystemClock.elapsedRealtime()
        check()
    }

    /** The host is gone: it tells no screen. */
    fun reset() {
        sessions.clear()
        front = null
        lossTime = null
        callStart = null
        handler.removeCallbacksAndMessages(null)
    }

    private fun check() {
        val start: Long = callStart ?: return
        val lost: Long = lossTime ?: return
        if (lost - start > LOSS_AFTER_CALL_MILLIS) {
            callStart = null
            return
        }
        if (lost - start < -LOSS_BEFORE_CALL_MILLIS) {
            return
        }
        callStart = null
        lossTime = null
        log.info(message = "The car view lost the front ${lost - start} ms after the start of the call")
        handler.removeCallbacksAndMessages(null)
        ask(requests = REQUEST_COUNT)
    }

    private fun ask(requests: Int) {
        handler.postDelayed({
            if (requests == 0) {
                log.warning(message = "The car view is not in front after $REQUEST_COUNT requests")
                return@postDelayed
            }
            val session: ScreenSession? = sessions.firstOrNull { it.state != ScreenState.DESTROYED }
            if (session == null) {
                log.info(message = "Android Auto destroyed the car view: no request brings it back")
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
            ask(requests = requests - 1)
        }, REQUEST_DELAY_MILLIS)
    }
}
