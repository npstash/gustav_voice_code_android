package io.github.npstash.gustav.voicecode.ui

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeDown
import androidx.compose.ui.test.swipe
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.github.takahirom.roborazzi.captureRoboImage
import io.github.npstash.gustav.voicecode.core.config.ConfigKey
import io.github.npstash.gustav.voicecode.core.config.ValueSource
import io.github.npstash.gustav.voicecode.core.model.ConnectionState
import io.github.npstash.gustav.voicecode.core.model.ConversationPhase
import io.github.npstash.gustav.voicecode.core.model.EntryKind
import io.github.npstash.gustav.voicecode.core.model.SpokenWord
import io.github.npstash.gustav.voicecode.core.ports.SoundLevel
import io.github.npstash.gustav.voicecode.core.view.AppView
import io.github.npstash.gustav.voicecode.core.view.CommandsState
import io.github.npstash.gustav.voicecode.core.view.ConversationEntry
import io.github.npstash.gustav.voicecode.core.view.ConversationState
import io.github.npstash.gustav.voicecode.core.view.DevicesState
import io.github.npstash.gustav.voicecode.core.view.HighlightLayout
import io.github.npstash.gustav.voicecode.core.view.NavigationState
import io.github.npstash.gustav.voicecode.core.view.ServiceSettingsState
import io.github.npstash.gustav.voicecode.core.view.SettingValue
import io.github.npstash.gustav.voicecode.core.view.SettingsState
import io.github.npstash.gustav.voicecode.core.view.SpeechHighlight
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.time.Duration
import org.junit.Rule
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Draws the highlight of the spoken words and checks the scroll of the conversation while a speech plays. */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w360dp-h780dp-xxhdpi")
class HighlightViewTest {
    @get:Rule
    val rule = createComposeRule()

    private val pictures = File(System.getProperty("test.output.dir"), "views")

    private val text = "Hello world, the tests pass."

    private fun words(text: String): List<SpokenWord> =
        Regex(pattern = "[A-Za-z]+").findAll(input = text).mapIndexed { index: Int, match: MatchResult ->
            SpokenWord(
                start = match.range.first,
                end = match.range.last + 1,
                textStart = match.range.first,
                textEnd = match.range.last + 1,
                startMs = index * 300,
                endMs = index * 300 + 250,
            )
        }.toList()

    /** The pixels in the colour of the peak of the highlight. */
    private fun yellow(name: String): Int {
        pictures.mkdirs()
        val file = File(pictures, "$name.png")
        rule.onRoot().captureRoboImage(file = file)
        val image: Bitmap = BitmapFactory.decodeFile(file.path)
        var count = 0
        for (x in 0 until image.width) {
            for (y in 0 until image.height) {
                val pixel = Color(image.getPixel(x, y))
                if (pixel.red > 0.8f && pixel.green > 0.65f && pixel.blue < 0.5f) count += 1
            }
        }
        return count
    }

    private fun showText(peak: MutableState<Double?>) {
        val layout = HighlightLayout(text = text, shown = shownPositions(markdown = text), words = words(text = text))
        rule.setContent {
            Box(modifier = Modifier.background(color = Color.Black).padding(all = 16.dp)) {
                MarkdownText(
                    text = text,
                    style = TextStyle(color = Color(0xFFE2E6EA), fontSize = 24.sp),
                    modifier = Modifier,
                    highlight = TextHighlight(layout = layout, peak = peak, reach = 8),
                )
            }
        }
    }

    @Test
    fun thePeakOfTheHighlightHasItsColour() {
        showText(peak = mutableStateOf(value = 3.0))
        assertTrue(yellow(name = "highlight_peak") > 20)
    }

    @Test
    fun withoutAPeakTheTextHasNoHighlight() {
        showText(peak = mutableStateOf(value = null))
        assertEquals(expected = 0, actual = yellow(name = "highlight_none"))
    }

    private val replay: ConversationEntry = ConversationEntry(id = 1, kind = EntryKind.Reply, text = "The replay of an old reply.")

    private fun commands(count: Int): List<ConversationEntry> =
        (2 until 2 + count).map { ConversationEntry(id = it.toLong(), kind = EntryKind.Spoken, text = "Command $it") }

    private fun conversation(entries: List<ConversationEntry>, speaking: Boolean): ConversationState = ConversationState(
        connection = ConnectionState.Connected,
        conversationState = ConversationPhase.Speaking,
        entries = entries,
        speech = if (speaking) SpeechHighlight(entryId = 1, words = words(text = replay.text), startedAt = Duration.ZERO) else null,
    )

    private fun show(state: MutableState<ConversationState>, elapsed: () -> Duration = { Duration.ZERO }) {
        rule.mainClock.autoAdvance = false
        rule.setContent {
            AppUi(
                navigation = NavigationState(view = AppView.Conversation),
                conversation = state.value,
                commands = CommandsState(),
                devices = DevicesState(),
                settings = SettingsState(
                    values = listOf(SettingValue(key = ConfigKey.GuardEnabled, value = "off", source = ValueSource.Default, isSet = true)),
                ),
                serviceSettings = ServiceSettingsState(),
                sound = { SoundLevel.Silence },
                // The clock stands at the first sound unless the test sets it: the highlight stays at the first word.
                elapsed = elapsed,
                onNavigation = {},
                onConversation = {},
                onCommands = {},
                onDevices = {},
                onSettings = {},
                onServiceSettings = {},
            )
        }
        frames()
    }

    @Test
    fun aPauseAfterTheKnownWordsIsNoEndOfTheSpeech() {
        val state: MutableState<ConversationState> = mutableStateOf(conversation(entries = listOf(replay) + commands(count = 40), speaking = true))
        // The clock is long after the known words: the highlight left them, and the next sentence did not come yet.
        show(state = state, elapsed = { Duration.parse("60s") })
        rule.onNodeWithText(text = replay.text).assertIsDisplayed()
        state.value = state.value.copy(entries = state.value.entries + ConversationEntry(id = 99, kind = EntryKind.Spoken, text = "Command new"))
        frames()
        rule.onNodeWithText(text = "Command new").assertDoesNotExist()
        state.value = state.value.copy(speech = null)
        frames()
        rule.onNodeWithText(text = "Command new").assertIsDisplayed()
    }

    @Test
    fun aScrollOfTheUserStopsTheMoveToTheNewestEntryAfterTheSpeech() {
        val state: MutableState<ConversationState> = mutableStateOf(conversation(entries = listOf(replay) + commands(count = 40), speaking = true))
        show(state = state)
        rule.onNodeWithText(text = replay.text).assertIsDisplayed()
        rule.onNodeWithText(text = replay.text).performTouchInput { swipeDown() }
        frames()
        state.value = state.value.copy(entries = state.value.entries + ConversationEntry(id = 99, kind = EntryKind.Spoken, text = "Command new"))
        frames()
        state.value = state.value.copy(speech = null)
        frames()
        rule.onNodeWithText(text = "Command new").assertDoesNotExist()
    }

    @Test
    fun anEntryThatTheListDropsDoesNotMoveTheListBackToTheSpokenEntry() {
        val first = ConversationEntry(id = 100, kind = EntryKind.Spoken, text = "The oldest command")
        val state: MutableState<ConversationState> =
            mutableStateOf(conversation(entries = listOf(first, replay) + commands(count = 40), speaking = true))
        show(state = state)
        rule.onNodeWithText(text = replay.text).assertIsDisplayed()
        // The user scrolls away from the spoken entry.
        repeat(times = 6) { rule.onRoot().performTouchInput { swipe(start = center, end = Offset(x = centerX, y = 0f)) } }
        frames()
        rule.onNodeWithText(text = replay.text).assertDoesNotExist()
        // The list drops its oldest entry: the index of the spoken entry changes.
        state.value = state.value.copy(entries = state.value.entries.drop(n = 1))
        frames()
        rule.onNodeWithText(text = replay.text).assertDoesNotExist()
    }

    private fun frames() {
        repeat(times = 10) { rule.mainClock.advanceTimeByFrame() }
    }

    @Test
    fun aReplayShowsItsBubbleAlsoFarUpAndANewEntryWaitsForTheEndOfTheSpeech() {
        val state: MutableState<ConversationState> = mutableStateOf(conversation(entries = listOf(replay) + commands(count = 40), speaking = false))
        show(state = state)
        rule.onNodeWithText(text = "Command 41").assertIsDisplayed()
        rule.onNodeWithText(text = replay.text).assertDoesNotExist()

        // The replay starts: the list goes up to its bubble.
        state.value = conversation(entries = state.value.entries, speaking = true)
        frames()
        rule.onNodeWithText(text = replay.text).assertIsDisplayed()

        // A new entry during the speech does not move the list.
        state.value = state.value.copy(entries = state.value.entries + ConversationEntry(id = 99, kind = EntryKind.Spoken, text = "Command new"))
        frames()
        rule.onNodeWithText(text = replay.text).assertIsDisplayed()
        rule.onNodeWithText(text = "Command new").assertDoesNotExist()

        // The end of the speech moves the list to the newest entry.
        state.value = state.value.copy(speech = null)
        frames()
        rule.onNodeWithText(text = "Command new").assertIsDisplayed()
    }
}
