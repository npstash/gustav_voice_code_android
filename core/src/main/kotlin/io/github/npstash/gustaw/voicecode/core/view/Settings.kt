package io.github.npstash.gustaw.voicecode.core.view

import io.github.npstash.gustaw.voicecode.core.config.BACKGROUNDS
import io.github.npstash.gustaw.voicecode.core.config.ConfigKey
import io.github.npstash.gustaw.voicecode.core.config.Configuration
import io.github.npstash.gustaw.voicecode.core.config.LoadedConfig
import io.github.npstash.gustaw.voicecode.core.config.SetResult
import io.github.npstash.gustaw.voicecode.core.config.ValueSource
import io.github.npstash.gustaw.voicecode.core.model.SpeechSide
import io.github.npstash.gustaw.voicecode.core.session.NO_ENGINE_TEXT
import io.github.npstash.gustaw.voicecode.core.session.SpeechEngineUse
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** One value of the configuration. A secret value has no text: `isSet` tells if it has a value. */
data class SettingValue(
    val key: ConfigKey,
    val value: String,
    val source: ValueSource,
    val isSet: Boolean,
    /** A text about the use of the value, e.g. the speech engine of the speech side `app`. */
    val note: String? = null,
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
    /** The background of the view Conversation. */
    val background: String = BACKGROUNDS.first(),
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
    private val speechEngine: StateFlow<SpeechEngineUse>,
    scope: CoroutineScope,
) {
    private val mutableState: MutableStateFlow<SettingsState> = MutableStateFlow(SettingsState())
    private var shownExtra: List<SettingError> = emptyList()

    val state: StateFlow<SettingsState> = mutableState.asStateFlow()

    init {
        reload()
        // A new check of the speech engine changes only its text: the errors that the view shows stay.
        scope.launch { speechEngine.collect { show(extra = shownExtra, pendingConnect = mutableState.value.pendingConnect) } }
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
                // The background applies at once.
                pendingConnect = mutableState.value.pendingConnect || key != ConfigKey.Background,
            )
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

    private fun engineNote(): String = when (val use: SpeechEngineUse = speechEngine.value) {
        is SpeechEngineUse.NotChecked -> "The app checks the speech engine of the phone at the next connect."
        is SpeechEngineUse.Used -> "Speech engine: ${use.name}"
        is SpeechEngineUse.None -> NO_ENGINE_TEXT
    }

    private fun show(extra: List<SettingError>, pendingConnect: Boolean) {
        shownExtra = extra
        val loaded: LoadedConfig = configuration.load()
        mutableState.value = SettingsState(
            values = loaded.values.map { value ->
                SettingValue(
                    key = value.key,
                    value = if (value.key.secret) "" else value.text,
                    source = value.source,
                    isSet = value.text.isNotEmpty(),
                    note = if (value.key == ConfigKey.SpeechSide && loaded.config.speechSide == SpeechSide.App) engineNote() else null,
                )
            },
            errors = loaded.problems.map { SettingError(key = it.key, reason = it.reason) } + extra,
            unknownKeys = loaded.unknownKeys,
            pendingConnect = pendingConnect,
            background = loaded.config.background,
        )
    }
}
