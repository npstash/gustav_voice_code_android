package io.github.npstash.gustaw.voicecode.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import io.github.npstash.gustaw.voicecode.core.view.ConversationAction
import io.github.npstash.gustaw.voicecode.core.view.ConversationState
import io.github.npstash.gustaw.voicecode.core.view.DeviceView
import io.github.npstash.gustaw.voicecode.core.view.DevicesAction
import io.github.npstash.gustaw.voicecode.core.view.DevicesState
import io.github.npstash.gustaw.voicecode.core.view.WAITING_TEXT
import io.github.npstash.gustaw.voicecode.theme.Spacing
import io.github.npstash.gustaw.voicecode.theme.signalColors

/** The number of devices that the list shows at one time. */
private const val DEVICES_VISIBLE: Int = 3
private val deviceHeight: Dp = 40.dp
private val buttonWidth: Dp = 72.dp
private const val DISABLED_ALPHA: Float = 0.5f

/** The two buttons of the audio and the list of the audio devices, in one row. */
@Composable
internal fun AudioRow(
    state: ConversationState,
    devices: DevicesState,
    onAction: (ConversationAction) -> Unit,
    onDevices: (DevicesAction) -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth().height(deviceHeight * DEVICES_VISIBLE),
        horizontalArrangement = Arrangement.spacedBy(Spacing.s),
    ) {
        AudioButton(
            label = "Mic",
            description = "Microphone",
            on = state.micOn,
            active = state.micActive,
            enabled = state.canSetMic,
            activeColor = signalColors.open,
            icon = if (state.micOn) AudioIcons.microphone else AudioIcons.microphoneCrossed,
            onChange = { on -> onAction(ConversationAction.SetMic(on = on)) },
        )
        AudioButton(
            label = "Voice",
            description = "Voice",
            on = state.voiceOn,
            active = state.voiceActive,
            enabled = state.canSetVoice,
            activeColor = signalColors.active,
            icon = if (state.voiceOn) AudioIcons.voice else AudioIcons.voiceCrossed,
            onChange = { on -> onAction(ConversationAction.SetVoice(on = on)) },
        )
        DeviceList(state = devices, modifier = Modifier.weight(1f).fillMaxHeight(), onAction = onDevices)
    }
}

/** The icon shows the setting. The colour shows the fact. */
@Composable
private fun AudioButton(
    label: String,
    description: String,
    on: Boolean,
    active: Boolean,
    enabled: Boolean,
    activeColor: Color,
    icon: ImageVector,
    onChange: (Boolean) -> Unit,
) {
    val content: Color = if (active) signalColors.onSignal else MaterialTheme.colorScheme.onSurfaceVariant
    Surface(
        checked = on,
        onCheckedChange = onChange,
        enabled = enabled,
        shape = MaterialTheme.shapes.medium,
        color = if (active) activeColor else MaterialTheme.colorScheme.surfaceVariant,
        contentColor = content,
        modifier = Modifier.width(buttonWidth).fillMaxHeight().alpha(if (enabled) 1f else DISABLED_ALPHA).semantics {
            contentDescription = description
            stateDescription = (if (on) "on" else "off") + if (on && !active) ", not active" else ""
        },
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
            Icon(imageVector = icon, contentDescription = null, modifier = Modifier.size(32.dp))
            Text(text = label, style = MaterialTheme.typography.labelLarge)
        }
    }
}

@Composable
private fun DeviceList(state: DevicesState, modifier: Modifier, onAction: (DevicesAction) -> Unit) {
    val listState: LazyListState = rememberLazyListState()
    // The first item is Automatic. The list scrolls to the device in use.
    val inUse: Int = state.devices.indexOfFirst { it.selected } + 1
    LaunchedEffect(inUse, state.devices.size) {
        if (inUse > 0) {
            listState.animateScrollToItem(index = inUse - 1)
        }
    }
    LazyColumn(
        modifier = modifier.alpha(if (state.available) 1f else DISABLED_ALPHA),
        state = listState,
    ) {
        item(key = "automatic") {
            DeviceRow(
                name = "Automatic",
                chosen = state.automatic,
                inUse = false,
                note = null,
                enabled = state.available,
                onClick = { onAction(DevicesAction.Automatic) },
            )
        }
        items(items = state.devices, key = { "device:${it.id}" }) { device: DeviceView ->
            DeviceRow(
                name = device.name,
                chosen = device.id == state.selectedByUser,
                inUse = device.selected,
                note = if (device.waiting) WAITING_TEXT else null,
                enabled = state.available,
                onClick = { onAction(DevicesAction.Select(deviceId = device.id)) },
            )
        }
    }
}

/** The background shows the choice of the user. The colour of the name shows the device in use. */
@Composable
private fun DeviceRow(name: String, chosen: Boolean, inUse: Boolean, note: String?, enabled: Boolean, onClick: () -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .height(deviceHeight)
            .padding(vertical = 1.dp)
            .background(
                color = if (chosen) MaterialTheme.colorScheme.primaryContainer else Color.Transparent,
                shape = MaterialTheme.shapes.small,
            )
            .clickable(enabled = enabled, role = Role.RadioButton, onClick = onClick)
            .semantics(mergeDescendants = true) {
                selected = chosen
                if (inUse) stateDescription = "in use"
            }
            .padding(horizontal = Spacing.s),
        verticalArrangement = Arrangement.Center,
    ) {
        Text(
            text = name,
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = if (inUse) FontWeight.Bold else null,
            color = if (inUse) signalColors.active else MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        if (note != null) {
            Text(text = note, style = MaterialTheme.typography.labelSmall, color = signalColors.caution, maxLines = 1)
        }
    }
}
