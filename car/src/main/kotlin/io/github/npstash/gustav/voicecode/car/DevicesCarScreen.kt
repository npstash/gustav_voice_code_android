package io.github.npstash.gustav.voicecode.car

import androidx.car.app.CarContext
import androidx.car.app.Screen
import androidx.car.app.model.Action
import androidx.car.app.model.Header
import androidx.car.app.model.ItemList
import androidx.car.app.model.ListTemplate
import androidx.car.app.model.Row
import androidx.car.app.model.SectionedItemList
import androidx.car.app.model.Template
import androidx.car.app.navigation.model.MapWithContentTemplate
import androidx.lifecycle.lifecycleScope
import io.github.npstash.gustav.voicecode.core.ports.AudioInput
import io.github.npstash.gustav.voicecode.core.view.DeviceView
import io.github.npstash.gustav.voicecode.core.view.DevicesAction
import io.github.npstash.gustav.voicecode.core.view.DevicesState
import io.github.npstash.gustav.voicecode.core.view.WAITING_TEXT
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

internal const val DEVICES_TITLE: String = "Audio devices"
internal const val INPUT_TITLE: String = "Input"
internal const val OUTPUT_TITLE: String = "Output"
internal const val AUTOMATIC_NAME: String = "Automatic"
internal const val PHONE_MICROPHONE_NAME: String = "Phone microphone"

/** The mark of the choice of the user. */
internal const val CHOSEN_TEXT: String = "selected"

/** The mark of the device that the call uses now. */
internal const val IN_USE_TEXT: String = "in use"

/**
 * One item of a list of devices, as the phone shows it.
 * `action` is null when the user cannot select the item.
 */
internal data class DeviceItem(
    val name: String,
    val chosen: Boolean,
    val inUse: Boolean,
    val note: String?,
    val action: DevicesAction?,
) {
    /** The marks in one short line, e.g. "selected · in use". Null without a mark. */
    val marks: String?
        get() = listOfNotNull(CHOSEN_TEXT.takeIf { chosen }, IN_USE_TEXT.takeIf { inUse }, note)
            .joinToString(separator = " · ")
            .ifEmpty { null }
}

/** The two lists of the phone: the input with Automatic and the phone microphone, the output with Automatic first. */
internal data class DeviceLists(val input: List<DeviceItem>, val output: List<DeviceItem>)

internal fun deviceLists(state: DevicesState): DeviceLists {
    val own: String? = state.ownMicrophone?.name
    val input: List<DeviceItem> = listOf(
        DeviceItem(
            name = AUTOMATIC_NAME,
            chosen = own != null || state.input == AudioInput.Automatic,
            inUse = false,
            note = own?.let { "with $it" },
            action = DevicesAction.SelectInput(input = AudioInput.Automatic).takeIf { state.available },
        ),
        DeviceItem(
            name = PHONE_MICROPHONE_NAME,
            chosen = own == null && state.input == AudioInput.Phone,
            inUse = state.available && own == null,
            note = null,
            // A device with its own microphone takes the choice of the microphone away.
            action = DevicesAction.SelectInput(input = AudioInput.Phone).takeIf { state.available && own == null },
        ),
    )
    val output: List<DeviceItem> = listOf(
        DeviceItem(
            name = AUTOMATIC_NAME,
            chosen = state.automatic,
            inUse = false,
            note = null,
            action = DevicesAction.Automatic.takeIf { state.available },
        ),
    ) + state.devices.map { device: DeviceView ->
        DeviceItem(
            name = device.name,
            chosen = device.id == state.selectedByUser,
            inUse = device.selected,
            note = if (device.waiting) WAITING_TEXT else null,
            action = DevicesAction.Select(deviceId = device.id).takeIf { state.available },
        )
    }
    return DeviceLists(input = input, output = output)
}

/**
 * The devices in use in one short line: the output, and the phone microphone when it is the input.
 * A headset or a car brings its own microphone: then the output alone tells the input.
 */
internal fun devicesInUse(state: DevicesState): String {
    if (!state.available) {
        return "Not in use"
    }
    val output: String = state.devices.firstOrNull { it.selected }?.name ?: "No output device"
    return if (state.ownMicrophone == null) "$output · ${PHONE_MICROPHONE_NAME.lowercase()}" else output
}

/** The second screen of the car view: the input and the output devices, as the lists of the phone. */
internal class DevicesCarScreen(
    carContext: CarContext,
    private val devices: StateFlow<DevicesState>,
    private val onDevices: (DevicesAction) -> Unit,
) : Screen(carContext) {
    init {
        lifecycleScope.launch {
            devices
                .map { deviceLists(state = it) }
                .distinctUntilChanged()
                .drop(count = 1)
                .collect { invalidate() }
        }
    }

    override fun onGetTemplate(): Template {
        val lists: DeviceLists = deviceLists(state = devices.value)
        val list: ListTemplate = ListTemplate.Builder()
            .setHeader(Header.Builder().setStartHeaderAction(Action.BACK).setTitle(DEVICES_TITLE).build())
            .addSectionedList(SectionedItemList.create(itemList(items = lists.input), INPUT_TITLE))
            .addSectionedList(SectionedItemList.create(itemList(items = lists.output), OUTPUT_TITLE))
            .build()
        return MapWithContentTemplate.Builder().setContentTemplate(list).build()
    }

    private fun itemList(items: List<DeviceItem>): ItemList {
        val builder: ItemList.Builder = ItemList.Builder()
        for (item in items) {
            val row: Row.Builder = Row.Builder().setTitle(item.name)
            item.marks?.let { marks: String -> row.addText(marks) }
            val action: DevicesAction? = item.action
            if (action != null) {
                row.setOnClickListener { onDevices(action) }
            } else {
                // The item cannot be selected: it has no click and shows as disabled.
                row.setEnabled(false)
            }
            builder.addItem(row.build())
        }
        return builder.build()
    }
}
