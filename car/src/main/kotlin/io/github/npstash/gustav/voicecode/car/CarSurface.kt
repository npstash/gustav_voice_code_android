package io.github.npstash.gustav.voicecode.car

import android.app.Presentation
import android.graphics.Rect
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.view.Surface
import androidx.car.app.CarContext
import androidx.car.app.SurfaceCallback
import androidx.car.app.SurfaceContainer
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.unit.IntRect
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.savedstate.SavedStateRegistry
import androidx.savedstate.SavedStateRegistryController
import androidx.savedstate.SavedStateRegistryOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import io.github.npstash.gustav.voicecode.background.BackgroundStyle
import io.github.npstash.gustav.voicecode.core.ports.SoundLevel
import io.github.npstash.gustav.voicecode.core.view.ConversationState
import io.github.npstash.gustav.voicecode.core.view.SettingsState
import kotlinx.coroutines.flow.StateFlow

/** The name of the virtual display of the car surface. */
private const val DISPLAY_NAME: String = "VoiceCodeCar"

/**
 * The life of the views on one surface. A Compose view outside an activity needs a lifecycle and a saved state.
 * The owner ends with its surface.
 */
private class SurfaceOwner : SavedStateRegistryOwner {
    private val registry: LifecycleRegistry = LifecycleRegistry(this)
    private val savedState: SavedStateRegistryController = SavedStateRegistryController.create(this)

    override val lifecycle: Lifecycle
        get() = registry

    override val savedStateRegistry: SavedStateRegistry
        get() = savedState.savedStateRegistry

    fun start() {
        savedState.performRestore(null)
        registry.currentState = Lifecycle.State.RESUMED
    }

    fun end() {
        registry.currentState = Lifecycle.State.DESTROYED
    }
}

/** The drawing on one surface. */
private class Drawing(val display: VirtualDisplay, val presentation: Presentation, val view: ComposeView, val owner: SurfaceOwner)

/**
 * Draws the conversation on the surface that the host gives, with a virtual display and a presentation.
 * The host calls each function on the main thread.
 */
internal class CarSurface(
    private val carContext: CarContext,
    private val conversation: StateFlow<ConversationState>,
    private val settings: StateFlow<SettingsState>,
    private val sound: () -> SoundLevel,
) : SurfaceCallback {
    private val visibleArea: MutableState<IntRect?> = mutableStateOf(value = null)
    /** The position of the list of the entries. It stays when a new surface comes. */
    internal val entries: LazyListState = LazyListState()
    private var drawing: Drawing? = null

    override fun onSurfaceAvailable(surfaceContainer: SurfaceContainer) {
        // A new surface replaces the one before.
        release()
        val surface: Surface = surfaceContainer.surface ?: return
        val displays: DisplayManager = carContext.getSystemService(DisplayManager::class.java)
        val display: VirtualDisplay = displays.createVirtualDisplay(
            DISPLAY_NAME,
            surfaceContainer.width,
            surfaceContainer.height,
            surfaceContainer.dpi,
            surface,
            DisplayManager.VIRTUAL_DISPLAY_FLAG_OWN_CONTENT_ONLY,
        )
        val owner: SurfaceOwner = SurfaceOwner()
        owner.start()
        val presentation: Presentation = Presentation(carContext, display.display)
        val view: ComposeView = ComposeView(presentation.context)
        view.setViewTreeLifecycleOwner(owner)
        view.setViewTreeSavedStateRegistryOwner(owner)
        view.setContent {
            val state: ConversationState by conversation.collectAsState()
            val shown: SettingsState by settings.collectAsState()
            // The background is the one that the user selected for the phone.
            val background: BackgroundStyle = BackgroundStyle.entries.firstOrNull { it.id == shown.background } ?: BackgroundStyle.Plain
            CarConversationView(state = state, background = background, sound = sound, visibleArea = visibleArea.value, entries = entries)
        }
        presentation.setContentView(view)
        presentation.show()
        drawing = Drawing(display = display, presentation = presentation, view = view, owner = owner)
    }

    override fun onVisibleAreaChanged(visibleArea: Rect) {
        this.visibleArea.value = IntRect(left = visibleArea.left, top = visibleArea.top, right = visibleArea.right, bottom = visibleArea.bottom)
    }

    override fun onScroll(distanceX: Float, distanceY: Float) {
        // The first item of the list is the newest entry, at the bottom: a move of the content up shows newer entries.
        entries.dispatchRawDelta(delta = -distanceY)
    }

    override fun onSurfaceDestroyed(surfaceContainer: SurfaceContainer) {
        release()
    }

    /** Ends the drawing on the surface, if there is one. */
    fun release() {
        val current: Drawing = drawing ?: return
        drawing = null
        current.view.disposeComposition()
        current.presentation.dismiss()
        current.owner.end()
        current.display.release()
    }
}
