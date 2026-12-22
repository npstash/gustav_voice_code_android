package io.github.npstash.gustav.voicecode.car

import android.content.Intent
import android.os.Looper
import androidx.car.app.OnDoneCallback
import androidx.car.app.Session
import androidx.car.app.model.ListTemplate
import androidx.car.app.model.Row
import androidx.car.app.model.Template
import androidx.car.app.navigation.model.MapWithContentTemplate
import androidx.car.app.testing.ScreenController
import androidx.car.app.testing.SessionController
import androidx.car.app.testing.TestAppManager
import androidx.car.app.testing.TestCarContext
import androidx.lifecycle.Lifecycle
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.npstash.gustav.voicecode.core.model.ConnectionState
import io.github.npstash.gustav.voicecode.core.model.EntryKind
import io.github.npstash.gustav.voicecode.core.ports.SoundLevel
import io.github.npstash.gustav.voicecode.core.view.ConversationAction
import io.github.npstash.gustav.voicecode.core.view.ConversationEntry
import io.github.npstash.gustav.voicecode.core.view.ConversationState
import io.github.npstash.gustav.voicecode.core.view.SettingsState
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotNull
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

    private fun start(): ScreenController {
        val screen: ConversationCarScreen = ConversationCarScreen(carContext = carContext, conversation = conversation, onConversation = { actions += it })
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
    fun theTemplateHasThreeRowsWithConstantTitlesAndToggles() {
        val controller: ScreenController = start()
        val rows: List<Row> = current(controller = controller)
        assertEquals(expected = listOf("Connection", "Microphone", "Voice"), actual = rows.map { it.title.toString() })
        assertEquals(expected = "Connected", actual = rows[0].texts.first().toString())
        assertEquals(expected = true, actual = rows[1].toggle?.isChecked)
        assertEquals(expected = true, actual = rows[1].toggle?.isEnabled)
        assertEquals(expected = false, actual = rows[2].toggle?.isChecked)
        conversation.value = ConversationState(connection = ConnectionState.Disconnected, connectionMessage = "Login failed")
        idle()
        val disconnected: List<Row> = current(controller = controller)
        assertEquals(expected = listOf("Connection", "Microphone", "Voice"), actual = disconnected.map { it.title.toString() })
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
    }

    @Test
    fun theSessionGivesTheScreenAndTheSurfaceCallback() {
        val session: Session = carSession(
            conversation = conversation,
            settings = MutableStateFlow(value = SettingsState()),
            onConversation = { actions += it },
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
