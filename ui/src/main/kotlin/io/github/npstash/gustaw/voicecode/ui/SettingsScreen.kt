package io.github.npstash.gustaw.voicecode.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import io.github.npstash.gustaw.voicecode.core.config.BACKGROUNDS
import io.github.npstash.gustaw.voicecode.core.config.ConfigKey
import io.github.npstash.gustaw.voicecode.core.config.ValueSource
import io.github.npstash.gustaw.voicecode.core.view.DevicesAction
import io.github.npstash.gustaw.voicecode.core.view.DevicesState
import io.github.npstash.gustaw.voicecode.core.view.SettingValue
import io.github.npstash.gustaw.voicecode.core.view.SettingsAction
import io.github.npstash.gustaw.voicecode.core.view.SettingsState
import io.github.npstash.gustaw.voicecode.theme.Spacing
import io.github.npstash.gustaw.voicecode.theme.signalColors

/** The values of a key that has a fixed list. */
private fun choices(key: ConfigKey): List<String>? = when (key) {
    ConfigKey.SpeechSide -> listOf("service", "app")
    ConfigKey.Background -> BACKGROUNDS
    else -> null
}

@Composable
internal fun SettingsScreen(
    state: SettingsState,
    devices: DevicesState,
    onAction: (SettingsAction) -> Unit,
    onDevices: (DevicesAction) -> Unit,
) {
    var editing: ConfigKey? by rememberSaveable { mutableStateOf(null) }
    Column(
        modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(Spacing.m),
        verticalArrangement = Arrangement.spacedBy(Spacing.s),
    ) {
        Text(text = "Settings", style = MaterialTheme.typography.titleLarge)
        if (state.pendingConnect) {
            Text(
                text = "Applies at the next login, also at an automatic one",
                style = MaterialTheme.typography.labelLarge,
                color = signalColors.caution,
            )
        }
        for (error in state.errors.filter { it.key == null }) {
            Text(text = error.reason, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error)
        }
        for (value in state.values) {
            SettingCard(
                value = value,
                reasons = state.errors.filter { it.key == value.key }.map { it.reason },
                onEdit = { editing = value.key },
                onReset = { onAction(SettingsAction.Reset(key = value.key)) },
            )
        }
        DeviceSettings(devices = devices.known, onAction = onDevices)
        if (state.unknownKeys.isNotEmpty()) {
            Text(
                text = "Keys of the local file that the app does not use: ${state.unknownKeys.joinToString()}",
                style = MaterialTheme.typography.bodyMedium,
                color = signalColors.caution,
            )
        }
    }
    val key: ConfigKey? = editing
    val edited: SettingValue? = state.values.firstOrNull { it.key == key }
    if (key != null && edited != null) {
        EditDialog(
            value = edited,
            onSet = { text ->
                onAction(SettingsAction.Set(key = key, value = text))
                editing = null
            },
            onClose = { editing = null },
        )
    }
}

@Composable
private fun SettingCard(value: SettingValue, reasons: List<String>, onEdit: () -> Unit, onReset: () -> Unit) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
    ) {
        Column(modifier = Modifier.padding(start = Spacing.l, end = Spacing.s, top = Spacing.m, bottom = Spacing.xs)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(text = keyLabel(value.key), style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                Text(
                    text = if (value.source == ValueSource.Local) "local" else "default",
                    style = MaterialTheme.typography.labelMedium,
                    color = if (value.source == ValueSource.Local) {
                        MaterialTheme.colorScheme.primary
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                    modifier = Modifier.padding(end = Spacing.s),
                )
            }
            Text(text = shownValue(value), style = MaterialTheme.typography.bodyLarge)
            Text(
                text = value.key.wireName,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            value.note?.let { note ->
                Text(text = note, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            for (reason in reasons) {
                Text(text = reason, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error)
            }
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                TextButton(onClick = onReset, enabled = value.source == ValueSource.Local) { Text(text = "Reset") }
                TextButton(onClick = onEdit) { Text(text = "Change") }
            }
        }
    }
}

@Composable
private fun EditDialog(value: SettingValue, onSet: (String) -> Unit, onClose: () -> Unit) {
    var text: String by remember(value.key) { mutableStateOf(value.value) }
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text(text = keyLabel(value.key)) },
        text = {
            val fixed: List<String>? = choices(key = value.key)
            if (fixed != null) {
                Column {
                    for (side in fixed) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            RadioButton(selected = text == side, onClick = { text = side })
                            Text(text = side)
                        }
                    }
                }
            } else {
                OutlinedTextField(
                    value = text,
                    onValueChange = { text = it },
                    singleLine = true,
                    visualTransformation = if (value.key.secret) PasswordVisualTransformation() else VisualTransformation.None,
                    keyboardOptions = KeyboardOptions(keyboardType = keyboardType(value.key)),
                )
            }
        },
        confirmButton = { TextButton(onClick = { onSet(text) }) { Text(text = "Set") } },
        dismissButton = { TextButton(onClick = onClose) { Text(text = "Cancel") } },
    )
}

private fun shownValue(value: SettingValue): String = when {
    value.key.secret -> if (value.isSet) "set" else "not set"
    value.isSet -> value.value
    else -> "not set"
}

private fun keyLabel(key: ConfigKey): String = when (key) {
    ConfigKey.ServiceUrl -> "Address of the service"
    ConfigKey.User -> "User"
    ConfigKey.Password -> "Password"
    ConfigKey.SpeechSide -> "Speech side"
    ConfigKey.LoginTimeoutS -> "Login timeout (s)"
    ConfigKey.RejoinIntervalS -> "Rejoin interval (s)"
    ConfigKey.ChatEntriesMax -> "Conversation entries"
    ConfigKey.Background -> "Background"
}

private fun keyboardType(key: ConfigKey): KeyboardType = when (key) {
    ConfigKey.ServiceUrl -> KeyboardType.Uri
    ConfigKey.Password -> KeyboardType.Password
    ConfigKey.LoginTimeoutS, ConfigKey.RejoinIntervalS -> KeyboardType.Decimal
    ConfigKey.ChatEntriesMax -> KeyboardType.Number
    ConfigKey.User, ConfigKey.SpeechSide, ConfigKey.Background -> KeyboardType.Ascii
}
