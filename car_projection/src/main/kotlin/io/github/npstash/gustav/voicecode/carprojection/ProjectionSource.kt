package io.github.npstash.gustav.voicecode.carprojection

import io.github.npstash.gustav.voicecode.core.ports.SoundLevel
import io.github.npstash.gustav.voicecode.core.view.ConversationAction
import io.github.npstash.gustav.voicecode.core.view.ConversationState
import io.github.npstash.gustav.voicecode.core.view.DevicesAction
import io.github.npstash.gustav.voicecode.core.view.DevicesState
import io.github.npstash.gustav.voicecode.core.view.SettingsState
import kotlinx.coroutines.flow.StateFlow

/**
 * The states that the projection view draws, and the functions that get its actions.
 * `onVisible` gets true when the view is on the car screen, and false when it goes away.
 */
class ProjectionSource(
    val conversation: StateFlow<ConversationState>,
    val settings: StateFlow<SettingsState>,
    val devices: StateFlow<DevicesState>,
    val sound: () -> SoundLevel,
    val onConversation: (ConversationAction) -> Unit,
    val onDevices: (DevicesAction) -> Unit,
    val onVisible: (Boolean) -> Unit,
)

/** The library makes the car activity by its class. Thus the activity reads its source here. */
internal lateinit var projectionSource: ProjectionSource
    private set

/** The app calls this at its start, before Android makes a service of it. */
fun setProjectionSource(source: ProjectionSource) {
    projectionSource = source
}
