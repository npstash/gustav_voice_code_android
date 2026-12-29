package io.github.npstash.gustav.voicecode.core.view

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

enum class AppView {
    Conversation,
    Commands,
    /** The settings of the app on this phone. */
    Settings,

    /** The settings of the user at the service. */
    UserSettings,
}

data class NavigationState(
    val view: AppView = AppView.Conversation,
)

sealed interface NavigationAction {
    data class Open(val view: AppView) : NavigationAction

    /** Goes to the view Conversation. */
    data object Back : NavigationAction

    /** Ends the connection and the app, with its service. */
    data object Quit : NavigationAction
}

/** The view that the app shows. */
class NavigationLogic(private val onQuit: () -> Unit) {
    private val mutableState: MutableStateFlow<NavigationState> = MutableStateFlow(NavigationState())

    val state: StateFlow<NavigationState> = mutableState.asStateFlow()

    fun onAction(action: NavigationAction) {
        when (action) {
            is NavigationAction.Open -> mutableState.value = NavigationState(view = action.view)
            is NavigationAction.Back -> mutableState.value = NavigationState(view = AppView.Conversation)
            is NavigationAction.Quit -> onQuit()
        }
    }
}
