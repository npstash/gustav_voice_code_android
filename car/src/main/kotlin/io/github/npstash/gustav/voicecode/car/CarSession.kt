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
import io.github.npstash.gustav.voicecode.core.view.DevicesAction
import io.github.npstash.gustav.voicecode.core.view.DevicesState
import io.github.npstash.gustav.voicecode.core.view.SettingsState
import kotlinx.coroutines.flow.StateFlow

/**
 * The car view on one car screen: the surface with the conversation and the template with the controls.
 * It draws the states and sends the actions of the view Conversation, as the phone UI does.
 * `settings` gives the background that the user selected. `devices` gives the audio devices for the second screen.
 * `onVisible` gets true when the car view is on the car screen, and false when it goes away.
 */
fun carSession(
    conversation: StateFlow<ConversationState>,
    settings: StateFlow<SettingsState>,
    onConversation: (ConversationAction) -> Unit,
    devices: StateFlow<DevicesState>,
    onDevices: (DevicesAction) -> Unit,
    sound: () -> SoundLevel,
    onVisible: (Boolean) -> Unit,
): Session = ConversationCarSession(
    conversation = conversation,
    settings = settings,
    onConversation = onConversation,
    devices = devices,
    onDevices = onDevices,
    sound = sound,
    onVisible = onVisible,
)

private class ConversationCarSession(
    private val conversation: StateFlow<ConversationState>,
    private val settings: StateFlow<SettingsState>,
    private val onConversation: (ConversationAction) -> Unit,
    private val devices: StateFlow<DevicesState>,
    private val onDevices: (DevicesAction) -> Unit,
    private val sound: () -> SoundLevel,
    private val onVisible: (Boolean) -> Unit,
) : Session() {
    init {
        lifecycle.addObserver(
            object : DefaultLifecycleObserver {
                override fun onStart(owner: LifecycleOwner) {
                    onVisible(true)
                }

                override fun onStop(owner: LifecycleOwner) {
                    onVisible(false)
                }

                override fun onDestroy(owner: LifecycleOwner) {
                    onVisible(false)
                }
            },
        )
    }

    override fun onCreateScreen(intent: Intent): Screen {
        val surface: CarSurface = CarSurface(carContext = carContext, conversation = conversation, settings = settings, sound = sound)
        carContext.getCarService(AppManager::class.java).setSurfaceCallback(surface)
        lifecycle.addObserver(
            object : DefaultLifecycleObserver {
                override fun onDestroy(owner: LifecycleOwner) {
                    surface.release()
                }
            },
        )
        return ConversationCarScreen(
            carContext = carContext,
            conversation = conversation,
            onConversation = onConversation,
            devices = devices,
            onDevices = onDevices,
        )
    }
}
