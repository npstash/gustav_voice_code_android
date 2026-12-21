package io.github.npstash.gustav.voicecode.car

import android.content.Intent
import androidx.car.app.AppManager
import androidx.car.app.Screen
import androidx.car.app.Session
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import io.github.npstash.gustav.voicecode.core.ports.SoundLevel
import io.github.npstash.gustav.voicecode.core.view.ConversationAction
import io.github.npstash.gustav.voicecode.core.view.ConversationState
import kotlinx.coroutines.flow.StateFlow

/**
 * The car view on one car screen: the surface with the conversation and the template with the controls.
 * It draws the states and sends the actions of the view Conversation, as the phone UI does.
 */
fun carSession(
    conversation: StateFlow<ConversationState>,
    onConversation: (ConversationAction) -> Unit,
    sound: () -> SoundLevel,
): Session = ConversationCarSession(conversation = conversation, onConversation = onConversation, sound = sound)

private class ConversationCarSession(
    private val conversation: StateFlow<ConversationState>,
    private val onConversation: (ConversationAction) -> Unit,
    private val sound: () -> SoundLevel,
) : Session() {
    override fun onCreateScreen(intent: Intent): Screen {
        val surface: CarSurface = CarSurface(carContext = carContext, conversation = conversation, sound = sound)
        carContext.getCarService(AppManager::class.java).setSurfaceCallback(surface)
        lifecycle.addObserver(
            object : DefaultLifecycleObserver {
                override fun onDestroy(owner: LifecycleOwner) {
                    surface.release()
                }
            },
        )
        return ConversationCarScreen(carContext = carContext, conversation = conversation, onConversation = onConversation)
    }
}
