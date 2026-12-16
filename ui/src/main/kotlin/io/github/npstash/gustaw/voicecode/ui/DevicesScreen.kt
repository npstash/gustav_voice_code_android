package io.github.npstash.gustaw.voicecode.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import io.github.npstash.gustaw.voicecode.core.ports.AudioDeviceKind
import io.github.npstash.gustaw.voicecode.core.view.DevicesAction
import io.github.npstash.gustaw.voicecode.core.view.DevicesState
import io.github.npstash.gustaw.voicecode.core.view.WAITING_TEXT
import io.github.npstash.gustaw.voicecode.theme.Spacing
import io.github.npstash.gustaw.voicecode.theme.signalColors

@Composable
internal fun DevicesScreen(state: DevicesState, onAction: (DevicesAction) -> Unit, onBack: () -> Unit) {
    Column(
        modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(Spacing.m),
        verticalArrangement = Arrangement.spacedBy(Spacing.s),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack) {
                Icon(imageVector = Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
            }
            Text(text = "Audio device", style = MaterialTheme.typography.titleLarge)
        }
        Text(
            text = if (state.available) {
                "One device for the microphone and the speech."
            } else {
                "The audio devices are available during a connection."
            },
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        DeviceRow(
            title = "Automatic",
            detail = "Bluetooth, then a wired headset, then the speaker",
            chosen = state.automatic,
            inUse = false,
            waiting = false,
            onClick = { onAction(DevicesAction.Automatic) },
        )
        for (device in state.devices) {
            DeviceRow(
                title = device.name,
                detail = kindLabel(device.kind),
                chosen = device.id == state.selectedByUser,
                inUse = device.selected,
                waiting = device.waiting,
                onClick = { onAction(DevicesAction.Select(deviceId = device.id)) },
            )
        }
    }
}

@Composable
private fun DeviceRow(
    title: String,
    detail: String,
    chosen: Boolean,
    inUse: Boolean,
    waiting: Boolean,
    onClick: () -> Unit,
) {
    Card(
        modifier = Modifier.fillMaxWidth().clickable(onClick = onClick),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
    ) {
        Row(modifier = Modifier.padding(Spacing.s), verticalAlignment = Alignment.CenterVertically) {
            RadioButton(selected = chosen, onClick = onClick)
            Column(modifier = Modifier.weight(1f)) {
                Text(text = title, style = MaterialTheme.typography.bodyLarge)
                Text(
                    text = detail,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (waiting) {
                Text(
                    text = WAITING_TEXT,
                    style = MaterialTheme.typography.labelLarge,
                    color = signalColors.caution,
                    modifier = Modifier.padding(end = Spacing.s),
                )
            }
            if (inUse) {
                Text(
                    text = "in use",
                    style = MaterialTheme.typography.labelLarge,
                    color = signalColors.positive,
                    modifier = Modifier.padding(end = Spacing.s),
                )
            }
        }
    }
}

private fun kindLabel(kind: AudioDeviceKind): String = when (kind) {
    AudioDeviceKind.Speaker -> "Speaker of the phone"
    AudioDeviceKind.Earpiece -> "Earpiece"
    AudioDeviceKind.Wired -> "Wired headset"
    AudioDeviceKind.Bluetooth -> "Bluetooth"
}
