package io.github.npstash.gustav.voicecode.car

import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.unit.IntRect
import androidx.car.app.testing.TestCarContext
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.github.takahirom.roborazzi.captureRoboImage
import io.github.npstash.gustav.voicecode.background.BackgroundStyle
import io.github.npstash.gustav.voicecode.core.model.AgentChat
import io.github.npstash.gustav.voicecode.core.model.AgentState
import io.github.npstash.gustav.voicecode.core.model.ConnectionState
import io.github.npstash.gustav.voicecode.core.model.ConversationPhase
import io.github.npstash.gustav.voicecode.core.model.EntryKind
import io.github.npstash.gustav.voicecode.core.ports.SoundLevel
import io.github.npstash.gustav.voicecode.core.view.ConversationEntry
import io.github.npstash.gustav.voicecode.core.view.ConversationState
import io.github.npstash.gustav.voicecode.core.view.SettingsState
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Rule
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Draws the car view on the JVM at the size of a car screen and writes its picture. */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w1280dp-h720dp-land-mdpi")
class CarViewTest {
    @get:Rule
    val rule = createComposeRule()

    private val pictures: File = File(System.getProperty("test.output.dir"), "views")

    private val connected: ConversationState = ConversationState(
        connection = ConnectionState.Connected,
        conversationState = ConversationPhase.Listening,
        agent = "claude",
        agentState = AgentState.Idle,
        agentChat = AgentChat(id = "c1", title = "Fix the tests", workspace = "voice_code"),
        status = "Reads the test files",
        entries = listOf(
            ConversationEntry(id = 1, kind = EntryKind.Spoken, text = "What is the date today", history = true),
            ConversationEntry(id = 2, kind = EntryKind.Reply, text = "It is Monday, the fourteenth of December.", history = true),
            ConversationEntry(id = 3, kind = EntryKind.Notice, text = "The agent claude started"),
            ConversationEntry(id = 4, kind = EntryKind.Spoken, text = "Run the tests of the module car"),
            ConversationEntry(id = 5, kind = EntryKind.Reply, text = "All tests of the module car pass."),
        ),
        canSend = true,
    )

    private fun show(
        state: ConversationState,
        visibleArea: IntRect?,
        entries: LazyListState = LazyListState(),
        background: BackgroundStyle = BackgroundStyle.Flames,
    ) {
        rule.setContent {
            CarConversationView(state = state, background = background, sound = { SoundLevel.Silence }, visibleArea = visibleArea, entries = entries)
        }
    }

    private fun picture(name: String) {
        pictures.mkdirs()
        rule.onRoot().captureRoboImage(file = File(pictures, "$name.png"))
    }

    @Test
    fun theCarViewShowsTheStateLinesAndTheNewestEntry() {
        show(state = connected, visibleArea = null)
        for (text in listOf("Connected · claude · idle · Listening", "Fix the tests · voice_code", "Reads the test files", "All tests of the module car pass.")) {
            rule.onNodeWithText(text = text).assertIsDisplayed()
        }
        picture(name = "car_conversation")
    }

    @Test
    fun theTextStaysInTheVisibleArea() {
        // The list of the template covers the left part of the screen.
        val left: Int = 420
        show(state = connected, visibleArea = IntRect(left = left, top = 0, right = 1280, bottom = 720))
        for (text in listOf("Reads the test files", "All tests of the module car pass.", "Run the tests of the module car")) {
            // At the density mdpi, one pixel is one dp of the car screen.
            val bounds: Rect = rule.onNodeWithText(text = text).assertIsDisplayed().fetchSemanticsNode().boundsInRoot
            assertTrue(actual = bounds.left >= left && bounds.right <= 1280f, message = "$text is at $bounds")
        }
        picture(name = "car_conversation_visible_area")
    }

    @Test
    fun theEntriesHaveALargeType() {
        show(state = connected, visibleArea = null)
        val height: Float = rule.onNodeWithText(text = "All tests of the module car pass.").fetchSemanticsNode().boundsInRoot.height
        // At the density mdpi, one line of a text of 24 sp is about 28 pixels high. The text of a phone is 16 sp.
        assertTrue(actual = height >= 28f, message = "The line has the height $height")
    }

    @Test
    fun aNewEntryShowsAtTheBottomAndAScrollShowsTheOlderEntries() {
        val many: List<ConversationEntry> = (1L..30L).map { ConversationEntry(id = it, kind = EntryKind.Reply, text = "Reply number $it") }
        val state: MutableState<ConversationState> = mutableStateOf(value = connected.copy(entries = many))
        val surface: CarSurface = CarSurface(
            carContext = TestCarContext.createCarContext(ApplicationProvider.getApplicationContext()),
            conversation = MutableStateFlow(value = state.value),
            settings = MutableStateFlow(value = SettingsState()),
            sound = { SoundLevel.Silence },
        )
        rule.setContent {
            CarConversationView(state = state.value, background = BackgroundStyle.Flames, sound = { SoundLevel.Silence }, visibleArea = null, entries = surface.entries)
        }
        rule.onNodeWithText(text = "Reply number 30").assertIsDisplayed()
        rule.runOnIdle { state.value = state.value.copy(entries = many + ConversationEntry(id = 31, kind = EntryKind.Reply, text = "Reply number 31")) }
        rule.onNodeWithText(text = "Reply number 31").assertIsDisplayed()
        // A move of the finger down shows the older entries.
        rule.runOnIdle { surface.onScroll(distanceX = 0f, distanceY = -2000f) }
        rule.waitForIdle()
        assertTrue(actual = surface.entries.firstVisibleItemIndex > 0)
        rule.onNodeWithText(text = "Reply number 31").assertIsNotDisplayed()
        rule.runOnIdle { surface.onScroll(distanceX = 0f, distanceY = 100000f) }
        rule.waitForIdle()
        assertEquals(expected = 0, actual = surface.entries.firstVisibleItemIndex)
        rule.onNodeWithText(text = "Reply number 31").assertIsDisplayed()
    }

    @Test
    fun theBackgroundPlainShowsOnlyTheColourOfTheState() {
        show(state = connected, visibleArea = null, background = BackgroundStyle.Plain)
        rule.onNodeWithText(text = "All tests of the module car pass.").assertIsDisplayed()
        picture(name = "car_conversation_plain")
    }

    @Test
    fun withoutAConnectionTheViewSaysSo() {
        show(state = ConversationState(connection = ConnectionState.Failed, connectionMessage = "Login failed"), visibleArea = null)
        rule.onNodeWithText(text = "No connection").assertIsDisplayed()
        rule.onNodeWithText(text = "Login failed").assertIsDisplayed()
        picture(name = "car_conversation_disconnected")
    }
}
