package io.github.npstash.gustav.voicecode.ui

import android.content.ClipboardManager
import android.content.Context
import android.content.res.Configuration
import android.graphics.BitmapFactory
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertIsNotDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsNotFocused
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasStateDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.isSelectable
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.printToString
import androidx.compose.ui.test.swipeLeft
import androidx.compose.ui.test.swipeRight
import androidx.compose.ui.test.withKeyDown
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpRect
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.github.takahirom.roborazzi.captureRoboImage
import io.github.npstash.gustav.voicecode.core.config.ConfigKey
import io.github.npstash.gustav.voicecode.core.config.ValueSource
import io.github.npstash.gustav.voicecode.core.model.AgentChat
import io.github.npstash.gustav.voicecode.core.model.AgentState
import io.github.npstash.gustav.voicecode.core.model.ConnectionState
import io.github.npstash.gustav.voicecode.core.model.ConversationPhase
import io.github.npstash.gustav.voicecode.core.model.EntryKind
import io.github.npstash.gustav.voicecode.core.model.SettingKind
import io.github.npstash.gustav.voicecode.core.model.SettingOption
import io.github.npstash.gustav.voicecode.core.model.UserSetting
import io.github.npstash.gustav.voicecode.core.ports.AudioDeviceKind
import io.github.npstash.gustav.voicecode.core.ports.AudioInput
import io.github.npstash.gustav.voicecode.core.ports.SoundLevel
import io.github.npstash.gustav.voicecode.core.view.AppView
import io.github.npstash.gustav.voicecode.core.view.ChoiceView
import io.github.npstash.gustav.voicecode.core.view.CommandOutputView
import io.github.npstash.gustav.voicecode.core.view.CommandView
import io.github.npstash.gustav.voicecode.core.view.CommandsAction
import io.github.npstash.gustav.voicecode.core.view.CommandsState
import io.github.npstash.gustav.voicecode.core.view.ConversationAction
import io.github.npstash.gustav.voicecode.core.view.ConversationEntry
import io.github.npstash.gustav.voicecode.core.view.ConversationState
import io.github.npstash.gustav.voicecode.core.view.DeliveryStage
import io.github.npstash.gustav.voicecode.core.view.DeviceSetting
import io.github.npstash.gustav.voicecode.core.view.DeviceView
import io.github.npstash.gustav.voicecode.core.view.DevicesAction
import io.github.npstash.gustav.voicecode.core.view.DevicesState
import io.github.npstash.gustav.voicecode.core.view.EntryDelivery
import io.github.npstash.gustav.voicecode.core.view.NavigationAction
import io.github.npstash.gustav.voicecode.core.view.NavigationState
import io.github.npstash.gustav.voicecode.core.view.ReplayFailure
import io.github.npstash.gustav.voicecode.core.view.ServiceSettingError
import io.github.npstash.gustav.voicecode.core.view.ServiceSettingsAction
import io.github.npstash.gustav.voicecode.core.view.ServiceSettingsState
import io.github.npstash.gustav.voicecode.core.view.SettingError
import io.github.npstash.gustav.voicecode.core.view.SettingValue
import io.github.npstash.gustav.voicecode.core.view.SettingsAction
import io.github.npstash.gustav.voicecode.core.view.SettingsState
import io.github.npstash.gustav.voicecode.theme.Design
import io.github.npstash.gustav.voicecode.theme.VoiceCodeTheme
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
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
                id = 4,
                kind = EntryKind.Typed,
                text = "run the tests",
                request = "r-1",
                delivery = EntryDelivery(stage = DeliveryStage.Failed, reason = "busy"),
            ),
        ),
        canSend = true,
    )

    private val commands = CommandsState(
        available = true,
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
            DeviceView(id = "b", name = "Car", kind = AudioDeviceKind.Bluetooth, selected = true),
            DeviceView(id = "s", name = "Speakerphone", kind = AudioDeviceKind.Speaker, selected = false),
        ),
    )

    private val settings = SettingsState(
        values = listOf(
            SettingValue(key = ConfigKey.ServiceUrl, value = "https://voice-code.example.org", source = ValueSource.Local, isSet = true),
            SettingValue(key = ConfigKey.Username, value = "tester", source = ValueSource.Local, isSet = true),
            SettingValue(key = ConfigKey.Password, value = "", source = ValueSource.Default, isSet = false),
            SettingValue(key = ConfigKey.LoginTimeoutS, value = "20", source = ValueSource.Local, isSet = true),
            SettingValue(key = ConfigKey.RejoinIntervalS, value = "5", source = ValueSource.Default, isSet = true),
        ),
        errors = listOf(
            SettingError(key = null, reason = "The local file cannot be read: config.json: open failed: EACCES (Permission denied)"),
            SettingError(key = ConfigKey.Password, reason = "A connect needs this value"),
            SettingError(key = ConfigKey.RejoinIntervalS, reason = "Must be from 1 to 300"),
        ),
        pendingConnect = true,
    )

    private val service = ServiceSettingsState(
        available = true,
        settings = listOf(
            UserSetting(
                name = "voice_pair_en",
                title = "Voices for English",
                kind = SettingKind.Choice,
                value = "en-2",
                default = "en-1",
                isDefault = false,
                values = listOf(SettingOption(value = "en-1", title = "Ryan"), SettingOption(value = "en-2", title = "Amy")),
            ),
            UserSetting(
                name = "guard_phrase",
                title = "Guard phrase",
                kind = SettingKind.Text,
                value = "^go",
                default = "^go",
                isDefault = true,
                values = emptyList(),
            ),
        ),
        error = ServiceSettingError(name = "guard_phrase", reason = "The phrase is not valid"),
        load = 1,
    )

    private fun show(view: AppView, conversation: ConversationState = connected, devices: DevicesState = this.devices, background: String = "flames") {
        rule.setContent {
            AppUi(
                navigation = NavigationState(view = view),
                conversation = conversation,
                commands = commands,
                devices = devices,
                settings = settings.copy(background = background),
                serviceSettings = ServiceSettingsState(),
                sound = { SoundLevel.Silence },
                onNavigation = { actions += it.toString() },
                onConversation = { actions += it.toString() },
                onCommands = { actions += it.toString() },
                onDevices = { actions += it.toString() },
                onSettings = { actions += it.toString() },
                onServiceSettings = { actions += it.toString() },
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
        for (text in listOf("Connected", "claude · working · Fix the tests · voice_code", "Reads the test files", "run the tests", "failed: busy")) {
            rule.onNodeWithText(text = text, substring = true).assertIsDisplayed()
        }
        rule.onNodeWithContentDescription(label = "Microphone").assert(matcher = hasStateDescription(value = "on"))
        rule.onNodeWithContentDescription(label = "Voice").assert(matcher = hasStateDescription(value = "on"))
        // The device in use and each other device of the list.
        rule.onNodeWithText(text = "Car").assert(matcher = hasStateDescription(value = "in use"))
        rule.onAllNodesWithText(text = "Automatic")[1].assertIsSelected()
        picture(name = "conversation")
        rule.onNodeWithContentDescription(label = "Connection").performClick()
        rule.onNodeWithText(text = "Speakerphone").performClick()
        rule.onNodeWithContentDescription(label = "Microphone").performClick()
        rule.onNodeWithContentDescription(label = "Voice").performClick()
        rule.onNodeWithText(text = "Type a command").performTextInput(text = "a typed command")
        rule.onNodeWithContentDescription(label = "Send").performClick()
        rule.onNodeWithText(text = "Commands").performClick()
        assertEquals(
            expected = listOf(
                ConversationAction.Disconnect.toString(),
                DevicesAction.Select(deviceId = "s").toString(),
                ConversationAction.SetMic(on = false).toString(),
                ConversationAction.SetVoice(on = false).toString(),
                ConversationAction.SendTyped(text = "a typed command").toString(),
                NavigationAction.Open(view = AppView.Commands).toString(),
            ),
            actual = actions,
        )
    }

    private fun left(text: String): Dp = rule.onNodeWithText(text = text, substring = true).getUnclippedBoundsInRoot().left

    private fun boundsOf(description: String): DpRect = rule.onNodeWithContentDescription(label = description).getUnclippedBoundsInRoot()

    @Test
    @Config(qualifiers = "w832dp-h384dp-land-xxhdpi")
    fun inLandscapeTheViewsTheConversationTheDevicesAndTheButtonsGoFromLeftToRight() {
        show(view = AppView.Conversation)
        for (text in listOf("claude · working", "Reads the test files", "run the tests", "Type a command")) {
            rule.onNodeWithText(text = text, substring = true).assertIsDisplayed()
        }
        rule.onNodeWithText(text = "Car").assertIsDisplayed()
        val views: Dp = left(text = "Settings")
        val status: Dp = left(text = "claude · working")
        val lists: Dp = left(text = "Output")
        val buttons: Dp = boundsOf(description = "Connection").left
        assertTrue(views < status && status < lists && lists < buttons, "$views, $status, $lists, $buttons")
        // The buttons are one below the other, and the input list is above the output list.
        assertEquals(expected = buttons, actual = boundsOf(description = "Voice").left)
        assertTrue(boundsOf(description = "Connection").top < boundsOf(description = "Microphone").top)
        assertTrue(boundsOf(description = "Microphone").top < boundsOf(description = "Voice").top)
        assertTrue(rule.onNodeWithText(text = "Input").getUnclippedBoundsInRoot().top < rule.onNodeWithText(text = "Output").getUnclippedBoundsInRoot().top)
        picture(name = "conversation_landscape")
        rule.onNodeWithText(text = "Commands").performClick()
        assertEquals(expected = listOf(NavigationAction.Open(view = AppView.Commands).toString()), actual = actions)
    }

    @Test
    @Config(qualifiers = "w832dp-h384dp-land-xxhdpi")
    fun inLandscapeTheOtherViewsHaveTheBarOfTheViewsAtTheLeft() {
        show(view = AppView.Commands)
        assertTrue(left(text = "Settings") < left(text = "Current agent: claude"))
        picture(name = "commands_landscape")
    }

    @Test
    @Config(qualifiers = "w800dp-h480dp-land-mdpi")
    fun theConversationAloneHasNoBarOfTheViewsAndSendsItsActions() {
        rule.setContent {
            ConversationUi(
                conversation = connected,
                devices = devices,
                settings = settings.copy(background = "flames"),
                sound = { SoundLevel.Silence },
                onConversation = { actions += it.toString() },
                onDevices = { actions += it.toString() },
            )
        }
        for (text in listOf("claude · working", "Reads the test files", "run the tests", "Type a command")) {
            rule.onNodeWithText(text = text, substring = true).assertIsDisplayed()
        }
        for (text in listOf("Conversation", "Commands", "Settings")) {
            rule.onAllNodesWithText(text = text).assertCountEquals(expectedSize = 0)
        }
        // The landscape layout: the device lists are between the conversation and the buttons.
        assertTrue(left(text = "claude · working") < left(text = "Output"))
        assertTrue(left(text = "Output") < boundsOf(description = "Connection").left)
        picture(name = "conversation_alone_landscape")
        rule.onNodeWithContentDescription(label = "Connection").performClick()
        rule.onNodeWithText(text = "Speakerphone").performClick()
        assertEquals(
            expected = listOf(ConversationAction.Disconnect.toString(), DevicesAction.Select(deviceId = "s").toString()),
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
            ),
        )
        rule.onNodeWithText(text = "Reconnecting").assertIsDisplayed()
        rule.onNodeWithText(text = "The service is not available: HTTP 502").assertIsDisplayed()
        rule.onNodeWithContentDescription(label = "Send").assertIsNotEnabled()
        picture(name = "conversation_reconnecting")
        rule.onNodeWithContentDescription(label = "Connection").performClick()
        assertEquals(expected = listOf(ConversationAction.Disconnect.toString()), actual = actions)
    }

    @Test
    fun theButtonsShowTheSettingAndTheFact() {
        show(
            view = AppView.Conversation,
            conversation = connected.copy(voiceOn = false, conversationState = ConversationPhase.Listening),
            devices = devices.copy(available = false, devices = devices.devices.map { it.copy(selected = false) }),
        )
        // The microphone keeps its setting while the voice is off. The state line does not say Listening.
        rule.onNodeWithContentDescription(label = "Microphone").assert(matcher = hasStateDescription(value = "on, not active"))
        rule.onNodeWithContentDescription(label = "Voice").assert(matcher = hasStateDescription(value = "off"))
        rule.onNodeWithText(text = "Listening", substring = true).assertDoesNotExist()
        rule.onNodeWithText(text = "Car").assertIsNotEnabled()
        picture(name = "conversation_voice_off")
        rule.onNodeWithContentDescription(label = "Microphone").performClick()
        rule.onNodeWithContentDescription(label = "Voice").performClick()
        assertEquals(
            expected = listOf(ConversationAction.SetMic(on = false).toString(), ConversationAction.SetVoice(on = true).toString()),
            actual = actions,
        )
    }

    @Test
    fun theVoiceCannotGoOnDuringACall() {
        show(view = AppView.Conversation, conversation = connected.copy(micOn = false, voiceOn = false, callActive = true))
        rule.onNodeWithContentDescription(label = "Microphone").assertIsEnabled()
        rule.onNodeWithContentDescription(label = "Voice").assertIsNotEnabled()
        picture(name = "conversation_call")
    }

    @Test
    fun withoutAConnectionTheButtonsAreDisabled() {
        show(view = AppView.Conversation, conversation = ConversationState(), devices = DevicesState())
        rule.onNodeWithContentDescription(label = "Microphone").assertIsNotEnabled()
        rule.onNodeWithContentDescription(label = "Voice").assertIsNotEnabled()
        rule.onAllNodesWithText(text = "Automatic")[1].assertIsNotEnabled()
        picture(name = "conversation_disconnected")
    }

    @Test
    fun theListScrollsToTheDeviceInUseAndMarksTheDeviceWithoutAVoiceLink() {
        fun bluetooth(id: String, waiting: Boolean = false) =
            DeviceView(id = id, name = "Device $id", kind = AudioDeviceKind.Bluetooth, selected = false, waiting = waiting)
        val speaker = DeviceView(id = "s", name = "Speakerphone", kind = AudioDeviceKind.Speaker, selected = true)
        show(
            view = AppView.Conversation,
            devices = DevicesState(
                available = true,
                devices = listOf(bluetooth(id = "1"), bluetooth(id = "2"), bluetooth(id = "3", waiting = true), speaker),
                selectedByUser = "3",
            ),
        )
        rule.waitForIdle()
        // Three items are visible: the last ones, with the device in use.
        rule.onNodeWithText(text = "Speakerphone").assertIsDisplayed()
        rule.onNodeWithText(text = "no voice link").assertIsDisplayed()
        rule.onAllNodesWithText(text = "Automatic").assertCountEquals(expectedSize = 1)
        picture(name = "conversation_devices")
        rule.onNodeWithText(text = "Device 3").performClick()
        assertEquals(expected = listOf(DevicesAction.Select(deviceId = "3").toString()), actual = actions)
    }

    @Test
    fun aTextOfTheAgentHasTheIconsCopyAndReplay() {
        val entries = listOf(
            ConversationEntry(id = 1, kind = EntryKind.Spoken, text = "Mine"),
            ConversationEntry(id = 2, kind = EntryKind.Reply, text = "The reply"),
            ConversationEntry(id = 3, kind = EntryKind.Notice, text = "The notice"),
        )
        show(
            view = AppView.Conversation,
            conversation = connected.copy(
                entries = entries,
                replay = 2,
                replayFailure = ReplayFailure(entryId = 3, message = "unknown entry"),
            ),
        )
        rule.onAllNodesWithContentDescription(label = "Copy").assertCountEquals(expectedSize = 2)
        rule.onNodeWithText(text = "No replay: unknown entry").assertIsDisplayed()
        picture(name = "conversation_replay")
        rule.onNodeWithContentDescription(label = "Stop the replay").performClick()
        rule.onNodeWithContentDescription(label = "Replay").performClick()
        assertEquals(
            expected = listOf(ConversationAction.Replay(entryId = 2).toString(), ConversationAction.Replay(entryId = 3).toString()),
            actual = actions,
        )
        rule.onAllNodesWithContentDescription(label = "Copy")[0].performClick()
        rule.waitForIdle()
        val clipboard = ApplicationProvider.getApplicationContext<Context>().getSystemService(ClipboardManager::class.java)
        assertEquals(expected = "The reply", actual = clipboard.primaryClip?.getItemAt(0)?.text?.toString())
    }

    @Test
    fun withTheVoiceOffTheReplayIsDisabledAndTheCopyIsNot() {
        show(
            view = AppView.Conversation,
            conversation = connected.copy(
                voiceOn = false,
                entries = listOf(ConversationEntry(id = 2, kind = EntryKind.Reply, text = "The reply")),
            ),
        )
        rule.onNodeWithContentDescription(label = "Replay").assertIsNotEnabled()
        rule.onNodeWithContentDescription(label = "Copy").assertIsEnabled()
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
    fun aHeadsetInUseTakesTheChoiceOfTheMicrophoneAway() {
        show(view = AppView.Conversation)
        rule.onNodeWithText(text = "with Car").assertIsDisplayed()
        rule.onNodeWithText(text = "Phone microphone").assertIsNotEnabled()
    }

    @Test
    fun withTheSpeakerTheUserSelectsTheMicrophone() {
        val speaker = DeviceView(id = "s", name = "Speakerphone", kind = AudioDeviceKind.Speaker, selected = true)
        show(view = AppView.Conversation, devices = DevicesState(available = true, devices = listOf(speaker)))
        rule.onNodeWithText(text = "Phone microphone").performClick()
        assertEquals(expected = listOf(DevicesAction.SelectInput(input = AudioInput.Phone).toString()), actual = actions)
    }

    @Test
    fun settingsSwitchADeviceOffAndASwipeRemovesADeviceThatIsNotConnected() {
        fun known(id: String, name: String, kind: AudioDeviceKind, connected: Boolean) =
            DeviceSetting(id = id, name = name, kind = kind, enabled = true, connected = connected)
        show(
            view = AppView.Settings,
            devices = devices.copy(
                known = listOf(
                    known(id = "b", name = "Car", kind = AudioDeviceKind.Bluetooth, connected = false),
                    known(id = "h", name = "Headset", kind = AudioDeviceKind.Bluetooth, connected = true),
                    known(id = "s", name = "Speakerphone", kind = AudioDeviceKind.Speaker, connected = true),
                ),
            ),
        )
        rule.onNodeWithContentDescription(label = "Use Speakerphone").performScrollTo().assertIsNotEnabled()
        picture(name = "settings_devices")
        rule.onNodeWithContentDescription(label = "Use Headset").performScrollTo().performClick()
        rule.onNodeWithText(text = "Headset").performTouchInput { swipeLeft(startX = 0f, endX = -2_000f) }
        rule.onNodeWithText(text = "Car").performScrollTo().performTouchInput { swipeRight(startX = 0f, endX = 2_000f) }
        rule.waitForIdle()
        assertEquals(
            expected = listOf(
                DevicesAction.SetEnabled(deviceId = "h", enabled = false).toString(),
                DevicesAction.Remove(deviceId = "b").toString(),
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
        rule.onNodeWithText(text = "Login timeout (s)").assertExists()
        rule.onNodeWithText(text = "Must be from 1 to 300").assertExists()
        rule.onNodeWithText(text = "The local file cannot be read: config.json: open failed: EACCES (Permission denied)").assertExists()
        assertEquals(expected = emptyList<String>(), actual = actions)
    }

    @Test
    fun theSettingsOfTheServiceShowTheirTitlesAndSendAChange() {
        val sent: MutableList<ServiceSettingsAction> = mutableListOf()
        rule.setContent {
            VoiceCodeTheme {
                Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                    ServiceSettings(state = service, onAction = { sent += it })
                }
            }
        }
        rule.waitForIdle()
        rule.onNodeWithText(text = "Amy").assertIsDisplayed()
        rule.onNodeWithText(text = "The phrase is not valid").assertIsDisplayed()
        picture(name = "settings_service")
        rule.onAllNodesWithText(text = "Reset")[1].assertIsNotEnabled()
        rule.onAllNodesWithText(text = "Reset")[0].performClick()
        rule.onAllNodesWithText(text = "Change")[0].performClick()
        rule.onNodeWithText(text = "Ryan").performClick()
        rule.onNodeWithText(text = "Set").performClick()
        rule.onNodeWithText(text = "Change password").assertExists()
        assertEquals(
            expected = listOf(
                ServiceSettingsAction.Refresh,
                ServiceSettingsAction.Set(name = "voice_pair_en", value = null),
                ServiceSettingsAction.Set(name = "voice_pair_en", value = "en-1"),
            ),
            actual = sent,
        )
    }

    /** The fields have no dialog here: a dialog with a text field is never idle in the Android runtime of the test. */
    @Test
    fun theFieldsOfTheNewPasswordHideTheirTextsAndGiveAChange() {
        var change: ServiceSettingsAction.ChangePassword by mutableStateOf(
            ServiceSettingsAction.ChangePassword(current = "", new = "", repeated = ""),
        )
        rule.setContent { VoiceCodeTheme { PasswordFields(change = change, onChange = { change = it }) } }
        for ((label, text) in listOf("Current password" to "example-old", "New password" to "example-new", "New password again" to "example-again")) {
            assertFalse(actual = isComplete(change = change))
            rule.onNodeWithText(text = label).performTextInput(text = text)
            rule.waitForIdle()
            val shown: String = rule.onNodeWithText(text = label).fetchSemanticsNode().config[SemanticsProperties.EditableText].text
            assertEquals(expected = "•".repeat(n = text.length), actual = shown)
        }
        assertTrue(actual = isComplete(change = change))
        assertEquals(
            expected = ServiceSettingsAction.ChangePassword(current = "example-old", new = "example-new", repeated = "example-again"),
            actual = change,
        )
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
            // A moving background gives two entries different colours.
            background = "plain",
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
    fun conversationWithoutTimedTriesSaysThatTheAppWaits() {
        show(
            view = AppView.Conversation,
            conversation = ConversationState(
                connection = ConnectionState.Reconnecting,
                connectionMessage = "No connection. The app waits for the network.",
            ),
        )
        rule.onNodeWithText(text = "No connection. The app waits for the network.").assertIsDisplayed()
    }

    @Test
    fun aNewStatusLineDoesNotMoveTheOtherParts() {
        val state: MutableState<ConversationState> = mutableStateOf(value = connected.copy(status = null))
        rule.setContent {
            AppUi(
                navigation = NavigationState(view = AppView.Conversation),
                conversation = state.value,
                commands = commands,
                devices = devices,
                settings = settings,
                serviceSettings = ServiceSettingsState(),
                sound = { SoundLevel.Silence },
                onNavigation = { actions += it.toString() },
                onConversation = { actions += it.toString() },
                onCommands = { actions += it.toString() },
                onDevices = { actions += it.toString() },
                onSettings = { actions += it.toString() },
                onServiceSettings = { actions += it.toString() },
            )
        }
        val top: () -> Dp = { rule.onNodeWithContentDescription(label = "Microphone").getUnclippedBoundsInRoot().top }
        val before: Dp = top()
        state.value = connected.copy(
            connection = ConnectionState.Reconnecting,
            connectionMessage = "No connection. The app waits for the network. A long reason takes more than one line.",
        )
        rule.waitForIdle()
        rule.onNodeWithText(text = "Reads the test files").assertIsDisplayed()
        rule.onNodeWithText(text = "A long reason", substring = true).assertIsDisplayed()
        assertEquals(expected = before, actual = top())
    }

    /** A density with the font scale of Android, also its non-linear scale from Android 14. */
    private fun scaledDensity(fontScale: Float): Density {
        val context: Context = ApplicationProvider.getApplicationContext()
        val configuration: Configuration = Configuration(context.resources.configuration)
        configuration.fontScale = fontScale
        return Density(context = context.createConfigurationContext(configuration))
    }

    /** Draws the view Conversation with three status lines and a long error, and checks the heights of the status area. */
    private fun checkStatusArea(fontScale: Float) {
        val density: Density = scaledDensity(fontScale = fontScale)
        val error: String = "No connection. The app waits for the network. A long reason takes more than one line."
        rule.setContent {
            CompositionLocalProvider(LocalDensity provides density) {
                AppUi(
                    navigation = NavigationState(view = AppView.Conversation),
                    conversation = connected.copy(
                        connection = ConnectionState.Reconnecting,
                        connectionMessage = error,
                    ),
                    commands = commands,
                    devices = devices,
                    settings = settings,
                    serviceSettings = ServiceSettingsState(),
                    sound = { SoundLevel.Silence },
                    onNavigation = { actions += it.toString() },
                    onConversation = { actions += it.toString() },
                    onCommands = { actions += it.toString() },
                    onDevices = { actions += it.toString() },
                    onSettings = { actions += it.toString() },
                    onServiceSettings = { actions += it.toString() },
                )
            }
        }
        val line: Dp = with(density) { STATUS_LINE_HEIGHT.toDp() }
        val tolerance: Dp = 1.dp
        val errorBounds: DpRect = rule.onNodeWithText(text = error).getUnclippedBoundsInRoot()
        // The status area starts at the line of the agent and ends one gap above the row of the buttons.
        val areaTop: Dp = rule.onNodeWithText(text = "claude · ", substring = true).getUnclippedBoundsInRoot().top
        val areaBottom: Dp = rule.onNodeWithContentDescription(label = "Connection").getUnclippedBoundsInRoot().top - Design.Screen.gap
        // The latest action is one line that cannot grow.
        val oneLine: DpRect = rule.onNodeWithText(text = "Reads the test files").getUnclippedBoundsInRoot()
        val errorHeight: Dp = errorBounds.bottom - errorBounds.top
        assertTrue(
            actual = (errorHeight - (oneLine.bottom - oneLine.top)).value in -tolerance.value..tolerance.value &&
                errorHeight <= line + tolerance,
            message = "the error has the height $errorHeight, the line of the latest action has ${oneLine.bottom - oneLine.top}",
        )
        assertTrue(
            actual = (areaBottom - areaTop - line * STATUS_LINES).value in -tolerance.value..tolerance.value,
            message = "the status area has the height ${areaBottom - areaTop}, three lines have ${line * STATUS_LINES}",
        )
        assertTrue(
            actual = errorBounds.bottom <= areaBottom + tolerance,
            message = "the error ends at ${errorBounds.bottom}, the status area at $areaBottom",
        )
    }

    @Test
    fun aLongErrorStaysOneLineAndTheStatusAreaHasThreeLines() {
        checkStatusArea(fontScale = 1f)
    }

    @Test
    fun theStatusAreaHasThreeLinesAlsoAtALargeFontScale() {
        checkStatusArea(fontScale = 2f)
    }

    private fun commandField(): SemanticsNodeInteraction = rule.onNode(matcher = hasSetTextAction())

    private fun commandText(): String = commandField().fetchSemanticsNode().config[SemanticsProperties.EditableText].text

    private fun commandSelection(): TextRange = commandField().fetchSemanticsNode().config[SemanticsProperties.TextSelectionRange]

    /** Presses [key], with Shift if [shift], as a hardware keyboard does. */
    @OptIn(ExperimentalTestApi::class)
    private fun press(key: Key, shift: Boolean = false) {
        rule.onRoot().performKeyInput {
            if (shift) {
                withKeyDown(key = Key.ShiftLeft) { pressKey(key = key) }
            } else {
                pressKey(key = key)
            }
        }
        rule.waitForIdle()
    }

    @Test
    fun aReplyAndANoticeShowMarkdownAndCopyGivesTheTextWithoutTheMarks() {
        val reply = "Use **bold** and `code`.\n\n- one\n- two\n\nSee [the docs](https://example.org)."
        show(
            view = AppView.Conversation,
            conversation = connected.copy(
                entries = listOf(
                    ConversationEntry(id = 1, kind = EntryKind.Typed, text = "keep **these** marks"),
                    ConversationEntry(id = 3, kind = EntryKind.Notice, text = "A *notice*"),
                    ConversationEntry(id = 2, kind = EntryKind.Reply, text = reply),
                ),
            ),
        )
        rule.waitForIdle()
        val tree: String = rule.onRoot(useUnmergedTree = true).printToString()
        // The renderer puts a space at each side of inline code for its background: the test looks for the parts.
        for (text in listOf("keep **these** marks", "A notice", "Use bold and ", " code ", "two", "See the docs.")) {
            assertTrue(
                actual = rule.onAllNodesWithText(text = text, substring = true).fetchSemanticsNodes().isNotEmpty(),
                message = "no text \"$text\" in the view:\n$tree",
            )
        }
        rule.onAllNodesWithText(text = "**bold**", substring = true).assertCountEquals(expectedSize = 0)
        picture(name = "conversation_markdown")
        // The notice and the reply have the icon Copy; the reply is the second one.
        rule.onAllNodesWithContentDescription(label = "Copy")[1].performClick()
        rule.waitForIdle()
        val clipboard = ApplicationProvider.getApplicationContext<Context>().getSystemService(ClipboardManager::class.java)
        assertEquals(expected = "Use bold and code.\n\n• one\n• two\n\nSee the docs.", actual = clipboard.primaryClip?.getItemAt(0)?.text?.toString())
    }

    @Test
    fun aKeyOfAHardwareKeyboardGoesIntoTheCommandFieldAndEnterSendsTheText() {
        show(view = AppView.Conversation)
        commandField().assertIsNotFocused()
        press(key = Key.A)
        commandField().assertIsFocused()
        press(key = Key.B)
        assertEquals(expected = "ab", actual = commandText())
        press(key = Key.Enter, shift = true)
        press(key = Key.C)
        assertEquals(expected = "ab\nc", actual = commandText())
        press(key = Key.Enter)
        assertEquals(expected = listOf(ConversationAction.SendTyped(text = "ab\nc").toString()), actual = actions)
        assertEquals(expected = "", actual = commandText())
    }

    @Test
    fun withoutAConnectionEnterKeepsTheText() {
        show(view = AppView.Conversation, conversation = connected.copy(canSend = false))
        press(key = Key.A)
        press(key = Key.Enter)
        assertEquals(expected = "a", actual = commandText())
        assertEquals(expected = emptyList<String>(), actual = actions)
    }

    @Test
    fun inTheCommandFieldTheArrowsMoveTheCursorAndEscLeavesTheField() {
        show(view = AppView.Conversation)
        press(key = Key.X)
        press(key = Key.Y)
        press(key = Key.DirectionLeft)
        assertEquals(expected = TextRange(index = 1), actual = commandSelection())
        // The first line is also the last one: up goes to the start, down to the end.
        press(key = Key.DirectionUp)
        assertEquals(expected = TextRange(index = 0), actual = commandSelection())
        press(key = Key.DirectionDown)
        assertEquals(expected = TextRange(index = 2), actual = commandSelection())
        press(key = Key.DirectionLeft, shift = true)
        assertEquals(expected = TextRange(start = 2, end = 1), actual = commandSelection())
        commandField().assertIsFocused()
        press(key = Key.DirectionRight)
        press(key = Key.Escape)
        commandField().assertIsNotFocused()
        press(key = Key.Z)
        commandField().assertIsFocused()
        assertEquals(expected = "xyz", actual = commandText())
    }

    @Test
    fun settingsSendTheChoiceOfTheDialogAndTheReset() {
        val sent: MutableList<SettingsAction> = mutableListOf()
        rule.setContent {
            AppUi(
                navigation = NavigationState(view = AppView.Settings),
                conversation = connected,
                commands = commands,
                devices = devices,
                settings = settings.copy(
                    values = settings.values +
                        SettingValue(key = ConfigKey.Background, value = "flames", source = ValueSource.Default, isSet = true),
                ),
                serviceSettings = ServiceSettingsState(),
                sound = { SoundLevel.Silence },
                onNavigation = {},
                onConversation = {},
                onCommands = {},
                onDevices = {},
                onSettings = { sent += it },
                onServiceSettings = { actions += it.toString() },
            )
        }
        // The cards have the order of the values: the login timeout is the fourth one, the background the sixth one.
        // A key with fixed values has a list in place of the field.
        val choices: SemanticsMatcher = isSelectable() and hasAnyAncestor(matcher = isDialog())
        rule.onAllNodesWithText(text = "Change")[5].performScrollTo().performClick()
        rule.onNode(hasSetTextAction()).assertDoesNotExist()
        rule.onAllNodes(matcher = choices).assertCountEquals(expectedSize = 2)
        // Cancel sends nothing.
        rule.onAllNodes(matcher = choices)[1].performClick()
        rule.onNodeWithText(text = "Cancel").performClick()
        rule.onNodeWithText(text = "Set").assertDoesNotExist()
        rule.onAllNodesWithText(text = "Change")[5].performScrollTo().performClick()
        rule.onAllNodes(matcher = choices)[1].performClick()
        rule.onNodeWithText(text = "Set").performClick()
        rule.onNodeWithText(text = "Set").assertDoesNotExist()
        // Only a local value can be reset.
        rule.onAllNodesWithText(text = "Reset")[4].performScrollTo().assertIsNotEnabled()
        rule.onAllNodesWithText(text = "Reset")[3].performScrollTo().performClick()
        rule.waitForIdle()
        assertEquals(
            expected = listOf(
                SettingsAction.Set(key = ConfigKey.Background, value = "plain"),
                SettingsAction.Reset(key = ConfigKey.LoginTimeoutS),
            ),
            actual = sent,
        )
    }

    @Test
    fun theStatusLineShowsThePhaseOfTheConversation() {
        show(
            view = AppView.Conversation,
            conversation = connected.copy(conversationState = ConversationPhase.Listening, agentState = AgentState.Idle),
        )
        rule.onNodeWithText(text = "claude · idle · Listening · Fix the tests · voice_code", substring = true).assertIsDisplayed()
    }
}
