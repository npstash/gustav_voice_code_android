package io.github.npstash.gustav.voicecode.carprojection

import android.util.Log
import android.view.View
import android.view.ViewGroup
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.platform.ComposeView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.savedstate.SavedStateRegistry
import androidx.savedstate.SavedStateRegistryController
import androidx.savedstate.SavedStateRegistryOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import io.github.npstash.gustav.aauto.CarScreen
import io.github.npstash.gustav.aauto.ProjectionException
import io.github.npstash.gustav.aauto.ScreenObserver
import io.github.npstash.gustav.aauto.ScreenSession
import io.github.npstash.gustav.aauto.ScreenState
import io.github.npstash.gustav.voicecode.core.view.CommandsState
import io.github.npstash.gustav.voicecode.core.view.ConversationAction
import io.github.npstash.gustav.voicecode.core.view.ConversationState
import io.github.npstash.gustav.voicecode.core.view.DevicesState
import io.github.npstash.gustav.voicecode.core.view.SettingsState
import io.github.npstash.gustav.voicecode.ui.CarUi

private const val TAG: String = "CarProjection"

/** The lifecycle and the saved state that a Compose view needs. A car screen is no activity of Android and has none. */
private class ViewOwner : SavedStateRegistryOwner {
    private val registry: LifecycleRegistry = LifecycleRegistry(this)
    private val savedState: SavedStateRegistryController = SavedStateRegistryController.create(this)

    override val lifecycle: Lifecycle
        get() = registry

    override val savedStateRegistry: SavedStateRegistry
        get() = savedState.savedStateRegistry

    fun create() {
        savedState.performRestore(null)
        registry.currentState = Lifecycle.State.CREATED
    }

    fun moveTo(state: Lifecycle.State) {
        registry.currentState = state
    }
}

/** A Connect of the car view needs no unlock. Each other action stays as it is. */
private fun carAction(action: ConversationAction): ConversationAction =
    if (action == ConversationAction.Connect) ConversationAction.ConnectWithoutUnlock else action

/** Shows the view Conversation of the phone on the whole car screen. */
class ProjectionCarScreen : CarScreen() {
    private val source: ProjectionSource = projectionSource
    private val owner: ViewOwner = ViewOwner()

    override fun onCreateScreen(session: ScreenSession) {
        // A host without one of these controls still shows the view.
        try {
            session.handleAllConfigChanges()
            if (session.usesHostLayout) {
                session.header.hideAll()
                session.menuButton.hide()
            }
        } catch (error: ProjectionException) {
            Log.w(TAG, "The host did not accept a setting of the car screen", error)
        }
        owner.create()
        // Compose looks for the owners from the top of the window: the host puts its own views above the content.
        val window: View = session.decorView
        window.setViewTreeLifecycleOwner(owner)
        window.setViewTreeSavedStateRegistryOwner(owner)
        val view: ComposeView = ComposeView(session.context)
        view.layoutParams = ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        view.setContent {
            val conversation: ConversationState by source.conversation.collectAsState()
            val commands: CommandsState by source.commands.collectAsState()
            val settings: SettingsState by source.settings.collectAsState()
            val devices: DevicesState by source.devices.collectAsState()
            CarUi(
                conversation = conversation,
                commands = commands,
                devices = devices,
                settings = settings,
                sound = source.sound,
                elapsed = source.elapsed,
                onConversation = { action: ConversationAction -> source.onConversation(carAction(action = action)) },
                onCommands = source.onCommands,
                onDevices = source.onDevices,
                onSettings = source.onSettings,
            )
        }
        session.setContent(view)
        screenReturn.onCreated(session = session)
        session.addObserver(
            object : ScreenObserver {
                override fun onStateChanged(state: ScreenState) {
                    when (state) {
                        ScreenState.CREATED -> {
                            screenReturn.onFrontLost(session = session)
                            visibleScreens.hide(screen = this@ProjectionCarScreen)
                            owner.moveTo(state = Lifecycle.State.CREATED)
                        }
                        ScreenState.STARTED -> {
                            screenReturn.onFrontLost(session = session)
                            owner.moveTo(state = Lifecycle.State.STARTED)
                            visibleScreens.show(screen = this@ProjectionCarScreen)
                        }
                        ScreenState.RESUMED -> {
                            owner.moveTo(state = Lifecycle.State.RESUMED)
                            screenReturn.onFront(session = session)
                        }
                        ScreenState.DESTROYED -> {
                            screenReturn.onGone(session = session)
                            visibleScreens.hide(screen = this@ProjectionCarScreen)
                            owner.moveTo(state = Lifecycle.State.DESTROYED)
                        }
                    }
                }

                override fun onHostIssue(issue: ProjectionException) {
                    Log.w(TAG, "Host issue", issue)
                }
            },
        )
    }
}
