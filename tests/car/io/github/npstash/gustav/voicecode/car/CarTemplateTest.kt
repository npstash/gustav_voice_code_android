package io.github.npstash.gustav.voicecode.car

import android.content.Intent
import android.os.Looper
import androidx.car.app.OnDoneCallback
import androidx.car.app.Screen
import androidx.car.app.Session
import androidx.car.app.model.Action
import androidx.car.app.model.ListTemplate
import androidx.car.app.model.Row
import androidx.car.app.model.SectionedItemList
import androidx.car.app.model.Template
import androidx.car.app.navigation.model.MapWithContentTemplate
import androidx.car.app.testing.ScreenController
import androidx.car.app.testing.SessionController
import androidx.car.app.testing.TestAppManager
import androidx.car.app.testing.TestCarContext
import androidx.car.app.testing.TestScreenManager
import androidx.lifecycle.Lifecycle
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.npstash.gustav.voicecode.core.model.ConnectionState
import io.github.npstash.gustav.voicecode.core.model.EntryKind
import io.github.npstash.gustav.voicecode.core.ports.AudioDeviceKind
import io.github.npstash.gustav.voicecode.core.ports.AudioInput
import io.github.npstash.gustav.voicecode.core.ports.SoundLevel
import io.github.npstash.gustav.voicecode.core.view.ConversationAction
import io.github.npstash.gustav.voicecode.core.view.ConversationEntry
import io.github.npstash.gustav.voicecode.core.view.ConversationState
import io.github.npstash.gustav.voicecode.core.view.DeviceView
import io.github.npstash.gustav.voicecode.core.view.DevicesAction
import io.github.npstash.gustav.voicecode.core.view.DevicesState
import io.github.npstash.gustav.voicecode.core.view.SettingsState
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** Checks the template of the car view with the test host of the Car App Library. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [34])
class CarTemplateTest {
    private val carContext: TestCarContext = TestCarContext.createCarContext(ApplicationProvider.getApplicationContext())
    private val conversation: MutableStateFlow<ConversationState> = MutableStateFlow(
        value = ConversationState(connection = ConnectionState.Connected, micOn = true, voiceOn = false),
    )
    private val actions: MutableList<ConversationAction> = mutableListOf()
    private val done: OnDoneCallback = object : OnDoneCallback {}

    /** A car in use with its own microphone, a headset without a voice link, and the speaker. */
    private val carInUse: DevicesState = DevicesState(
        available = true,
        devices = listOf(
            DeviceView(id = "car", name = "Car", kind = AudioDeviceKind.Bluetooth, selected = true),
            DeviceView(id = "headset", name = "Headset", kind = AudioDeviceKind.Bluetooth, selected = false, waiting = true),
            DeviceView(id = "speaker", name = "Speakerphone", kind = AudioDeviceKind.Speaker, selected = false),
        ),
        selectedByUser = "headset",
        input = AudioInput.Phone,
    )

    /** The speaker in use: the user can select the phone microphone. */
    private val speakerInUse: DevicesState = DevicesState(
        available = true,
        devices = listOf(DeviceView(id = "speaker", name = "Speakerphone", kind = AudioDeviceKind.Speaker, selected = true)),
        selectedByUser = null,
        input = AudioInput.Automatic,
    )
    private val devices: MutableStateFlow<DevicesState> = MutableStateFlow(value = carInUse)
    private val deviceActions: MutableList<DevicesAction> = mutableListOf()

    private fun start(): ScreenController {
        val screen: ConversationCarScreen = ConversationCarScreen(
            carContext = carContext,
            conversation = conversation,
            onConversation = { actions += it },
            devices = devices,
            onDevices = { deviceActions += it },
        )
        val controller: ScreenController = ScreenController(screen).moveToState(Lifecycle.State.RESUMED)
        idle()
        return controller
    }

    private fun idle() {
        shadowOf(Looper.getMainLooper()).idle()
    }

    private fun rows(template: Template): List<Row> {
        val map: MapWithContentTemplate = assertIs<MapWithContentTemplate>(value = template)
        val list: ListTemplate = assertIs<ListTemplate>(value = map.contentTemplate)
        return assertNotNull(actual = list.singleList).items.map { assertIs<Row>(value = it) }
    }

    private fun current(controller: ScreenController): List<Row> = rows(template = controller.screen.onGetTemplate())

    @Test
    fun theTemplateHasFourRowsWithConstantTitlesAndToggles() {
        val controller: ScreenController = start()
        val rows: List<Row> = current(controller = controller)
        assertEquals(expected = listOf("Connection", "Microphone", "Voice", "Audio devices"), actual = rows.map { it.title.toString() })
        assertEquals(expected = "Connected", actual = rows[0].texts.first().toString())
        // The car brings its own microphone: the output alone tells the input.
        assertEquals(expected = "Car", actual = rows[3].texts.single().toString())
        assertEquals(expected = true, actual = rows[3].isBrowsable)
        assertEquals(expected = true, actual = rows[1].toggle?.isChecked)
        assertEquals(expected = true, actual = rows[1].toggle?.isEnabled)
        assertEquals(expected = false, actual = rows[2].toggle?.isChecked)
        conversation.value = ConversationState(connection = ConnectionState.Disconnected, connectionMessage = "Login failed")
        devices.value = DevicesState()
        idle()
        val disconnected: List<Row> = current(controller = controller)
        assertEquals(expected = listOf("Connection", "Microphone", "Voice", "Audio devices"), actual = disconnected.map { it.title.toString() })
        assertEquals(expected = "Not in use", actual = disconnected[3].texts.single().toString())
        assertEquals(expected = "Disconnected · Login failed", actual = disconnected[0].texts.first().toString())
        assertEquals(expected = false, actual = disconnected[1].toggle?.isEnabled)
        assertEquals(expected = false, actual = disconnected[2].toggle?.isEnabled)
    }

    @Test
    fun theRowsSendTheActionsOfTheConversation() {
        val controller: ScreenController = start()
        val rows: List<Row> = current(controller = controller)
        assertNotNull(actual = rows[0].onClickDelegate).sendClick(done)
        assertNotNull(actual = rows[1].toggle).onCheckedChangeDelegate.sendCheckedChange(false, done)
        assertNotNull(actual = rows[2].toggle).onCheckedChangeDelegate.sendCheckedChange(true, done)
        conversation.value = ConversationState(connection = ConnectionState.Failed)
        idle()
        assertNotNull(actual = current(controller = controller)[0].onClickDelegate).sendClick(done)
        idle()
        assertEquals(
            expected = listOf(
                ConversationAction.Disconnect,
                ConversationAction.SetMic(on = false),
                ConversationAction.SetVoice(on = true),
                ConversationAction.ConnectWithoutUnlock,
            ),
            actual = actions,
        )
    }

    @Test
    fun onlyAChangeOfTheShownFieldsGivesANewTemplate() {
        val controller: ScreenController = start()
        controller.reset()
        conversation.update { it.copy(entries = it.entries + ConversationEntry(id = 1, kind = EntryKind.Reply, text = "A reply")) }
        idle()
        assertEquals(expected = 0, actual = controller.templatesReturned.size)
        conversation.update { it.copy(micOn = false) }
        idle()
        assertEquals(expected = 1, actual = controller.templatesReturned.size)
        assertEquals(expected = false, actual = rows(template = controller.templatesReturned.single())[1].toggle?.isChecked)
        // A new device in use changes the text of the row Audio devices.
        devices.value = speakerInUse
        idle()
        assertEquals(expected = 2, actual = controller.templatesReturned.size)
        assertEquals(expected = "Speakerphone · phone microphone", actual = rows(template = controller.templatesReturned.last())[3].texts.single().toString())
    }

    @Test
    fun theRowAudioDevicesOpensTheScreenOfTheDevices() {
        val controller: ScreenController = start()
        assertNotNull(actual = current(controller = controller)[3].onClickDelegate).sendClick(done)
        idle()
        val pushed: List<Screen> = carContext.getCarService(TestScreenManager::class.java).screensPushed
        assertIs<DevicesCarScreen>(value = pushed.last())
        assertEquals(expected = emptyList(), actual = actions)
    }

    private fun startDevices(): ScreenController {
        val screen: DevicesCarScreen = DevicesCarScreen(carContext = carContext, devices = devices, onDevices = { deviceActions += it })
        val controller: ScreenController = ScreenController(screen).moveToState(Lifecycle.State.RESUMED)
        idle()
        return controller
    }

    private fun sections(template: Template): List<SectionedItemList> {
        val map: MapWithContentTemplate = assertIs<MapWithContentTemplate>(value = template)
        return assertIs<ListTemplate>(value = map.contentTemplate).sectionedLists
    }

    /** Each row of the two lists as "name: marks", and its click. */
    private fun deviceRows(controller: ScreenController): List<Row> =
        sections(template = controller.screen.onGetTemplate()).flatMap { section -> section.itemList.items.map { assertIs<Row>(value = it) } }

    private fun describe(row: Row): String = row.title.toString() + row.texts.joinToString(separator = "") { ": $it" }

    @Test
    fun theScreenOfTheDevicesShowsTheListsOfThePhone() {
        val controller: ScreenController = startDevices()
        val template: Template = controller.screen.onGetTemplate()
        val list: ListTemplate = assertIs<ListTemplate>(value = assertIs<MapWithContentTemplate>(value = template).contentTemplate)
        assertEquals(expected = Action.BACK, actual = list.header?.startHeaderAction)
        assertEquals(expected = "Audio devices", actual = list.header?.title.toString())
        assertEquals(expected = listOf("Input", "Output"), actual = sections(template = template).map { it.header.toString() })
        assertEquals(
            expected = listOf(
                "Automatic: selected · with Car",
                "Phone microphone",
                "Automatic",
                "Car: in use",
                "Headset: selected · no voice link",
                "Speakerphone",
            ),
            actual = deviceRows(controller = controller).map { describe(row = it) },
        )
        // A device with its own microphone takes the choice of the microphone away.
        val phone: Row = deviceRows(controller = controller)[1]
        assertNull(actual = phone.onClickDelegate)
        assertFalse(actual = phone.isEnabled)
    }

    @Test
    fun eachItemSendsTheActionOfTheListOfThePhone() {
        devices.value = speakerInUse
        val controller: ScreenController = startDevices()
        assertEquals(
            expected = listOf("Automatic: selected", "Phone microphone: in use", "Automatic: selected", "Speakerphone: in use"),
            actual = deviceRows(controller = controller).map { describe(row = it) },
        )
        for (row in deviceRows(controller = controller)) {
            assertNotNull(actual = row.onClickDelegate).sendClick(done)
        }
        idle()
        assertEquals(
            expected = listOf(
                DevicesAction.SelectInput(input = AudioInput.Automatic),
                DevicesAction.SelectInput(input = AudioInput.Phone),
                DevicesAction.Automatic,
                DevicesAction.Select(deviceId = "speaker"),
            ),
            actual = deviceActions,
        )
    }

    @Test
    fun aChangeOfTheDevicesRefreshesTheScreenOfTheDevices() {
        val controller: ScreenController = startDevices()
        controller.reset()
        devices.value = speakerInUse
        idle()
        assertEquals(expected = 1, actual = controller.templatesReturned.size)
        assertEquals(expected = "Speakerphone: in use", actual = describe(row = deviceRows(controller = controller).last()))
    }

    @Test
    fun withoutAudioNoItemCanBeSelected() {
        devices.value = carInUse.copy(available = false, devices = carInUse.devices.map { it.copy(selected = false, waiting = false) })
        val controller: ScreenController = startDevices()
        val rows: List<Row> = deviceRows(controller = controller)
        assertEquals(expected = 6, actual = rows.size)
        for (row in rows) {
            assertNull(actual = row.onClickDelegate, message = describe(row = row))
            assertFalse(actual = row.isEnabled)
        }
        assertEquals(expected = emptyList(), actual = deviceActions)
    }

    @Test
    fun theSessionGivesTheScreenAndTheSurfaceCallback() {
        val session: Session = carSession(
            conversation = conversation,
            settings = MutableStateFlow(value = SettingsState()),
            onConversation = { actions += it },
            devices = devices,
            onDevices = { deviceActions += it },
            sound = { SoundLevel.Silence },
            onVisible = {},
        )
        SessionController(session, carContext, Intent()).moveToState(Lifecycle.State.CREATED)
        assertNotNull(actual = carContext.getCarService(TestAppManager::class.java).surfaceCallback)
    }

    @Test
    fun theSessionTellsWhenTheCarViewIsOnTheCarScreen() {
        val shown: MutableList<Boolean> = mutableListOf()
        val session: Session = carSession(
            conversation = conversation,
            settings = MutableStateFlow(value = SettingsState()),
            onConversation = { actions += it },
            devices = devices,
            onDevices = { deviceActions += it },
            sound = { SoundLevel.Silence },
            onVisible = { shown += it },
        )
        val controller: SessionController = SessionController(session, carContext, Intent())
        controller.moveToState(Lifecycle.State.CREATED)
        assertEquals(expected = emptyList(), actual = shown)
        controller.moveToState(Lifecycle.State.STARTED)
        assertEquals(expected = listOf(true), actual = shown)
        controller.moveToState(Lifecycle.State.CREATED)
        assertEquals(expected = listOf(true, false), actual = shown)
        controller.moveToState(Lifecycle.State.STARTED)
        controller.moveToState(Lifecycle.State.DESTROYED)
        // The stop and the end of the session each give false.
        assertEquals(expected = listOf(true, false, true, false, false), actual = shown)
    }
}
