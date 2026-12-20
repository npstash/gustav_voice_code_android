package io.github.npstash.gustav.voicecode.core.access

import io.github.npstash.gustav.voicecode.core.ports.AppLog
import io.github.npstash.gustav.voicecode.core.ports.DisconnectAlert
import io.github.npstash.gustav.voicecode.core.session.Session
import io.github.npstash.gustav.voicecode.core.session.SessionEnd
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/** The text of the notification when the end has no reason. */
const val DISCONNECTED_TEXT: String = "Disconnected"

/**
 * Tells the user each end of the connection without a Disconnect of the user (REQ-035): the disconnect sound with the
 * voice on, else a notification.
 */
class DisconnectAlerts(session: Session, alert: DisconnectAlert, log: AppLog, scope: CoroutineScope) {
    init {
        scope.launch {
            session.ends.collect { end: SessionEnd ->
                if (end.voiceOn && !end.callActive) {
                    log.info(message = "The connection ended: the disconnect sound plays")
                    alert.playSound()
                } else {
                    log.info(message = "The connection ended: a notification shows")
                    alert.showNotification(reason = end.message ?: DISCONNECTED_TEXT)
                }
            }
        }
    }
}
