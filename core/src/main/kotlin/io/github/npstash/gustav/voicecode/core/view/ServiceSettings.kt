package io.github.npstash.gustav.voicecode.core.view

import io.github.npstash.gustav.voicecode.core.config.ConfigKey
import io.github.npstash.gustav.voicecode.core.config.Configuration
import io.github.npstash.gustav.voicecode.core.config.SetResult
import io.github.npstash.gustav.voicecode.core.model.ConnectionChange
import io.github.npstash.gustav.voicecode.core.model.ConnectionState
import io.github.npstash.gustav.voicecode.core.model.ContentItem
import io.github.npstash.gustav.voicecode.core.model.PasswordItem
import io.github.npstash.gustav.voicecode.core.model.SettingsItem
import io.github.npstash.gustav.voicecode.core.model.UserSetting
import io.github.npstash.gustav.voicecode.core.session.CallResult
import io.github.npstash.gustav.voicecode.core.session.Session
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** The reason of a request that the service refused. `name` is the setting of the change, or null for the list. */
data class ServiceSettingError(
    val name: String?,
    val reason: String,
)

/** The state of a change of the password. */
sealed interface PasswordState {
    data object Idle : PasswordState

    data object Running : PasswordState

    data object Changed : PasswordState

    data class Refused(val reason: String) : PasswordState
}

data class ServiceSettingsState(
    /** The app has a connection: the settings can change. */
    val available: Boolean = false,
    val settings: List<UserSetting> = emptyList(),
    val running: Boolean = false,
    val error: ServiceSettingError? = null,
    val password: PasswordState = PasswordState.Idle,
    /** The load of the last change `Connected`. */
    val load: Int = 0,
)

sealed interface ServiceSettingsAction {
    /** Reads the settings of the service again. */
    data object Refresh : ServiceSettingsAction

    /** Without a value, the setting goes back to the default of the service. */
    data class Set(val name: String, val value: String?) : ServiceSettingsAction

    data class ChangePassword(val current: String, val new: String, val repeated: String) : ServiceSettingsAction {
        override fun toString(): String = "ChangePassword"
    }

    /** The view does not show the result of the last change of the password any more. */
    data object PasswordSeen : ServiceSettingsAction
}

/**
 * The logic of the settings of the user at the service and of the password. The service keeps them: the app shows
 * them only during a connection. `onPasswordStored` tells that the local configuration has the new password.
 */
class ServiceSettingsLogic(
    private val session: Session,
    private val configuration: Configuration,
    private val scope: CoroutineScope,
    private val onPasswordStored: () -> Unit,
) {
    /** A request without its result. */
    private sealed interface Request {
        val id: String

        class Settings(override val id: String, val name: String?) : Request

        class Password(override val id: String, val new: String) : Request
    }

    private val mutableState: MutableStateFlow<ServiceSettingsState> = MutableStateFlow(ServiceSettingsState())
    private var settingsRequest: Request.Settings? = null
    private var passwordRequest: Request.Password? = null

    val state: StateFlow<ServiceSettingsState> = mutableState.asStateFlow()

    fun onAction(action: ServiceSettingsAction) {
        when (action) {
            is ServiceSettingsAction.Refresh -> ask(name = null) { id -> session.requestSettings(request = id) }
            is ServiceSettingsAction.Set -> ask(name = action.name) { id ->
                session.changeSetting(request = id, name = action.name, value = action.value)
            }
            is ServiceSettingsAction.ChangePassword -> changePassword(action = action)
            is ServiceSettingsAction.PasswordSeen -> mutableState.update { state ->
                if (state.password is PasswordState.Running) state else state.copy(password = PasswordState.Idle)
            }
        }
    }

    /** Gets one content item of the service. */
    fun receive(item: ContentItem) {
        when (item) {
            is SettingsItem -> showSettings(item = item)
            is PasswordItem -> showPassword(item = item)
            else -> Unit
        }
    }

    /** Gets one change of the connection state. */
    fun connectionChanged(change: ConnectionChange) {
        val connected: Boolean = change.connection == ConnectionState.Connected
        if (connected && change.load == mutableState.value.load) {
            mutableState.update { it.copy(available = true) }
            return
        }
        if (connected || change.connection != ConnectionState.Reconnecting) {
            // The results of the requests before do not come any more.
            val lost: Boolean = passwordRequest != null
            settingsRequest = null
            passwordRequest = null
            mutableState.value = ServiceSettingsState(
                available = connected,
                settings = if (connected) mutableState.value.settings else emptyList(),
                password = if (lost) PasswordState.Refused(reason = LOST_TEXT) else mutableState.value.password,
                load = if (connected) change.load else 0,
            )
        } else {
            mutableState.update { it.copy(available = false) }
        }
    }

    private fun ask(name: String?, call: suspend (String) -> CallResult) {
        if (!mutableState.value.available || mutableState.value.running) {
            return
        }
        val request = Request.Settings(id = session.newRequest(), name = name)
        settingsRequest = request
        mutableState.update { it.copy(running = true, error = null) }
        scope.launch {
            val result: CallResult = call(request.id)
            if (result is CallResult.Failed && settingsRequest === request) {
                settingsRequest = null
                mutableState.update {
                    it.copy(running = false, error = ServiceSettingError(name = name, reason = result.message))
                }
            }
        }
    }

    private fun showSettings(item: SettingsItem) {
        val request: Request.Settings? = settingsRequest?.takeIf { it.id == item.request }
        if (request != null) {
            settingsRequest = null
        }
        mutableState.update { state ->
            state.copy(
                settings = item.settings ?: state.settings,
                running = if (request != null) false else state.running,
                error = item.error?.let { ServiceSettingError(name = request?.name, reason = it) },
            )
        }
    }

    private fun changePassword(action: ServiceSettingsAction.ChangePassword) {
        if (!mutableState.value.available || passwordRequest != null) {
            return
        }
        if (action.new != action.repeated) {
            mutableState.update { it.copy(password = PasswordState.Refused(reason = NOT_EQUAL_TEXT)) }
            return
        }
        val request = Request.Password(id = session.newRequest(), new = action.new)
        passwordRequest = request
        mutableState.update { it.copy(password = PasswordState.Running) }
        scope.launch {
            val result: CallResult =
                session.changePassword(request = request.id, current = action.current, new = action.new)
            if (result is CallResult.Failed && passwordRequest === request) {
                passwordRequest = null
                mutableState.update { it.copy(password = PasswordState.Refused(reason = result.message)) }
            }
        }
    }

    /** The service has the new password: the app stores it for the next login. */
    private fun showPassword(item: PasswordItem) {
        val request: Request.Password = passwordRequest?.takeIf { it.id == item.request } ?: return
        passwordRequest = null
        val error: String? = item.error ?: when (
            val stored: SetResult = configuration.set(key = ConfigKey.Password, text = request.new)
        ) {
            is SetResult.Written -> null
            is SetResult.NotValid -> "$NOT_STORED_TEXT ${stored.reason}"
            is SetResult.NotWritten -> "$NOT_STORED_TEXT ${stored.reason}"
        }
        if (error == null) {
            onPasswordStored()
        }
        mutableState.update {
            it.copy(password = if (error == null) PasswordState.Changed else PasswordState.Refused(reason = error))
        }
    }

    private companion object {
        const val NOT_EQUAL_TEXT: String = "The two texts of the new password are different."
        const val LOST_TEXT: String = "The connection ended before the result. The password can be the new one."
        const val NOT_STORED_TEXT: String = "The service has the new password, but the app did not store it:"
    }
}
