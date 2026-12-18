package io.github.npstash.gustaw.voicecode.ui

import androidx.compose.foundation.BorderStroke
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.CircularProgressIndicator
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
import io.github.npstash.gustaw.voicecode.core.model.ConnectionState
import io.github.npstash.gustaw.voicecode.core.ports.AudioInput
import io.github.npstash.gustaw.voicecode.core.view.ConversationAction
import io.github.npstash.gustaw.voicecode.core.view.ConversationState
import io.github.npstash.gustaw.voicecode.core.view.DeviceView
import io.github.npstash.gustaw.voicecode.core.view.DevicesAction
import io.github.npstash.gustaw.voicecode.core.view.DevicesState
import io.github.npstash.gustaw.voicecode.core.view.WAITING_TEXT
import io.github.npstash.gustaw.voicecode.theme.Spacing
import io.github.npstash.gustaw.voicecode.theme.signalColors

/** The number of entries that each list shows at one time. */
private const val VISIBLE: Int = 3
private val entryHeight: Dp = 36.dp
private val buttonHeight: Dp = 48.dp
private const val DISABLED_ALPHA: Float = 0.5f

/** The buttons for the connection, the microphone and the voice. */
@Composable
internal fun ButtonRow(state: ConversationState, onAction: (ConversationAction) -> Unit) {
    val connecting: Boolean = state.connection == ConnectionState.Connecting || state.connection == ConnectionState.Reconnecting
    Row(modifier = Modifier.fillMaxWidth().height(buttonHeight), horizontalArrangement = Arrangement.spacedBy(Spacing.s)) {
        ToggleButton(
            label = connectionLabel(state.connection),
            description = "Connection",
            on = state.canSetMic,
            active = state.connection == ConnectionState.Connected,
            enabled = true,
            activeColor = signalColors.positive,
            onChange = { on -> onAction(if (on) ConversationAction.Connect else ConversationAction.Disconnect) },
            modifier = Modifier.weight(1.4f),
        ) {
            if (connecting) {
                CircularProgressIndicator(
                    modifier = Modifier.size(18.dp),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    strokeWidth = 2.dp,
                )
            }
        }
        ToggleButton(
            label = "Mic",
            description = "Microphone",
            on = state.micOn,
            active = state.micActive,
            enabled = state.canSetMic,
            activeColor = signalColors.open,
            onChange = { on -> onAction(ConversationAction.SetMic(on = on)) },
            modifier = Modifier.weight(1f),
        ) {
            ButtonIcon(icon = if (state.micOn) AudioIcons.microphone else AudioIcons.microphoneCrossed)
        }
        ToggleButton(
            label = "Voice",
            description = "Voice",
            on = state.voiceOn,
            active = state.voiceActive,
            enabled = state.canSetVoice,
            activeColor = signalColors.active,
            onChange = { on -> onAction(ConversationAction.SetVoice(on = on)) },
            modifier = Modifier.weight(1f),
        ) {
            ButtonIcon(icon = if (state.voiceOn) AudioIcons.voice else AudioIcons.voiceCrossed)
        }
    }
}

@Composable
private fun ButtonIcon(icon: ImageVector) {
    Icon(imageVector = icon, contentDescription = null, modifier = Modifier.size(22.dp))
}

/** The icon shows the setting. The colour shows the fact. The outline keeps the button visible on each background. */
@Composable
private fun ToggleButton(
    label: String,
    description: String,
    on: Boolean,
    active: Boolean,
    enabled: Boolean,
    activeColor: Color,
    onChange: (Boolean) -> Unit,
    modifier: Modifier,
    icon: @Composable () -> Unit,
) {
    Surface(
        checked = on,
        onCheckedChange = onChange,
        enabled = enabled,
        shape = MaterialTheme.shapes.medium,
        color = if (active) activeColor else MaterialTheme.colorScheme.surfaceVariant,
        contentColor = if (active) signalColors.onSignal else MaterialTheme.colorScheme.onSurfaceVariant,
        border = BorderStroke(width = 1.dp, color = MaterialTheme.colorScheme.outline),
        modifier = modifier.fillMaxHeight().alpha(if (enabled) 1f else DISABLED_ALPHA).semantics {
            contentDescription = description
            stateDescription = (if (on) "on" else "off") + if (on && !active) ", not active" else ""
        },
    ) {
        Row(
            modifier = Modifier.padding(horizontal = Spacing.s),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(space = Spacing.xs, alignment = Alignment.CenterHorizontally),
        ) {
            icon()
            Text(text = label, style = MaterialTheme.typography.labelLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

/** The list of the microphones and the list of the output devices, in one row. */
@Composable
internal fun DeviceLists(state: DevicesState, onAction: (DevicesAction) -> Unit) {
    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(Spacing.s)) {
        DeviceList(title = "Input", modifier = Modifier.weight(1f), enabled = state.available, inUse = 0, count = 2) {
            val own: String? = state.ownMicrophone?.name
            item(key = "automatic") {
                DeviceRow(
                    name = "Automatic",
                    chosen = own != null || state.input == AudioInput.Automatic,
                    inUse = false,
                    note = own?.let { "with $it" },
                    enabled = state.available,
                    onClick = { onAction(DevicesAction.SelectInput(input = AudioInput.Automatic)) },
                )
            }
            item(key = "phone") {
                DeviceRow(
                    name = "Phone microphone",
                    chosen = own == null && state.input == AudioInput.Phone,
                    inUse = state.available && own == null,
                    note = null,
                    enabled = state.available && own == null,
                    dimmed = own != null,
                    onClick = { onAction(DevicesAction.SelectInput(input = AudioInput.Phone)) },
                )
            }
        }
        // The first entry is Automatic.
        val inUse: Int = state.devices.indexOfFirst { it.selected } + 1
        DeviceList(
            title = "Output",
            modifier = Modifier.weight(1f),
            enabled = state.available,
            inUse = inUse,
            count = state.devices.size + 1,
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
}

/** A list with three visible entries. It scrolls to the entry in use. */
@Composable
private fun DeviceList(
    title: String,
    modifier: Modifier,
    enabled: Boolean,
    inUse: Int,
    count: Int,
    content: LazyListScope.() -> Unit,
) {
    val listState: LazyListState = rememberLazyListState()
    LaunchedEffect(inUse, count) {
        if (inUse > 0) {
            listState.animateScrollToItem(index = inUse - 1)
        }
    }
    Column(
        modifier = modifier
            .alpha(if (enabled) 1f else DISABLED_ALPHA)
            .background(color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = PANEL_ALPHA), shape = MaterialTheme.shapes.medium)
            .padding(all = Spacing.xs),
    ) {
        Text(text = title, style = MaterialTheme.typography.labelSmall, modifier = Modifier.padding(horizontal = Spacing.s))
        LazyColumn(modifier = Modifier.fillMaxWidth().height(entryHeight * VISIBLE), state = listState, content = content)
    }
}

/** The background shows the choice of the user. The bold name shows the device in use. */
@Composable
private fun DeviceRow(
    name: String,
    chosen: Boolean,
    inUse: Boolean,
    note: String?,
    enabled: Boolean,
    onClick: () -> Unit,
    dimmed: Boolean = false,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .height(entryHeight)
            .alpha(if (dimmed) DISABLED_ALPHA else 1f)
            .padding(vertical = 1.dp)
            .background(
                color = if (chosen) MaterialTheme.colorScheme.surface.copy(alpha = CHOSEN_ALPHA) else Color.Transparent,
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
            Text(
                text = note,
                style = MaterialTheme.typography.labelSmall,
                color = signalColors.caution,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

private const val CHOSEN_ALPHA: Float = 0.6f

private fun connectionLabel(connection: ConnectionState): String = when (connection) {
    ConnectionState.Disconnected, ConnectionState.Failed, ConnectionState.Replaced -> "Disconnected"
    ConnectionState.Connecting -> "Connecting"
    ConnectionState.Connected -> "Connected"
    ConnectionState.Reconnecting -> "Reconnecting"
}
