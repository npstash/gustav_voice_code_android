package io.github.npstash.gustav.voicecode

import android.app.KeyguardManager
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.ActivityResultLauncher
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import io.github.npstash.gustav.voicecode.core.AppCore
import io.github.npstash.gustav.voicecode.ui.AppUi

/** Shows the UI with the states of the view logics. The connection does not depend on it. */
class MainActivity : ComponentActivity() {
    // A new activity gets the result of a dialog that the activity before it started.
    private val launcher: ActivityResultLauncher<Array<String>> =
        registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { graph.permissions.answered() }

    private val graph: AppGraph
        get() = (application as VoiceCodeApp).graph

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val core: AppCore = graph.core
        // The start of the app asks for the lock of the phone.
        core.access.appStarted()
        setContent {
            val navigation by core.navigation.state.collectAsState()
            val conversation by core.conversation.state.collectAsState()
            val commands by core.commands.state.collectAsState()
            val devices by core.devices.state.collectAsState()
            val settings by core.settings.state.collectAsState()
            val serviceSettings by core.serviceSettings.state.collectAsState()
            AppUi(
                navigation = navigation,
                conversation = conversation,
                commands = commands,
                devices = devices,
                settings = settings,
                serviceSettings = serviceSettings,
                sound = core::sound,
                elapsed = core::elapsed,
                onNavigation = core.navigation::onAction,
                onConversation = core.conversation::onAction,
                onCommands = core.commands::onAction,
                onDevices = core.devices::onAction,
                onSettings = core.settings::onAction,
                onServiceSettings = core.serviceSettings::onAction,
            )
        }
    }

    override fun onStart() {
        super.onStart()
        graph.activities.activity.value = this
        showIfUnlocked()
        graph.permissions.show = { permissions -> launcher.launch(permissions.toTypedArray()) }
        // The owner can change the local file while the app is not on the screen.
        graph.core.settings.reload()
    }

    override fun onResume() {
        super.onResume()
        // The focus can come while the lock screen still goes away.
        showIfUnlocked()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) {
            showIfUnlocked()
        }
    }

    /**
     * Android starts the activity below the lock screen too, e.g. at the end of a phone call. The user does not see the
     * app then, and Android cancels a prompt. After the unlock of the phone, the window gets the focus.
     */
    private fun showIfUnlocked() {
        if (!getSystemService(KeyguardManager::class.java).isKeyguardLocked) {
            graph.core.access.setVisible(visible = true)
        }
    }

    override fun onStop() {
        graph.permissions.show = null
        if (graph.activities.activity.value === this) {
            graph.activities.activity.value = null
        }
        if (inBackgroundAfterStop(context = this)) {
            graph.core.access.setVisible(visible = false)
        }
        super.onStop()
    }
}
