package io.github.npstash.gustav.voicecode.core.view

import io.github.npstash.gustav.voicecode.core.config.BACKGROUNDS
import io.github.npstash.gustav.voicecode.core.config.ConfigKey
import io.github.npstash.gustav.voicecode.core.config.HIGHLIGHT_REACH_DEFAULT
import io.github.npstash.gustav.voicecode.core.config.LIVE_KEYS
import io.github.npstash.gustav.voicecode.core.config.Configuration
import io.github.npstash.gustav.voicecode.core.config.LoadedConfig
import io.github.npstash.gustav.voicecode.core.config.SetResult
import io.github.npstash.gustav.voicecode.core.config.ValueSource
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
    val pendingConnect: Boolean = false,
    /** The background of the view Conversation. */
    val background: String = BACKGROUNDS.first(),
    /** The letters on each side of the peak of the highlight of the spoken words. */
    val highlightReach: Int = HIGHLIGHT_REACH_DEFAULT,
)

sealed interface SettingsAction {
    data class Set(val key: ConfigKey, val value: String) : SettingsAction {
        /** The value can be the password: the text form does not have it. */
        override fun toString(): String = "Set(key=$key)"
    }

    data class Reset(val key: ConfigKey) : SettingsAction
}

/**
 * The logic of the view Settings: shows and changes the local configuration. ``onChange`` gets each key whose value
 * was written.
 */
class SettingsLogic(private val configuration: Configuration, private val onChange: (ConfigKey) -> Unit = {}) {
    private val mutableState: MutableStateFlow<SettingsState> = MutableStateFlow(SettingsState())

    val state: StateFlow<SettingsState> = mutableState.asStateFlow()

    init {
        reload()
    }

    fun onAction(action: SettingsAction) {
        val key: ConfigKey = when (action) {
            is SettingsAction.Set -> action.key
            is SettingsAction.Reset -> action.key
        }
        val result: SetResult = when (action) {
            is SettingsAction.Set -> configuration.set(key = action.key, text = action.value)
            is SettingsAction.Reset -> configuration.reset(key = action.key)
        }
        when (result) {
            is SetResult.Written -> show(
                extra = emptyList(),
                // Some keys apply at once, e.g. the background and the guard.
                pendingConnect = mutableState.value.pendingConnect || key !in LIVE_KEYS,
            ).also { onChange(key) }
            is SetResult.NotValid -> show(
                extra = listOf(SettingError(key = key, reason = result.reason)),
                pendingConnect = mutableState.value.pendingConnect,
            )
            is SetResult.NotWritten -> show(
                extra = listOf(SettingError(key = key, reason = result.reason)),
                pendingConnect = mutableState.value.pendingConnect,
            )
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
            pendingConnect = pendingConnect,
            background = loaded.config.background,
            highlightReach = loaded.config.highlightReach,
        )
    }
}
