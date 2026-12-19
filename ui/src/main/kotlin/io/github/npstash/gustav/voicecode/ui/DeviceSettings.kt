package io.github.npstash.gustav.voicecode.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SwipeToDismissBox
import androidx.compose.material3.SwipeToDismissBoxState
import androidx.compose.material3.SwipeToDismissBoxValue
import androidx.compose.material3.Text
import androidx.compose.material3.rememberSwipeToDismissBoxState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.key
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import io.github.npstash.gustav.voicecode.core.ports.AudioDeviceKind
import io.github.npstash.gustav.voicecode.core.view.DeviceSetting
import io.github.npstash.gustav.voicecode.core.view.DevicesAction
import io.github.npstash.gustav.voicecode.theme.Spacing

/** The microphones and the output devices that the app can use. */
@Composable
internal fun DeviceSettings(devices: List<DeviceSetting>, onAction: (DevicesAction) -> Unit) {
    Column(modifier = Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(Spacing.xs)) {
        Text(text = "Input devices", style = MaterialTheme.typography.titleMedium)
        DeviceEntry(name = "Phone microphone", detail = "always available", enabled = true, canDisable = false, onChange = {})
        Text(text = "Output devices", style = MaterialTheme.typography.titleMedium)
        Text(
            text = "The app does not use a device without a check mark. Swipe a device that is not connected to remove it.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        for (device in devices) {
            key(device.id) { KnownDeviceEntry(device = device, onAction = onAction) }
        }
    }
}

@Composable
private fun KnownDeviceEntry(device: DeviceSetting, onAction: (DevicesAction) -> Unit) {
    val entry: @Composable () -> Unit = {
        DeviceEntry(
            name = device.name,
            detail = kindLabel(device.kind) + if (device.connected) " · connected" else "",
            enabled = device.enabled,
            canDisable = device.canDisable,
            onChange = { on -> onAction(DevicesAction.SetEnabled(deviceId = device.id, enabled = on)) },
        )
    }
    if (!device.canRemove) {
        entry()
        return
    }
    val swipe: SwipeToDismissBoxState = rememberSwipeToDismissBoxState()
    LaunchedEffect(swipe.currentValue) {
        if (swipe.currentValue != SwipeToDismissBoxValue.Settled) {
            onAction(DevicesAction.Remove(deviceId = device.id))
        }
    }
    SwipeToDismissBox(
        state = swipe,
        backgroundContent = {
            Box(modifier = Modifier.fillMaxSize().padding(horizontal = Spacing.l), contentAlignment = Alignment.Center) {
                Text(text = "Remove", color = MaterialTheme.colorScheme.error)
            }
        },
    ) { entry() }
}

@Composable
private fun DeviceEntry(name: String, detail: String, enabled: Boolean, canDisable: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(color = MaterialTheme.colorScheme.surface, shape = MaterialTheme.shapes.small)
            .padding(end = Spacing.m),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Checkbox(
            checked = enabled,
            onCheckedChange = onChange,
            enabled = canDisable,
            modifier = Modifier.semantics { contentDescription = "Use $name" },
        )
        Column(modifier = Modifier.weight(1f)) {
            Text(text = name, style = MaterialTheme.typography.bodyLarge)
            Text(text = detail, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

private fun kindLabel(kind: AudioDeviceKind): String = when (kind) {
    AudioDeviceKind.Speaker -> "Speaker of the phone"
    AudioDeviceKind.Earpiece -> "Earpiece"
    AudioDeviceKind.Wired -> "Wired headset"
    AudioDeviceKind.Bluetooth -> "Bluetooth, with its microphone"
    AudioDeviceKind.HearingAid -> "Hearing aid, with the microphone of the phone"
}
