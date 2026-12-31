package io.github.npstash.gustav.voicecode.carprojection

import io.github.npstash.gustav.voicecode.core.ports.AppLog
import io.github.npstash.gustav.voicecode.core.ports.SoundLevel
import io.github.npstash.gustav.voicecode.core.view.CommandsAction
import io.github.npstash.gustav.voicecode.core.view.CommandsState
import io.github.npstash.gustav.voicecode.core.view.ConversationAction
import io.github.npstash.gustav.voicecode.core.view.ConversationState
import io.github.npstash.gustav.voicecode.core.view.DevicesAction
import io.github.npstash.gustav.voicecode.core.view.DevicesState
import io.github.npstash.gustav.voicecode.core.view.SettingsAction
import io.github.npstash.gustav.voicecode.core.view.SettingsState
import kotlin.time.Duration
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch

/**
 * The states that the projection view draws, and the functions that get its actions.
 * `elapsed` gives the time of the clock of the app for the highlight of the spoken words.
 * `onVisible` gets true when the view is on the car screen, and false when it goes away.
 * `callStarts` gives one item each time the call of the app becomes active.
 */
class ProjectionSource(
    val conversation: StateFlow<ConversationState>,
    val commands: StateFlow<CommandsState>,
    val settings: StateFlow<SettingsState>,
    val devices: StateFlow<DevicesState>,
    val sound: () -> SoundLevel,
    val elapsed: () -> Duration,
    val onConversation: (ConversationAction) -> Unit,
    val onCommands: (CommandsAction) -> Unit,
    val onDevices: (DevicesAction) -> Unit,
    val onSettings: (SettingsAction) -> Unit,
    val onVisible: (Boolean) -> Unit,
    val callStarts: Flow<Unit>,
    val log: AppLog,
)

/** The host makes the car screen by its class. Thus the screen reads its source here. */
internal lateinit var projectionSource: ProjectionSource
    private set

/** The app calls this at its start, before Android makes a service of it. */
fun setProjectionSource(source: ProjectionSource) {
    projectionSource = source
    screenReturn = ScreenReturn(log = source.log)
    CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate).launch {
        source.callStarts.collect { screenReturn.onCallStart() }
    }
}

/** The return of the car view to the front after a call of the app. */
internal lateinit var screenReturn: ScreenReturn
    private set

/**
 * The car screens that the car shows now. The host can make a new screen before it destroys the old one.
 * Thus the view is visible while one screen or more is in the set.
 */
internal class VisibleScreens {
    private val screens: MutableSet<ProjectionCarScreen> = mutableSetOf()

    fun show(screen: ProjectionCarScreen) {
        screens.add(screen)
        projectionSource.onVisible(true)
    }

    fun hide(screen: ProjectionCarScreen) {
        screens.remove(screen)
        projectionSource.onVisible(screens.isNotEmpty())
    }

    /** The host is gone: it tells no screen. */
    fun clear() {
        screens.clear()
        projectionSource.onVisible(false)
    }
}

internal val visibleScreens: VisibleScreens = VisibleScreens()
