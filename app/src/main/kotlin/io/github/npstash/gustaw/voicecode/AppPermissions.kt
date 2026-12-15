package io.github.npstash.gustaw.voicecode

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import io.github.npstash.gustaw.voicecode.core.ports.PermissionAnswer
import io.github.npstash.gustaw.voicecode.core.ports.Permissions

/** The runtime permissions of the app. The activity on the screen asks the user. */
class AppPermissions(private val context: Context) : Permissions {
    /** Asks the user for the permissions and returns after the answer. Null without an activity on the screen. */
    var ask: (suspend (List<String>) -> Unit)? = null

    override suspend fun request(): PermissionAnswer {
        val missing: List<String> = needed.filter { !granted(permission = it) }
        if (missing.isNotEmpty()) {
            ask?.invoke(missing)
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
