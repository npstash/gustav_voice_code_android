package io.github.npstash.gustav.voicecode.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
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
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import io.github.npstash.gustav.voicecode.core.model.ConnectionState
import io.github.npstash.gustav.voicecode.core.ports.AudioInput
import io.github.npstash.gustav.voicecode.core.view.DeviceView
import io.github.npstash.gustav.voicecode.core.view.DevicesAction
import io.github.npstash.gustav.voicecode.core.view.DevicesState
import io.github.npstash.gustav.voicecode.core.view.WAITING_TEXT
import io.github.npstash.gustav.voicecode.theme.Design

/** The number of entries that each list shows at one time. */
private const val VISIBLE: Int = 3

/** The height of an entry with the space for its glow. */
private val rowHeight: Dp = Design.DeviceItem.height + Design.DeviceItem.glowReach * 2

/** The two device lists as a popup: each list is a part of its own. */
@Composable
internal fun GlowingDeviceLists(state: DevicesState, holes: PopupHoles, onAction: (DevicesAction) -> Unit, modifier: Modifier) {
    Row(modifier = modifier.padding(paddingValues = Design.Popup.margin), horizontalArrangement = Arrangement.spacedBy(Design.Popup.gap)) {
        DeviceListPair(state = state, holes = holes, onAction = onAction, listModifier = Modifier.weight(1f))
    }
}

@Composable
private fun DeviceListPair(
    state: DevicesState,
    holes: PopupHoles,
    onAction: (DevicesAction) -> Unit,
    listModifier: Modifier,
) {
    DeviceList(title = "Input", modifier = listModifier, holes = holes, enabled = state.available, inUse = 0, count = 2) {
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
        holes = holes,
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

/** A list with three visible entries. It scrolls to the entry in use. */
@Composable
private fun DeviceList(
    title: String,
    modifier: Modifier,
    holes: PopupHoles,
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
    val opacity: Float = if (enabled) 1f else Design.DISABLED_OPACITY
    Column(
        modifier = modifier
            .popupPart(holes = holes, look = Design.DevicePanel.look)
            .alpha(opacity)
            .padding(paddingValues = Design.DevicePanel.padding),
        verticalArrangement = Arrangement.spacedBy(Design.DevicePanel.gap),
    ) {
        Text(text = title, style = Design.DevicePanel.title, modifier = Modifier.padding(paddingValues = Design.DeviceItem.padding))
        LazyColumn(modifier = Modifier.fillMaxWidth().height(rowHeight * VISIBLE), state = listState, content = content)
    }
}

/** A glow shows the choice of the user. A green name shows the device in use. */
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
            .height(rowHeight)
            .clickable(enabled = enabled, role = Role.RadioButton, onClick = onClick)
            .semantics(mergeDescendants = true) {
                selected = chosen
                if (inUse) stateDescription = "in use"
            }
            .alpha(if (dimmed) Design.DISABLED_OPACITY else 1f)
            .padding(all = Design.DeviceItem.glowReach)
            .dottedGlow(look = look.box)
            .background(color = look.box.fill, shape = RoundedCornerShape(size = look.box.radius))
            .padding(paddingValues = Design.DeviceItem.padding),
        verticalArrangement = Arrangement.Center,
    ) {
        Text(text = name, style = look.label, maxLines = 1, overflow = TextOverflow.Ellipsis)
        if (note != null) {
            Text(text = note, style = Design.DeviceItem.note, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

internal fun connectionLabel(connection: ConnectionState): String = when (connection) {
    ConnectionState.Disconnected, ConnectionState.Failed, ConnectionState.Replaced -> "Disconnected"
    ConnectionState.Connecting -> "Connecting"
    ConnectionState.Connected -> "Connected"
    ConnectionState.Reconnecting -> "Reconnecting"
}
