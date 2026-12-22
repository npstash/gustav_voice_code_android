package io.github.npstash.gustav.voicecode.carprojection

import android.os.Bundle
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
import com.google.android.apps.auto.sdk.CarActivity
import io.github.npstash.gustav.voicecode.core.view.ConversationAction
import io.github.npstash.gustav.voicecode.core.view.ConversationState
import io.github.npstash.gustav.voicecode.core.view.DevicesState
import io.github.npstash.gustav.voicecode.core.view.SettingsState
import io.github.npstash.gustav.voicecode.ui.ConversationUi

/** Each bit is one kind of a change of the configuration: the view handles all of them itself. */
private const val ALL_CONFIG_CHANGES: Int = -1

/** The lifecycle and the saved state that a Compose view needs. A car activity is no activity of Android and has none. */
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
class ProjectionCarActivity : CarActivity() {
    private val source: ProjectionSource = projectionSource
    private val owner: ViewOwner = ViewOwner()

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        setIgnoreConfigChanges(ALL_CONFIG_CHANGES)
        carUiController.statusBarController.hideAppHeader()
        carUiController.menuController.hideMenuButton()
        owner.create()
        // Compose looks for the owners from the top of the window: the library puts its own views above the content.
        val window: View = c().decorView
        window.setViewTreeLifecycleOwner(owner)
        window.setViewTreeSavedStateRegistryOwner(owner)
        val view: ComposeView = ComposeView(this)
        view.layoutParams = ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        view.setContent {
            val conversation: ConversationState by source.conversation.collectAsState()
            val settings: SettingsState by source.settings.collectAsState()
            val devices: DevicesState by source.devices.collectAsState()
            ConversationUi(
                conversation = conversation,
                devices = devices,
                settings = settings,
                sound = source.sound,
                onConversation = { action: ConversationAction -> source.onConversation(carAction(action = action)) },
                onDevices = source.onDevices,
            )
        }
        setContentView(view)
    }

    override fun onStart() {
        super.onStart()
        owner.moveTo(state = Lifecycle.State.STARTED)
        source.onVisible(true)
    }

    override fun onResume() {
        super.onResume()
        owner.moveTo(state = Lifecycle.State.RESUMED)
    }

    override fun onPause() {
        owner.moveTo(state = Lifecycle.State.STARTED)
        super.onPause()
    }

    override fun onStop() {
        source.onVisible(false)
        owner.moveTo(state = Lifecycle.State.CREATED)
        super.onStop()
    }

    override fun onDestroy() {
        source.onVisible(false)
        owner.moveTo(state = Lifecycle.State.DESTROYED)
        super.onDestroy()
    }
}
