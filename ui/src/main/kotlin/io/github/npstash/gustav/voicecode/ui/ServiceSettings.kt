package io.github.npstash.gustav.voicecode.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import io.github.npstash.gustav.voicecode.core.model.SettingKind
import io.github.npstash.gustav.voicecode.core.model.UserSetting
import io.github.npstash.gustav.voicecode.core.view.PasswordState
import io.github.npstash.gustav.voicecode.core.view.ServiceSettingsAction
import io.github.npstash.gustav.voicecode.core.view.ServiceSettingsState
import io.github.npstash.gustav.voicecode.theme.Spacing

/** The view User settings: the settings of the user at the service, and the change of the password. The service keeps them. */
@Composable
internal fun UserSettingsScreen(state: ServiceSettingsState, onAction: (ServiceSettingsAction) -> Unit) {
    var editing: String? by rememberSaveable { mutableStateOf(null) }
    var changesPassword: Boolean by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(state.load, state.available) {
        if (state.available) {
            onAction(ServiceSettingsAction.Refresh)
        }
    }
    Column(
        modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(Spacing.m),
        verticalArrangement = Arrangement.spacedBy(Spacing.s),
    ) {
        Text(text = "User settings", style = MaterialTheme.typography.titleLarge)
        if (!state.available) {
            Text(text = "They show during a connection.", style = MaterialTheme.typography.bodyMedium)
        } else {
            state.error?.takeIf { error -> state.settings.none { it.name == error.name } }?.let { ErrorText(text = it.reason) }
            for (setting in state.settings) {
                UserSettingCard(
                    setting = setting,
                    reason = state.error?.takeIf { it.name == setting.name }?.reason,
                    enabled = !state.running,
                    onEdit = { editing = setting.name },
                    onReset = { onAction(ServiceSettingsAction.Set(name = setting.name, value = null)) },
                )
            }
            PasswordCard(
                state = state.password,
                onEdit = {
                    onAction(ServiceSettingsAction.PasswordSeen)
                    changesPassword = true
                },
            )
        }
    }
    val edited: UserSetting? = state.settings.firstOrNull { it.name == editing }
    if (edited != null && state.available) {
        UserSettingDialog(
            setting = edited,
            onSet = { value ->
                onAction(ServiceSettingsAction.Set(name = edited.name, value = value))
                editing = null
            },
            onClose = { editing = null },
        )
    }
    if (changesPassword && state.available) {
        PasswordDialog(
            onSet = { change ->
                onAction(change)
                changesPassword = false
            },
            onClose = { changesPassword = false },
        )
    }
}

@Composable
private fun ErrorText(text: String) {
    Text(text = text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error)
}

@Composable
private fun ServiceCard(title: String, source: String?, content: @Composable () -> Unit) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
    ) {
        Column(modifier = Modifier.padding(start = Spacing.l, end = Spacing.s, top = Spacing.m, bottom = Spacing.xs)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(text = title, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                if (source != null) {
                    Text(
                        text = source,
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(end = Spacing.s),
                    )
                }
            }
            content()
        }
    }
}

@Composable
private fun UserSettingCard(setting: UserSetting, reason: String?, enabled: Boolean, onEdit: () -> Unit, onReset: () -> Unit) {
    ServiceCard(title = setting.title, source = if (setting.isDefault) "default" else "yours") {
        Text(text = titleOf(setting = setting, value = setting.value), style = MaterialTheme.typography.bodyLarge)
        if (reason != null) {
            ErrorText(text = reason)
        }
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
            TextButton(onClick = onReset, enabled = enabled && !setting.isDefault) { Text(text = "Reset") }
            TextButton(onClick = onEdit, enabled = enabled && canChange(setting = setting)) { Text(text = "Change") }
        }
    }
}

@Composable
private fun PasswordCard(state: PasswordState, onEdit: () -> Unit) {
    ServiceCard(title = "Password at the service", source = null) {
        when (state) {
            is PasswordState.Idle -> Unit
            is PasswordState.Running -> Text(text = "The service changes the password", style = MaterialTheme.typography.bodyMedium)
            is PasswordState.Changed -> Text(text = "The password is changed", style = MaterialTheme.typography.bodyMedium)
            is PasswordState.Refused -> ErrorText(text = state.reason)
        }
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
            TextButton(onClick = onEdit, enabled = state !is PasswordState.Running) { Text(text = "Change password") }
        }
    }
}

@Composable
private fun UserSettingDialog(setting: UserSetting, onSet: (String) -> Unit, onClose: () -> Unit) {
    var value: String by rememberSaveable(setting.name) { mutableStateOf(setting.value) }
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text(text = setting.title) },
        text = {
            if (setting.kind == SettingKind.Choice) {
                Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                    for (option in setting.values) {
                        Row(
                            modifier = Modifier.fillMaxWidth().selectable(
                                selected = value == option.value,
                                role = Role.RadioButton,
                                onClick = { value = option.value },
                            ).padding(vertical = Spacing.s),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            RadioButton(selected = value == option.value, onClick = null)
                            Text(text = option.title, modifier = Modifier.padding(start = Spacing.s))
                        }
                    }
                }
            } else {
                OutlinedTextField(
                    value = value,
                    onValueChange = { value = it },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Ascii),
                )
            }
        },
        confirmButton = { TextButton(onClick = { onSet(value) }) { Text(text = "Set") } },
        dismissButton = { TextButton(onClick = onClose) { Text(text = "Cancel") } },
    )
}

/** The texts of the fields stay only in the memory of the dialog: the saved state of the app never has them. */
@Composable
private fun PasswordDialog(onSet: (ServiceSettingsAction.ChangePassword) -> Unit, onClose: () -> Unit) {
    var change: ServiceSettingsAction.ChangePassword by remember {
        mutableStateOf(ServiceSettingsAction.ChangePassword(current = "", new = "", repeated = ""))
    }
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text(text = "Change password") },
        text = { PasswordFields(change = change, onChange = { change = it }) },
        confirmButton = {
            TextButton(onClick = { onSet(change) }, enabled = isComplete(change = change)) { Text(text = "Change") }
        },
        dismissButton = { TextButton(onClick = onClose) { Text(text = "Cancel") } },
    )
}

internal fun isComplete(change: ServiceSettingsAction.ChangePassword): Boolean =
    change.current.isNotEmpty() && change.new.isNotEmpty() && change.repeated.isNotEmpty()

@Composable
internal fun PasswordFields(
    change: ServiceSettingsAction.ChangePassword,
    onChange: (ServiceSettingsAction.ChangePassword) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(Spacing.s)) {
        PasswordField(label = "Current password", value = change.current, onChange = { onChange(change.copy(current = it)) })
        PasswordField(label = "New password", value = change.new, onChange = { onChange(change.copy(new = it)) })
        PasswordField(label = "New password again", value = change.repeated, onChange = { onChange(change.copy(repeated = it)) })
    }
}

@Composable
private fun PasswordField(label: String, value: String, onChange: (String) -> Unit) {
    OutlinedTextField(
        value = value,
        onValueChange = onChange,
        label = { Text(text = label) },
        singleLine = true,
        visualTransformation = PasswordVisualTransformation(),
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
    )
}

private fun titleOf(setting: UserSetting, value: String): String =
    setting.values.firstOrNull { it.value == value }?.title ?: value.ifEmpty { "not set" }

/** A choice without a value cannot change: e.g. the service does not know the agents now. */
private fun canChange(setting: UserSetting): Boolean = when (setting.kind) {
    SettingKind.Choice -> setting.values.isNotEmpty()
    SettingKind.Text -> true
    SettingKind.Unknown -> false
}
