package io.github.npstash.gustav.voicecode

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import io.github.npstash.gustav.voicecode.core.ports.PermissionAnswer
import io.github.npstash.gustav.voicecode.core.ports.Permissions
import kotlinx.coroutines.CompletableDeferred

/**
 * The runtime permissions of the app. The activity on the screen shows the dialog of the system.
 * The wait for the answer is here, not in the activity: the system can make the activity again during the dialog.
 */
class AppPermissions(private val context: Context) : Permissions {
    /** Shows the dialog for the permissions. Null without an activity on the screen. */
    var show: ((List<String>) -> Unit)? = null

    private var answer: CompletableDeferred<Unit>? = null

    /** The dialog ended. The activity that is on the screen then calls it. */
    fun answered() {
        answer?.complete(Unit)
        answer = null
    }

    override suspend fun request(): PermissionAnswer {
        val missing: List<String> = needed.filter { !granted(permission = it) }
        val dialog: ((List<String>) -> Unit)? = show
        if (missing.isNotEmpty() && dialog != null) {
            val pending: CompletableDeferred<Unit> = answer ?: CompletableDeferred<Unit>().also { answer = it }
            dialog(missing)
            pending.await()
        }
        return PermissionAnswer(
            recordAudio = granted(permission = Manifest.permission.RECORD_AUDIO),
            notifications = granted(permission = Manifest.permission.POST_NOTIFICATIONS),
            bluetooth = granted(permission = Manifest.permission.BLUETOOTH_CONNECT),
        )
    }

    private fun granted(permission: String): Boolean =
        context.checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED

    private companion object {
        val needed: List<String> = listOf(
            Manifest.permission.RECORD_AUDIO,
            Manifest.permission.POST_NOTIFICATIONS,
            Manifest.permission.BLUETOOTH_CONNECT,
        )
    }
}
