package io.github.npstash.gustav.voicecode.car

import androidx.car.app.CarContext
import androidx.car.app.Screen
import androidx.car.app.model.Header
import androidx.car.app.model.ItemList
import androidx.car.app.model.ListTemplate
import androidx.car.app.model.Row
import androidx.car.app.model.Template
import androidx.car.app.model.Toggle
import androidx.car.app.navigation.model.MapWithContentTemplate
import androidx.lifecycle.lifecycleScope
import io.github.npstash.gustav.voicecode.core.view.ConversationAction
import io.github.npstash.gustav.voicecode.core.view.ConversationState
import io.github.npstash.gustav.voicecode.core.view.DevicesAction
import io.github.npstash.gustav.voicecode.core.view.DevicesState
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.launch

internal const val CONNECTION_TITLE: String = "Connection"
internal const val MICROPHONE_TITLE: String = "Microphone"
internal const val VOICE_TITLE: String = "Voice"

/** The fields of the state that the template shows. Only a change of them gives a new template. */
internal data class CarRows(
    val connection: String,
    val connectionAction: ConversationAction,
    val micOn: Boolean,
    val canSetMic: Boolean,
    val voiceOn: Boolean,
    val canSetVoice: Boolean,
    val devices: String,
)

internal fun carRows(state: ConversationState, devices: DevicesState): CarRows = CarRows(
    connection = listOf(connectionLabel(connection = state.connection))
        .plus(listOfNotNull(state.connectionMessage, state.notice))
        .joinToString(separator = " · "),
    // As the button of the phone: while the app connects or is connected, the row disconnects.
    // A Connect of the car view needs no unlock.
    connectionAction = if (state.canSetMic) ConversationAction.Disconnect else ConversationAction.ConnectWithoutUnlock,
    micOn = state.micOn,
    canSetMic = state.canSetMic,
    voiceOn = state.voiceOn,
    canSetVoice = state.canSetVoice,
    devices = devicesInUse(state = devices),
)

/**
 * The main screen of the car view: the surface shows the conversation, and a list holds the four controls.
 * The titles of the rows never change. Thus the host takes each new template as a refresh.
 */
internal class ConversationCarScreen(
    carContext: CarContext,
    private val conversation: StateFlow<ConversationState>,
    private val onConversation: (ConversationAction) -> Unit,
    private val devices: StateFlow<DevicesState>,
    private val onDevices: (DevicesAction) -> Unit,
) : Screen(carContext) {
    init {
        lifecycleScope.launch {
            // The entries and the sound do not change the template.
            combine(conversation, devices) { state: ConversationState, shown: DevicesState -> carRows(state = state, devices = shown) }
                .distinctUntilChanged()
                .drop(count = 1)
                .collect { invalidate() }
        }
    }

    override fun onGetTemplate(): Template {
        val rows: CarRows = carRows(state = conversation.value, devices = devices.value)
        val connection: Row = Row.Builder()
            .setTitle(CONNECTION_TITLE)
            .addText(rows.connection)
            .addText(if (rows.connectionAction == ConversationAction.ConnectWithoutUnlock) "Select to connect" else "Select to disconnect")
            .setOnClickListener { onConversation(rows.connectionAction) }
            .build()
        val microphone: Row = Row.Builder()
            .setTitle(MICROPHONE_TITLE)
            .setToggle(
                Toggle.Builder { on: Boolean -> onConversation(ConversationAction.SetMic(on = on)) }
                    .setChecked(rows.micOn)
                    .setEnabled(rows.canSetMic)
                    .build(),
            )
            .build()
        val voice: Row = Row.Builder()
            .setTitle(VOICE_TITLE)
            .setToggle(
                Toggle.Builder { on: Boolean -> onConversation(ConversationAction.SetVoice(on = on)) }
                    .setChecked(rows.voiceOn)
                    .setEnabled(rows.canSetVoice)
                    .build(),
            )
            .build()
        val audio: Row = Row.Builder()
            .setTitle(DEVICES_TITLE)
            .addText(rows.devices)
            .setBrowsable(true)
            .setOnClickListener {
                screenManager.push(DevicesCarScreen(carContext = carContext, devices = devices, onDevices = onDevices))
            }
            .build()
        val list: ListTemplate = ListTemplate.Builder()
            // The title of the list is the name of the app. It never changes.
            .setHeader(Header.Builder().setTitle(carContext.applicationInfo.loadLabel(carContext.packageManager)).build())
            .setSingleList(ItemList.Builder().addItem(connection).addItem(microphone).addItem(voice).addItem(audio).build())
            .build()
        return MapWithContentTemplate.Builder().setContentTemplate(list).build()
    }
}
