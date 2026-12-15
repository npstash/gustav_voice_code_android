package io.github.npstash.gustaw.voicecode.core.view

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

enum class AppView {
    Conversation,
    Commands,
    Devices,
    Settings,
}

data class NavigationState(
    val view: AppView = AppView.Conversation,
)

sealed interface NavigationAction {
    data class Open(val view: AppView) : NavigationAction

    /** Goes to the view Conversation. */
    data object Back : NavigationAction
}

/** The view that the app shows. */
class NavigationLogic {
    private val mutableState: MutableStateFlow<NavigationState> = MutableStateFlow(NavigationState())

    val state: StateFlow<NavigationState> = mutableState.asStateFlow()

    fun onAction(action: NavigationAction) {
        mutableState.value = when (action) {
            is NavigationAction.Open -> NavigationState(view = action.view)
            is NavigationAction.Back -> NavigationState(view = AppView.Conversation)
        }
    }
}
