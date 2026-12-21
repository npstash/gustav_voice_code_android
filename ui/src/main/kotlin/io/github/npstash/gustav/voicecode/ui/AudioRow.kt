package io.github.npstash.gustav.voicecode.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.npstash.gustav.voicecode.core.model.ConnectionState
import io.github.npstash.gustav.voicecode.core.ports.AudioInput
import io.github.npstash.gustav.voicecode.core.view.ConversationAction
import io.github.npstash.gustav.voicecode.core.view.ConversationState
import io.github.npstash.gustav.voicecode.core.view.DeviceView
import io.github.npstash.gustav.voicecode.core.view.DevicesAction
import io.github.npstash.gustav.voicecode.core.view.DevicesState
import io.github.npstash.gustav.voicecode.core.view.WAITING_TEXT
import io.github.npstash.gustav.voicecode.theme.ControlKind
import io.github.npstash.gustav.voicecode.theme.ControlState
import io.github.npstash.gustav.voicecode.theme.Design
import io.github.npstash.gustav.voicecode.theme.StateColors

/** The number of entries that each list shows at one time. */
private const val VISIBLE: Int = 3

/** The buttons for the connection, the microphone and the voice. */
@Composable
internal fun ButtonRow(state: ConversationState, onAction: (ConversationAction) -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth().height(Design.ControlButton.height),
        horizontalArrangement = Arrangement.spacedBy(Design.Screen.buttonRowGap),
    ) {
        ControlButtons(state = state, onAction = onAction, itemModifier = Modifier.weight(1f))
    }
}

/** The buttons for the connection, the microphone and the voice, one below the other. */
@Composable
internal fun ButtonColumn(state: ConversationState, onAction: (ConversationAction) -> Unit, modifier: Modifier) {
    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(Design.Landscape.buttonColumnGap)) {
        ControlButtons(state = state, onAction = onAction, itemModifier = Modifier.fillMaxWidth().height(Design.ControlButton.height))
    }
}

@Composable
private fun ControlButtons(state: ConversationState, onAction: (ConversationAction) -> Unit, itemModifier: Modifier) {
    val connecting: Boolean = state.connection == ConnectionState.Connecting || state.connection == ConnectionState.Reconnecting
    val connectionState: ControlState = when {
        state.connection == ConnectionState.Connected -> ControlState.Active
        connecting -> ControlState.Connecting
        else -> ControlState.Inactive
    }
    val connectionColors: StateColors = Design.ControlButton.colors(kind = ControlKind.Connection, state = connectionState)
    ToggleButton(
        label = connectionLabel(state.connection),
        description = "Connection",
        on = state.canSetMic,
        active = state.connection == ConnectionState.Connected,
        enabled = true,
        colors = connectionColors,
        onChange = { on -> onAction(if (on) ConversationAction.Connect else ConversationAction.Disconnect) },
        modifier = itemModifier,
    ) {
        if (connecting) {
            CircularProgressIndicator(
                modifier = Modifier.size(Design.ControlButton.iconSize),
                color = connectionColors.content,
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
        colors = Design.ControlButton.colors(kind = ControlKind.Mic, state = if (state.micActive) ControlState.Active else ControlState.Inactive),
        onChange = { on -> onAction(ConversationAction.SetMic(on = on)) },
        modifier = itemModifier,
    ) {
        ButtonIcon(icon = if (state.micOn) AudioIcons.microphone else AudioIcons.microphoneCrossed)
    }
    ToggleButton(
        label = "Voice",
        description = "Voice",
        on = state.voiceOn,
        active = state.voiceActive,
        enabled = state.canSetVoice,
        colors = Design.ControlButton.colors(kind = ControlKind.Voice, state = if (state.voiceActive) ControlState.Active else ControlState.Inactive),
        onChange = { on -> onAction(ConversationAction.SetVoice(on = on)) },
        modifier = itemModifier,
    ) {
        ButtonIcon(icon = if (state.voiceOn) AudioIcons.voice else AudioIcons.voiceCrossed)
    }
}

@Composable
private fun ButtonIcon(icon: ImageVector) {
    Icon(imageVector = icon, contentDescription = null, modifier = Modifier.size(Design.ControlButton.iconSize))
}

/** The icon shows the setting. The colours show the fact. The outline keeps the button visible on each background. */
@Composable
private fun ToggleButton(
    label: String,
    description: String,
    on: Boolean,
    active: Boolean,
    enabled: Boolean,
    colors: StateColors,
    onChange: (Boolean) -> Unit,
    modifier: Modifier,
    icon: @Composable () -> Unit,
) {
    Surface(
        checked = on,
        onCheckedChange = onChange,
        enabled = enabled,
        shape = RoundedCornerShape(size = Design.ControlButton.radius),
        color = colors.fill,
        contentColor = colors.content,
        border = BorderStroke(width = Design.ControlButton.strokeWidth, color = colors.stroke),
        modifier = modifier.fillMaxHeight().alpha(if (enabled) 1f else Design.DISABLED_OPACITY).semantics {
            contentDescription = description
            stateDescription = (if (on) "on" else "off") + if (on && !active) ", not active" else ""
        },
    ) {
        Row(
            modifier = Modifier.padding(paddingValues = Design.ControlButton.padding),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(space = Design.ControlButton.gap, alignment = Alignment.CenterHorizontally),
        ) {
            icon()
            Text(text = label, style = Design.ControlButton.label, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

/** The list of the microphones and the list of the output devices, in one row. Each list shows three entries. */
@Composable
internal fun DeviceLists(state: DevicesState, onAction: (DevicesAction) -> Unit) {
    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(Design.Screen.deviceRowGap)) {
        DeviceListPair(state = state, onAction = onAction, listModifier = Modifier.weight(1f), fill = false)
    }
}

/** The list of the microphones above the list of the output devices. Each list takes half of the height. */
@Composable
internal fun DeviceColumn(state: DevicesState, onAction: (DevicesAction) -> Unit, modifier: Modifier) {
    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(Design.Landscape.deviceColumnGap)) {
        DeviceListPair(state = state, onAction = onAction, listModifier = Modifier.weight(1f).fillMaxWidth(), fill = true)
    }
}

@Composable
private fun DeviceListPair(state: DevicesState, onAction: (DevicesAction) -> Unit, listModifier: Modifier, fill: Boolean) {
    DeviceList(title = "Input", modifier = listModifier, fill = fill, enabled = state.available, inUse = 0, count = 2) {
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
        modifier = listModifier,
        fill = fill,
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

/** A list with three visible entries, or with the height of its place when it fills. It scrolls to the entry in use. */
@Composable
private fun DeviceList(
    title: String,
    modifier: Modifier,
    fill: Boolean,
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
    val shape: RoundedCornerShape = RoundedCornerShape(size = Design.DevicePanel.look.radius)
    Column(
        modifier = modifier
            .alpha(if (enabled) 1f else Design.DISABLED_OPACITY)
            .background(color = Design.DevicePanel.look.fill, shape = shape)
            .border(width = Design.DevicePanel.look.strokeWidth, color = Design.DevicePanel.look.stroke, shape = shape)
            .padding(paddingValues = Design.DevicePanel.padding),
        verticalArrangement = Arrangement.spacedBy(Design.DevicePanel.gap),
    ) {
        Text(text = title, style = Design.DevicePanel.title, modifier = Modifier.padding(paddingValues = Design.DeviceItem.padding))
        val size: Modifier = if (fill) Modifier.weight(1f) else Modifier.height(Design.DeviceItem.height * VISIBLE)
        LazyColumn(modifier = Modifier.fillMaxWidth().then(size), state = listState, content = content)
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
    val look: Design.DeviceLook = Design.DeviceItem.look(chosen = chosen, inUse = inUse)
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .height(Design.DeviceItem.height)
            .alpha(if (dimmed) Design.DISABLED_OPACITY else 1f)
            .padding(vertical = 1.dp)
            .background(color = look.fill, shape = RoundedCornerShape(size = Design.DeviceItem.radius))
            .clickable(enabled = enabled, role = Role.RadioButton, onClick = onClick)
            .semantics(mergeDescendants = true) {
                selected = chosen
                if (inUse) stateDescription = "in use"
            }
            .padding(paddingValues = Design.DeviceItem.padding),
        verticalArrangement = Arrangement.Center,
    ) {
        Text(text = name, style = look.label, maxLines = 1, overflow = TextOverflow.Ellipsis)
        if (note != null) {
            Text(text = note, style = Design.DeviceItem.note, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

private fun connectionLabel(connection: ConnectionState): String = when (connection) {
    ConnectionState.Disconnected, ConnectionState.Failed, ConnectionState.Replaced -> "Disconnected"
    ConnectionState.Connecting -> "Connecting"
    ConnectionState.Connected -> "Connected"
    ConnectionState.Reconnecting -> "Reconnecting"
}
