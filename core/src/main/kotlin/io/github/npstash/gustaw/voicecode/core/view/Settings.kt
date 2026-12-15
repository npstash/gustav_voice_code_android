package io.github.npstash.gustaw.voicecode.core.view

import io.github.npstash.gustaw.voicecode.core.config.ConfigKey
import io.github.npstash.gustaw.voicecode.core.config.Configuration
import io.github.npstash.gustaw.voicecode.core.config.LoadedConfig
import io.github.npstash.gustaw.voicecode.core.config.SetResult
import io.github.npstash.gustaw.voicecode.core.config.ValueSource
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** One value of the configuration. A secret value has no text: `isSet` tells if it has a value. */
data class SettingValue(
    val key: ConfigKey,
    val value: String,
    val source: ValueSource,
    val isSet: Boolean,
)

/** The reason of a value that is not valid. `key` is null for the local file as a whole. */
data class SettingError(
    val key: ConfigKey?,
    val reason: String,
)

data class SettingsState(
    val values: List<SettingValue> = emptyList(),
    val errors: List<SettingError> = emptyList(),
    val unknownKeys: List<String> = emptyList(),
    val pendingConnect: Boolean = false,
)

sealed interface SettingsAction {
    data class Set(val key: ConfigKey, val value: String) : SettingsAction {
        /** The value can be the password: the text form does not have it. */
        override fun toString(): String = "Set(key=$key)"
    }

    data class Reset(val key: ConfigKey) : SettingsAction
}

/** The logic of the view Settings: shows and changes the local configuration. */
class SettingsLogic(
    private val configuration: Configuration,
) {
    private val mutableState: MutableStateFlow<SettingsState> = MutableStateFlow(SettingsState())

    val state: StateFlow<SettingsState> = mutableState.asStateFlow()

    init {
        reload()
    }

    fun onAction(action: SettingsAction) {
        when (action) {
            is SettingsAction.Set -> when (
                val result: SetResult = configuration.set(key = action.key, text = action.value)
            ) {
                is SetResult.Written -> show(extra = emptyList(), pendingConnect = true)
                is SetResult.NotValid -> show(
                    extra = listOf(SettingError(key = action.key, reason = result.reason)),
                    pendingConnect = mutableState.value.pendingConnect,
                )
            }
            is SettingsAction.Reset -> {
                configuration.reset(key = action.key)
                show(extra = emptyList(), pendingConnect = true)
            }
        }
    }

    /** Reads the configuration files again. */
    fun reload() {
        show(extra = emptyList(), pendingConnect = mutableState.value.pendingConnect)
    }

    /** Shows the keys that a connect needs and that have no value. */
    fun showMissing(keys: List<ConfigKey>) {
        show(
            extra = keys.map { SettingError(key = it, reason = "A connect needs this value") },
            pendingConnect = mutableState.value.pendingConnect,
        )
    }

    /** A connect started: it uses each change. */
    fun connectStarted() {
        show(extra = emptyList(), pendingConnect = false)
    }

    private fun show(extra: List<SettingError>, pendingConnect: Boolean) {
        val loaded: LoadedConfig = configuration.load()
        mutableState.value = SettingsState(
            values = loaded.values.map { value ->
                SettingValue(
                    key = value.key,
                    value = if (value.key.secret) "" else value.text,
                    source = value.source,
                    isSet = value.text.isNotEmpty(),
                )
            },
            errors = loaded.problems.map { SettingError(key = it.key, reason = it.reason) } + extra,
            unknownKeys = loaded.unknownKeys,
            pendingConnect = pendingConnect,
        )
    }
}
