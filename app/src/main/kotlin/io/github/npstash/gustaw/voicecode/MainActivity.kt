package io.github.npstash.gustaw.voicecode

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.ActivityResultLauncher
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import io.github.npstash.gustaw.voicecode.core.AppCore
import io.github.npstash.gustaw.voicecode.ui.AppUi
import kotlinx.coroutines.CompletableDeferred

/** Shows the UI with the states of the view logics. The connection does not depend on it. */
class MainActivity : ComponentActivity() {
    private var answer: CompletableDeferred<Unit>? = null
    private val launcher: ActivityResultLauncher<Array<String>> =
        registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { answer?.complete(Unit) }

    private val graph: AppGraph
        get() = (application as VoiceCodeApp).graph

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val core: AppCore = graph.core
        setContent {
            val navigation by core.navigation.state.collectAsState()
            val conversation by core.conversation.state.collectAsState()
            val commands by core.commands.state.collectAsState()
            val devices by core.devices.state.collectAsState()
            val settings by core.settings.state.collectAsState()
            AppUi(
                navigation = navigation,
                conversation = conversation,
                commands = commands,
                devices = devices,
                settings = settings,
                onNavigation = core.navigation::onAction,
                onConversation = core.conversation::onAction,
                onCommands = core.commands::onAction,
                onDevices = core.devices::onAction,
                onSettings = core.settings::onAction,
            )
        }
    }

    override fun onStart() {
        super.onStart()
        graph.permissions.ask = { permissions ->
            val pending: CompletableDeferred<Unit> = CompletableDeferred()
            answer = pending
            launcher.launch(permissions.toTypedArray())
            pending.await()
        }
        // The owner can change the local file while the app is not on the screen.
        graph.core.settings.reload()
    }

    override fun onStop() {
        graph.permissions.ask = null
        super.onStop()
    }
}
