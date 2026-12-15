package io.github.npstash.gustaw.voicecode.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import io.github.npstash.gustaw.voicecode.core.view.ChoiceView
import io.github.npstash.gustaw.voicecode.core.view.CommandOutputView
import io.github.npstash.gustaw.voicecode.core.view.CommandsAction
import io.github.npstash.gustaw.voicecode.core.view.CommandsState
import io.github.npstash.gustaw.voicecode.theme.Spacing

private const val BACK_CHOICE: Int = 0

@Composable
internal fun CommandsScreen(state: CommandsState, onAction: (CommandsAction) -> Unit) {
    Column(
        modifier = Modifier.fillMaxSize().imePadding().verticalScroll(rememberScrollState()).padding(Spacing.m),
        verticalArrangement = Arrangement.spacedBy(Spacing.s),
    ) {
        Text(text = "Commands", style = MaterialTheme.typography.titleLarge)
        if (!state.available) {
            Text(
                text = "The commands are available during a connection.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        for (command in state.commands) {
            FilledTonalButton(
                onClick = { onAction(CommandsAction.Run(commandId = command.id)) },
                modifier = Modifier.fillMaxWidth(),
                enabled = state.available,
            ) {
                Text(text = "${command.number}  ${command.title}", modifier = Modifier.fillMaxWidth())
            }
        }
        if (state.running != null) {
            LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
        }
        state.error?.let { error ->
            Text(text = error, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error)
        }
        state.output?.let { output ->
            val title: String = state.commands.firstOrNull { it.id == output.command }?.title ?: output.command
            OutputCard(title = title, output = output, enabled = state.available, onAction = onAction)
        }
    }
}

@Composable
private fun OutputCard(title: String, output: CommandOutputView, enabled: Boolean, onAction: (CommandsAction) -> Unit) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
    ) {
        Column(modifier = Modifier.padding(Spacing.l), verticalArrangement = Arrangement.spacedBy(Spacing.s)) {
            Text(text = title, style = MaterialTheme.typography.titleMedium)
            for (line in output.lines) {
                Text(text = line, style = MaterialTheme.typography.bodyMedium, fontFamily = FontFamily.Monospace)
            }
            for (choice in output.choices.filter { it.number != BACK_CHOICE }) {
                // A new output starts each field again.
                key(output, choice.number) {
                    ChoiceRow(choice = choice, enabled = enabled, onAction = onAction)
                }
                choice.note?.let { note ->
                    Text(
                        text = note,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            if (output.choices.any { it.number == BACK_CHOICE }) {
                TextButton(onClick = { onAction(CommandsAction.Back) }, enabled = enabled) { Text(text = "0  Back") }
            }
        }
    }
}

@Composable
private fun ChoiceRow(choice: ChoiceView, enabled: Boolean, onAction: (CommandsAction) -> Unit) {
    if (!choice.needsValue) {
        OutlinedButton(
            onClick = { onAction(CommandsAction.Choose(number = choice.number, value = null)) },
            modifier = Modifier.fillMaxWidth(),
            enabled = enabled,
        ) {
            val current: String = choice.current?.let { "  ($it)" }.orEmpty()
            Text(text = "${choice.number}  ${choice.label}$current", modifier = Modifier.fillMaxWidth())
        }
        return
    }
    var value: String by rememberSaveable { mutableStateOf("") }
    Row(verticalAlignment = Alignment.CenterVertically) {
        OutlinedTextField(
            value = value,
            onValueChange = { value = it },
            modifier = Modifier.weight(1f),
            label = { Text(text = "${choice.number}  ${choice.label}") },
            placeholder = { Text(text = choice.current.orEmpty()) },
            singleLine = true,
        )
        Spacer(modifier = Modifier.width(Spacing.s))
        Button(
            onClick = { onAction(CommandsAction.Choose(number = choice.number, value = value)) },
            enabled = enabled && value.isNotEmpty(),
        ) {
            Text(text = "Set")
        }
    }
}
