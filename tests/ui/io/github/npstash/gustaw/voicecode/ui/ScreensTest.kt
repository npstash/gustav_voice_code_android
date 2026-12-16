package io.github.npstash.gustaw.voicecode.ui

import android.graphics.BitmapFactory
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.github.takahirom.roborazzi.captureRoboImage
import io.github.npstash.gustaw.voicecode.core.config.ConfigKey
import io.github.npstash.gustaw.voicecode.core.config.ValueSource
import io.github.npstash.gustaw.voicecode.core.model.AgentChat
import io.github.npstash.gustaw.voicecode.core.model.AgentState
import io.github.npstash.gustaw.voicecode.core.model.ConnectionState
import io.github.npstash.gustaw.voicecode.core.model.ConversationPhase
import io.github.npstash.gustaw.voicecode.core.model.EntryKind
import io.github.npstash.gustaw.voicecode.core.ports.AudioDeviceKind
import io.github.npstash.gustaw.voicecode.core.view.AppView
import io.github.npstash.gustaw.voicecode.core.view.ChoiceView
import io.github.npstash.gustaw.voicecode.core.view.CommandOutputView
import io.github.npstash.gustaw.voicecode.core.view.CommandView
import io.github.npstash.gustaw.voicecode.core.view.CommandsAction
import io.github.npstash.gustaw.voicecode.core.view.CommandsState
import io.github.npstash.gustaw.voicecode.core.view.ConversationAction
import io.github.npstash.gustaw.voicecode.core.view.ConversationEntry
import io.github.npstash.gustaw.voicecode.core.view.ConversationState
import io.github.npstash.gustaw.voicecode.core.view.DeliveryStage
import io.github.npstash.gustaw.voicecode.core.view.DeviceView
import io.github.npstash.gustaw.voicecode.core.view.DevicesAction
import io.github.npstash.gustaw.voicecode.core.view.DevicesState
import io.github.npstash.gustaw.voicecode.core.view.EntryDelivery
import io.github.npstash.gustaw.voicecode.core.view.NavigationAction
import io.github.npstash.gustaw.voicecode.core.view.NavigationState
import io.github.npstash.gustaw.voicecode.core.view.SettingError
import io.github.npstash.gustaw.voicecode.core.view.SettingValue
import io.github.npstash.gustaw.voicecode.core.view.SettingsAction
import io.github.npstash.gustaw.voicecode.core.view.SettingsState
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import org.junit.Rule
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Draws each view from a state on the JVM, writes its picture and checks the actions that the view sends. */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w360dp-h780dp-xxhdpi")
class ScreensTest {
    @get:Rule
    val rule = createComposeRule()

    private val pictures = File(System.getProperty("test.output.dir"), "views")

    /** The actions that the UI sent, as text. */
    private val actions: MutableList<String> = mutableListOf()

    private val connected = ConversationState(
        connection = ConnectionState.Connected,
        conversationState = ConversationPhase.Working,
        agent = "claude",
        agentState = AgentState.Working,
        agentChat = AgentChat(id = "c1", title = "Fix the tests", workspace = "voice_code"),
        status = "Reads the test files",
        entries = listOf(
            ConversationEntry(id = 1, kind = EntryKind.Spoken, text = "What is the date today", time = "2026-12-14T20:15:30.123Z", history = true),
            ConversationEntry(id = 2, kind = EntryKind.Reply, text = "It is Monday, the fourteenth of December.", history = true),
            ConversationEntry(id = 3, kind = EntryKind.Notice, text = "The agent claude started"),
            ConversationEntry(
                id = null,
                kind = EntryKind.NotSent,
                text = "Heard: \"I'll get this.\" or \"Audio test.\"",
                title = "Not sent: too short to be sure",
            ),
            ConversationEntry(
                id = 4,
                kind = EntryKind.Typed,
                text = "run the tests",
                request = "r-1",
                delivery = EntryDelivery(stage = DeliveryStage.Failed, reason = "busy"),
            ),
        ),
        device = "Speakerphone",
        canSend = true,
    )

    private val commands = CommandsState(
        available = true,
        administrator = true,
        commands = listOf(
            CommandView(id = "status", number = 1, title = "Status"),
            CommandView(id = "agent", number = 6, title = "Agent"),
        ),
        output = CommandOutputView(
            command = "agent",
            lines = listOf("Current agent: claude"),
            choices = listOf(
                ChoiceView(number = 0, label = "Back", current = null, needsValue = false),
                ChoiceView(number = 1, label = "codex", current = null, needsValue = false),
                ChoiceView(
                    number = 2,
                    label = "Model",
                    current = "default",
                    note = "Applies to a new chat",
                    needsValue = true,
                ),
            ),
        ),
    )

    private val devices = DevicesState(
        available = true,
        devices = listOf(
            DeviceView(id = "s", name = "Speakerphone", kind = AudioDeviceKind.Speaker, selected = false),
            DeviceView(id = "e", name = "Earpiece", kind = AudioDeviceKind.Earpiece, selected = false),
            DeviceView(id = "b", name = "Car", kind = AudioDeviceKind.Bluetooth, selected = true),
        ),
    )

    private val settings = SettingsState(
        values = listOf(
            SettingValue(key = ConfigKey.ServiceUrl, value = "https://voice-code.example.org", source = ValueSource.Local, isSet = true),
            SettingValue(key = ConfigKey.User, value = "tester", source = ValueSource.Local, isSet = true),
            SettingValue(key = ConfigKey.Password, value = "", source = ValueSource.Default, isSet = false),
            SettingValue(
                key = ConfigKey.SpeechSide,
                value = "app",
                source = ValueSource.Local,
                isSet = true,
                note = "Speech engine: Test engine",
            ),
            SettingValue(key = ConfigKey.RejoinIntervalS, value = "5", source = ValueSource.Default, isSet = true),
        ),
        errors = listOf(
            SettingError(key = null, reason = "The local file cannot be read: config.json: open failed: EACCES (Permission denied)"),
            SettingError(key = ConfigKey.Password, reason = "A connect needs this value"),
            SettingError(key = ConfigKey.RejoinIntervalS, reason = "Must be from 1 to 300"),
        ),
        unknownKeys = listOf("later_key"),
        pendingConnect = true,
    )

    private fun show(view: AppView, conversation: ConversationState = connected) {
        rule.setContent {
            AppUi(
                navigation = NavigationState(view = view),
                conversation = conversation,
                commands = commands,
                devices = devices,
                settings = settings,
                onNavigation = { actions += it.toString() },
                onConversation = { actions += it.toString() },
                onCommands = { actions += it.toString() },
                onDevices = { actions += it.toString() },
                onSettings = { actions += it.toString() },
            )
        }
    }

    private fun picture(name: String) {
        pictures.mkdirs()
        rule.onRoot().captureRoboImage(file = File(pictures, "$name.png"))
    }

    @Test
    fun conversationDrawsItsStateAndSendsItsActions() {
        show(view = AppView.Conversation)
        for (text in listOf("Connected", "Working", "Agent claude · working", "Reads the test files", "run the tests", "failed: busy")) {
            rule.onNodeWithText(text = text, substring = true).assertIsDisplayed()
        }
        // An entry that was not sent shows its title and the texts, and no label of the kind.
        rule.onNodeWithText(text = "Not sent: too short to be sure").assertIsDisplayed()
        rule.onNodeWithText(text = "Heard: \"I'll get this.\" or \"Audio test.\"").assertIsDisplayed()
        rule.onNodeWithText(text = "not sent").assertDoesNotExist()
        rule.onNodeWithText(text = "Microphone on").assertIsDisplayed()
        rule.onNodeWithText(text = "Microphone off").assertDoesNotExist()
        rule.onNodeWithText(text = "Try now").assertDoesNotExist()
        picture(name = "conversation")
        rule.onNodeWithText(text = "Disconnect").performClick()
        rule.onNodeWithText(text = "Speakerphone").performClick()
        rule.onNodeWithText(text = "Type a command").performTextInput(text = "a typed command")
        rule.onNodeWithContentDescription(label = "Send").performClick()
        rule.onNodeWithText(text = "Commands").performClick()
        assertEquals(
            expected = listOf(
                ConversationAction.Disconnect.toString(),
                ConversationAction.OpenDevices.toString(),
                ConversationAction.SendTyped(text = "a typed command").toString(),
                NavigationAction.Open(view = AppView.Commands).toString(),
            ),
            actual = actions,
        )
    }

    @Test
    fun conversationWithoutAConnectionShowsTheReasonAndConnect() {
        show(
            view = AppView.Conversation,
            conversation = ConversationState(
                connection = ConnectionState.Reconnecting,
                connectionMessage = "The service is not available: HTTP 502",
                canRetry = true,
            ),
        )
        rule.onNodeWithText(text = "Reconnecting").assertIsDisplayed()
        rule.onNodeWithText(text = "The service is not available: HTTP 502").assertIsDisplayed()
        rule.onNodeWithContentDescription(label = "Send").assertIsNotEnabled()
        picture(name = "conversation_reconnecting")
        // While the app waits for the next login, the view offers the login at once.
        rule.onNodeWithText(text = "Try now").performClick()
        rule.onNodeWithText(text = "Disconnect").performClick()
        assertEquals(
            expected = listOf(ConversationAction.Connect.toString(), ConversationAction.Disconnect.toString()),
            actual = actions,
        )
    }

    @Test
    fun conversationMarksTheMicrophoneThatIsOffAndTheDeviceWithoutAVoiceLink() {
        show(
            view = AppView.Conversation,
            conversation = connected.copy(
                micOn = false,
                conversationState = ConversationPhase.Listening,
                deviceWaiting = "Headphones (BT)",
            ),
        )
        // The mark in the state line and the text of the switch. The state line does not say Listening.
        rule.onAllNodesWithText(text = "Microphone off").assertCountEquals(expectedSize = 2)
        rule.onNodeWithText(text = "Listening").assertDoesNotExist()
        rule.onNodeWithText(text = "No voice link to Headphones (BT).").assertIsDisplayed()
        rule.onNodeWithText(text = "Speakerphone").assertIsDisplayed()
        picture(name = "conversation_microphone_off")
        rule.onNodeWithText(text = "Agent claude", substring = true).assertIsDisplayed()
        assertEquals(expected = emptyList(), actual = actions)
        // The action beside the line asks for the device.
        rule.onNodeWithText(text = "Use Headphones (BT)").performClick()
        assertEquals(expected = listOf(ConversationAction.UseDevice.toString()), actual = actions)
    }

    @Test
    fun devicesMarkTheDeviceWithoutAVoiceLink() {
        rule.setContent {
            AppUi(
                navigation = NavigationState(view = AppView.Devices),
                conversation = connected,
                commands = commands,
                devices = devices.copy(
                    devices = listOf(
                        DeviceView(id = "s", name = "Speakerphone", kind = AudioDeviceKind.Speaker, selected = true),
                        DeviceView(id = "b", name = "Car", kind = AudioDeviceKind.Bluetooth, selected = false, waiting = true),
                    ),
                ),
                settings = settings,
                onNavigation = { actions += it.toString() },
                onConversation = { actions += it.toString() },
                onCommands = { actions += it.toString() },
                onDevices = { actions += it.toString() },
                onSettings = { actions += it.toString() },
            )
        }
        rule.onNodeWithText(text = "in use").assertIsDisplayed()
        rule.onNodeWithText(text = "no voice link").assertIsDisplayed()
        picture(name = "devices_no_voice_link")
        // A selection of the device that waits goes out.
        rule.onNodeWithText(text = "Car").performClick()
        assertEquals(expected = listOf(DevicesAction.Select(deviceId = "b").toString()), actual = actions)
    }

    @Test
    fun commandsDrawTheListAndTheOutputAndSendTheChoices() {
        show(view = AppView.Commands)
        rule.onNodeWithText(text = "Current agent: claude").assertIsDisplayed()
        rule.onNodeWithText(text = "Applies to a new chat").assertIsDisplayed()
        picture(name = "commands")
        rule.onNodeWithText(text = "1  Status").performClick()
        rule.onNodeWithText(text = "1  codex").performClick()
        rule.onNodeWithText(text = "2  Model").performTextInput(text = "fast")
        rule.onNodeWithText(text = "Set").performClick()
        rule.onNodeWithText(text = "0  Back").performClick()
        assertEquals(
            expected = listOf(
                CommandsAction.Run(commandId = "status").toString(),
                CommandsAction.Choose(number = 1, value = null).toString(),
                CommandsAction.Choose(number = 2, value = "fast").toString(),
                CommandsAction.Back.toString(),
            ),
            actual = actions,
        )
    }

    @Test
    fun devicesDrawTheListAndSendTheSelection() {
        show(view = AppView.Devices)
        rule.onNodeWithText(text = "in use").assertIsDisplayed()
        rule.onNodeWithText(text = "Bluetooth").assertIsDisplayed()
        picture(name = "devices")
        rule.onNodeWithText(text = "Speakerphone").performClick()
        rule.onNodeWithText(text = "Automatic").performClick()
        rule.onNodeWithContentDescription(label = "Back").performClick()
        assertEquals(
            expected = listOf(
                DevicesAction.Select(deviceId = "s").toString(),
                DevicesAction.Automatic.toString(),
                NavigationAction.Back.toString(),
            ),
            actual = actions,
        )
    }

    @Test
    fun settingsDrawTheValuesAndSendAChange() {
        show(view = AppView.Settings)
        for (text in listOf("Applies at the next login, also at an automatic one", "https://voice-code.example.org", "not set", "A connect needs this value")) {
            rule.onNodeWithText(text = text).assertIsDisplayed()
        }
        picture(name = "settings")
        rule.onNodeWithText(text = "later_key", substring = true).assertExists()
        rule.onNodeWithText(text = "Must be from 1 to 300").assertExists()
        rule.onNodeWithText(text = "The local file cannot be read: config.json: open failed: EACCES (Permission denied)").assertExists()
        rule.onNodeWithText(text = "Speech engine: Test engine").assertExists()
        assertEquals(expected = emptyList(), actual = actions)
    }

    @Test
    fun aTypedCommandShowsOnlyTheCaptionsWaitsAndFailed() {
        fun typed(id: Long, text: String, stage: DeliveryStage, reason: String? = null): ConversationEntry = ConversationEntry(
            id = id,
            kind = EntryKind.Typed,
            text = text,
            request = "r-$id",
            delivery = EntryDelivery(stage = stage, reason = reason),
        )
        show(
            view = AppView.Conversation,
            conversation = connected.copy(
                entries = listOf(
                    typed(id = 1, text = "first command", stage = DeliveryStage.Sending),
                    typed(id = 2, text = "second command", stage = DeliveryStage.Waiting),
                    typed(id = 3, text = "third command", stage = DeliveryStage.Accepted),
                    typed(id = 4, text = "fourth command", stage = DeliveryStage.Failed, reason = "busy"),
                ),
            ),
        )
        for (text in listOf("first command", "second command", "third command", "fourth command", "waits", "failed: busy")) {
            rule.onNodeWithText(text = text).assertIsDisplayed()
        }
        rule.onNodeWithText(text = "accepted").assertDoesNotExist()
        rule.onNodeWithText(text = "sending").assertDoesNotExist()
        picture(name = "conversation_delivery")
    }

    @Test
    fun anEntryOfTheHistoryLooksAsANewEntry() {
        show(
            view = AppView.Conversation,
            conversation = connected.copy(
                entries = listOf(
                    ConversationEntry(id = 1, kind = EntryKind.Reply, text = "The same text.", history = true),
                    ConversationEntry(id = 2, kind = EntryKind.Reply, text = "The same text.", history = false),
                ),
            ),
        )
        val entries = rule.onAllNodesWithText(text = "The same text.")
        entries.assertCountEquals(expectedSize = 2)
        pictures.mkdirs()
        val files: List<File> = listOf(File(pictures, "entry_history.png"), File(pictures, "entry_new.png"))
        entries[0].captureRoboImage(file = files[0])
        entries[1].captureRoboImage(file = files[1])
        val old = BitmapFactory.decodeFile(files[0].path)
        val new = BitmapFactory.decodeFile(files[1].path)
        assertTrue(actual = old.sameAs(new), message = "an entry of the history has other colours than a new entry")
    }

    @Test
    fun conversationOffersTheReleaseOfTheBluetoothDeviceInUse() {
        show(
            view = AppView.Conversation,
            conversation = connected.copy(device = "Headphones (BT)", deviceRelease = "Headphones (BT)"),
        )
        rule.onNodeWithText(text = "Headphones (BT)").assertIsDisplayed()
        rule.onNodeWithText(text = "No voice link", substring = true).assertDoesNotExist()
        picture(name = "conversation_release")
        rule.onNodeWithText(text = "Release Headphones (BT)").performClick()
        assertEquals(expected = listOf(ConversationAction.ReleaseDevice.toString()), actual = actions)
    }

    @Test
    fun conversationWithoutTimedTriesSaysThatTheAppWaits() {
        show(
            view = AppView.Conversation,
            conversation = ConversationState(
                connection = ConnectionState.Reconnecting,
                connectionMessage = "No connection. The app waits for the network or for Try now.",
                canRetry = true,
            ),
        )
        rule.onNodeWithText(text = "No connection. The app waits for the network or for Try now.").assertIsDisplayed()
        rule.onNodeWithText(text = "Try now").performClick()
        assertEquals(expected = listOf(ConversationAction.Connect.toString()), actual = actions)
    }
}
