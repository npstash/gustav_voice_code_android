package io.github.npstash.gustav.voicecode.ui

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.RuntimeShader
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasStateDescription
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpRect
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.toSize
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.github.takahirom.roborazzi.captureRoboImage
import io.github.npstash.gustav.voicecode.core.config.ConfigKey
import io.github.npstash.gustav.voicecode.core.config.ValueSource
import io.github.npstash.gustav.voicecode.core.model.AgentChat
import io.github.npstash.gustav.voicecode.core.model.AgentState
import io.github.npstash.gustav.voicecode.core.model.ConnectionState
import io.github.npstash.gustav.voicecode.core.model.ConversationPhase
import io.github.npstash.gustav.voicecode.core.model.EntryKind
import io.github.npstash.gustav.voicecode.core.ports.AudioDeviceKind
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
import io.github.npstash.gustav.voicecode.core.view.DeviceView
import io.github.npstash.gustav.voicecode.core.view.DevicesState
import io.github.npstash.gustav.voicecode.core.view.NavigationAction
import io.github.npstash.gustav.voicecode.core.view.NavigationState
import io.github.npstash.gustav.voicecode.core.view.ServiceSettingsState
import io.github.npstash.gustav.voicecode.core.view.SettingValue
import io.github.npstash.gustav.voicecode.core.view.SettingsAction
import io.github.npstash.gustav.voicecode.core.view.SettingsState
import io.github.npstash.gustav.voicecode.theme.Design
import java.io.File
import kotlin.time.Duration
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import org.junit.Rule
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Draws the portrait, the landscape and the car layout with their buttons and popups, and checks the actions that they send. */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w384dp-h800dp-xxhdpi")
class ConversationLayoutTest {
    @get:Rule
    val rule = createComposeRule()

    private val pictures = File(System.getProperty("test.output.dir"), "views")
    private val actions: MutableList<String> = mutableListOf()

    private val connected = ConversationState(
        connection = ConnectionState.Connected,
        conversationState = ConversationPhase.Listening,
        agent = "claude",
        agentState = AgentState.Idle,
        agentChat = AgentChat(id = "c1", title = "Fix the tests", workspace = "voice_code_workspace"),
        status = "Read the file Theme.kt",
        entries = listOf(
            ConversationEntry(id = 1, kind = EntryKind.Spoken, text = "Which tests fail?", time = "2026-12-14T20:15:30.123Z"),
            ConversationEntry(id = 2, kind = EntryKind.Reply, text = "Two tests of the view **Conversation** fail.", time = "2026-12-14T20:15:40.123Z"),
            ConversationEntry(id = 3, kind = EntryKind.Notice, text = "The agent claude started", time = "2026-12-14T20:16:30.123Z"),
            ConversationEntry(id = 4, kind = EntryKind.Typed, text = "Correct them", time = "2026-12-14T20:17:30.123Z"),
            ConversationEntry(id = 5, kind = EntryKind.Reply, text = "The tests are correct now. All of them pass.", time = "2026-12-14T20:18:30.123Z"),
        ),
        canSend = true,
    )

    private val devices = DevicesState(
        available = true,
        devices = listOf(
            DeviceView(id = "b", name = "Car", kind = AudioDeviceKind.Bluetooth, selected = false),
            DeviceView(id = "s", name = "Speakerphone", kind = AudioDeviceKind.Speaker, selected = true),
        ),
    )

    private val catalog = CommandsState(available = true, commands = listOf(CommandView(id = "chats", number = 11, title = "Chats")))

    private fun workspaces(vararg labels: String): CommandsState = catalog.copy(
        output = CommandOutputView(
            command = "new_chat_in",
            lines = emptyList(),
            choices = labels.mapIndexed { index: Int, label: String ->
                ChoiceView(number = index, label = label, current = null, needsValue = label == "New workspace")
            },
        ),
    )

    private fun chats(vararg labels: String, line: String? = null): CommandsState = catalog.copy(
        output = CommandOutputView(
            command = "chats",
            lines = listOfNotNull(line),
            choices = labels.mapIndexed { index: Int, label: String -> ChoiceView(number = index, label = label, current = null, needsValue = false) },
        ),
    )

    private val listed: CommandsState = chats(
        "Back",
        "Fix the tests (current): workspace voice_code_workspace, last change 2026-12-14 20:18 UTC",
        "Plan the release: workspace deployment, last change 2026-12-13 10:00 UTC",
    )

    private fun show(
        conversation: MutableState<ConversationState> = mutableStateOf(connected),
        commands: MutableState<CommandsState> = mutableStateOf(listed),
        guard: String = "off",
        view: AppView = AppView.Conversation,
        connection: List<SettingValue> = emptyList(),
    ) {
        rule.setContent {
            AppUi(
                navigation = NavigationState(view = view),
                conversation = conversation.value,
                commands = commands.value,
                devices = devices,
                settings = SettingsState(
                    values = connection + listOf(SettingValue(key = ConfigKey.GuardEnabled, value = guard, source = ValueSource.Default, isSet = true)),
                ),
                serviceSettings = ServiceSettingsState(),
                sound = { SoundLevel.Silence },
                elapsed = { Duration.ZERO },
                onNavigation = { actions += it.toString() },
                onConversation = { actions += it.toString() },
                onCommands = { actions += it.toString() },
                onDevices = { actions += it.toString() },
                onSettings = { actions += it.toString() },
                onServiceSettings = { actions += it.toString() },
            )
        }
    }

    /** The view on the screen of a car. */
    @Composable
    private fun CarContent(commands: CommandsState, guard: String = "off", conversation: ConversationState = connected) {
        CarUi(
            conversation = conversation,
            commands = commands,
            devices = devices,
            settings = SettingsState(values = listOf(SettingValue(key = ConfigKey.GuardEnabled, value = guard, source = ValueSource.Default, isSet = true))),
            sound = { SoundLevel.Silence },
            elapsed = { Duration.ZERO },
            onConversation = { actions += it.toString() },
            onCommands = { actions += it.toString() },
            onDevices = { actions += it.toString() },
            onSettings = { actions += it.toString() },
        )
    }

    private fun boundsOf(description: String): DpRect = rule.onNodeWithContentDescription(label = description).getUnclippedBoundsInRoot()

    private fun picture(name: String) {
        pictures.mkdirs()
        rule.onRoot().captureRoboImage(file = File(pictures, "$name.png"))
    }

    private fun click(description: String) {
        rule.onNodeWithContentDescription(label = description).performClick()
    }

    @Test
    fun theBarHasTheButtonsInTheirOrder() {
        show()
        val places: List<Dp> = listOf("Connection", "Microphone", "Voice", "Audio devices", "Guard", "Chats", "Menu")
            .map { rule.onNodeWithContentDescription(label = it).assertIsDisplayed().getUnclippedBoundsInRoot().left }
        assertEquals(expected = places.sorted(), actual = places)
        assertEquals(expected = 7, actual = places.distinct().size)
        rule.onAllNodesWithText(text = "Conversation").assertCountEquals(expectedSize = 0)
        rule.onAllNodesWithText(text = "Output").assertCountEquals(expectedSize = 0)
        // The names of the devices are in the status above the conversation.
        rule.onNodeWithText(text = "Connected · Phone mic · Speakerphone").assertIsDisplayed()
        rule.onNodeWithText(text = "claude · model unknown · effort unknown · context unknown").assertIsDisplayed()
        picture(name = "portrait")
    }

    @Test
    fun theStatusOfTheWorkIsBelowTheConversation() {
        show(conversation = mutableStateOf(connected.copy(notice = "Voice off: no reply for 15 min", voiceOn = false)))
        val session: Dp = rule.onNodeWithText(text = "Fix the tests · voice_code_workspace").getUnclippedBoundsInRoot().top
        val entry: Dp = rule.onNodeWithText(text = "Correct them").getUnclippedBoundsInRoot().bottom
        val work: Dp = rule.onNodeWithText(text = "idle", substring = true).getUnclippedBoundsInRoot().top
        val problem: Dp = rule.onNodeWithText(text = "Voice off: no reply for 15 min").getUnclippedBoundsInRoot().top
        assertTrue(session < entry && entry < work && work < problem, "$session, $entry, $work, $problem")
        rule.onNodeWithContentDescription(label = "Microphone").assert(matcher = hasStateDescription(value = "on, not active"))
        picture(name = "portrait_voice_off")
    }

    @Test
    fun aNewErrorKeepsTheNewestEntryVisible() {
        val many: List<ConversationEntry> = (1L..20L).map { ConversationEntry(id = it, kind = EntryKind.Reply, text = "Entry $it") }
        val conversation: MutableState<ConversationState> = mutableStateOf(connected.copy(entries = many))
        show(conversation = conversation)
        val copies = rule.onAllNodesWithContentDescription(label = "Copy")
        fun lowest(): Dp = copies.fetchSemanticsNodes().indices.maxOf { copies[it].getUnclippedBoundsInRoot().bottom }
        val before: Dp = lowest()
        conversation.value = conversation.value.copy(notice = "Voice off: no reply for 15 min")
        rule.waitForIdle()
        rule.onNodeWithText(text = "Entry 20").assertIsDisplayed()
        val work: Dp = rule.onNodeWithText(text = "idle", substring = true).getUnclippedBoundsInRoot().top
        assertTrue(lowest() < before && lowest() <= work, "${lowest()}, $before, $work")
        picture(name = "portrait_long_list")
    }

    @Test
    fun withoutAConnectionTheErrorIsBelowTheConversation() {
        show(
            conversation = mutableStateOf(
                ConversationState(
                    connection = ConnectionState.Reconnecting,
                    connectionMessage = "No connection. The app waits for the network.",
                ),
            ),
            commands = mutableStateOf(CommandsState()),
        )
        rule.onNodeWithText(text = "Reconnecting · ", substring = true).assertIsDisplayed()
        rule.onNodeWithText(text = "No connection. The app waits for the network.").assertIsDisplayed()
        picture(name = "portrait_reconnecting")
    }

    @Test
    fun theDeviceListsOpenAndCloseAsAPopup() {
        show()
        click(description = "Audio devices")
        rule.onNodeWithText(text = "Input").assertIsDisplayed()
        picture(name = "portrait_devices")
        rule.onNodeWithText(text = "Car").performClick()
        rule.onNodeWithText(text = "Output").assertIsDisplayed()
        click(description = "Audio devices")
        rule.onAllNodesWithText(text = "Output").assertCountEquals(expectedSize = 0)
        assertEquals(expected = listOf("Select(deviceId=b)"), actual = actions)
    }

    @Test
    fun aPopupHidesTheContentButNotTheBackground() {
        rule.setContent {
            val holes: PopupHoles = remember { PopupHoles() }
            Box(modifier = Modifier.fillMaxSize().background(color = Color.Blue), contentAlignment = Alignment.Center) {
                Box(modifier = Modifier.fillMaxSize().withHoles(holes = holes).background(color = Color.Red))
                Box(modifier = Modifier.size(size = 100.dp).popupPart(holes = holes, look = Design.Popup.look))
            }
        }
        picture(name = "popup_hole")
        val image: Bitmap = BitmapFactory.decodeFile(File(pictures, "popup_hole.png").path)
        val middle = Color(image.getPixel(image.width / 2, image.height / 2))
        assertTrue(middle.blue > 0.6f && middle.red < 0.3f, "$middle")
        assertEquals(expected = Color.Red, actual = Color(image.getPixel(5, 5)))
    }

    @Test
    fun theProgramOfTheGlowCompiles() {
        // A failure here shows the message of the compiler.
        RuntimeShader(GLOW_SHADER_SOURCE)
    }

    @Test
    fun theChatListOpensAndClosesAfterTheChangeOfTheChat() {
        val commands: MutableState<CommandsState> = mutableStateOf(listed)
        show(commands = commands)
        click(description = "Chats")
        picture(name = "portrait_chats")
        rule.onNodeWithText(text = "Plan the release", substring = true).performClick()
        // The service refuses the change: the list stays with the reason.
        commands.value = chats("Back", "Plan the release: workspace deployment", line = "Another conversation or client uses this agent chat.")
        rule.onNodeWithText(text = "Another conversation or client uses this agent chat.").assertIsDisplayed()
        rule.onNodeWithText(text = "Plan the release", substring = true).performClick()
        commands.value = chats(line = "Current agent chat of the agent claude: Plan the release, workspace deployment")
        rule.waitForIdle()
        rule.onAllNodesWithText(text = "Plan the release", substring = true).assertCountEquals(expectedSize = 0)
        val choose: String = CommandsAction.Choose(number = 2, value = null).toString()
        assertEquals(
            expected = listOf(CommandsAction.Run(commandId = "chats").toString(), choose, CommandsAction.Choose(number = 1, value = null).toString()),
            actual = actions,
        )
    }

    @Test
    fun aNewChatClosesTheChatListAndARefusalStays() {
        val commands: MutableState<CommandsState> = mutableStateOf(listed)
        val conversation: MutableState<ConversationState> = mutableStateOf(connected)
        show(conversation = conversation, commands = commands)
        click(description = "Chats")
        rule.onNodeWithText(text = "New chat").performClick()
        val refusal = "The agent claude works on a command: no new chat."
        commands.value = catalog.copy(output = CommandOutputView(command = "new_chat", lines = listOf(refusal), choices = emptyList()))
        rule.onNodeWithText(text = refusal).assertIsDisplayed()
        rule.onNodeWithText(text = "Back to the chats").assertIsDisplayed()
        rule.onNodeWithText(text = "New chat in…").assertIsDisplayed()
        rule.onNodeWithText(text = "New chat").performClick()
        conversation.value = connected.copy(agentChat = AgentChat(id = "c2", title = null, workspace = "voice_code_workspace"))
        rule.waitForIdle()
        rule.onAllNodesWithText(text = "New chat").assertCountEquals(expectedSize = 0)
        assertEquals(
            expected = listOf("chats", "new_chat", "new_chat").map { CommandsAction.Run(commandId = it).toString() },
            actual = actions,
        )
    }

    @Test
    fun aFailedCallDoesNotCloseTheChatListWithAnOlderAnswer() {
        // The answer to a chat that the user selected before: it has no choices.
        val older: CommandsState = chats(line = "Current agent chat of the agent claude: Plan the release")
        val commands: MutableState<CommandsState> = mutableStateOf(older)
        show(commands = commands)
        click(description = "Chats")
        rule.onNodeWithText(text = "New chat").performClick()
        commands.value = older.copy(error = "No answer of the service")
        rule.waitForIdle()
        rule.onNodeWithText(text = "No answer of the service").assertIsDisplayed()
    }

    @Test
    fun theAreaBesideThePopupIsNoParentOfThePopup() {
        show()
        click(description = "Chats")
        val area: SemanticsNode = rule.onNodeWithContentDescription(label = "Close the popup").fetchSemanticsNode()
        assertEquals(expected = Role.Button, actual = area.config[SemanticsProperties.Role])
        assertTrue(SemanticsProperties.Text !in area.config)
    }

    @Test
    @Config(qualifiers = "w320dp-h700dp-xxhdpi")
    fun aNarrowWindowShowsEachButtonInFull() {
        show()
        val places: List<DpRect> = listOf("Connection", "Microphone", "Voice", "Audio devices", "Guard", "Chats", "Menu").map { boundsOf(description = it) }
        for (place in places) {
            assertTrue(place.right - place.left > 40.dp && place.right <= 320.dp, places.toString())
        }
        for ((left: DpRect, right: DpRect) in places.zipWithNext()) {
            assertTrue(left.right <= right.left + 1.dp, places.toString())
        }
        picture(name = "portrait_narrow")
    }

    @Test
    fun aNewChatInAWorkspaceTakesAWorkspaceOfTheList() {
        val commands: MutableState<CommandsState> = mutableStateOf(listed)
        show(commands = commands)
        click(description = "Chats")
        rule.onNodeWithText(text = "New chat in…").performClick()
        commands.value = workspaces("Back", "deployment", "New workspace")
        picture(name = "portrait_workspaces")
        rule.onNodeWithText(text = "New workspace").assertIsDisplayed()
        rule.onNodeWithText(text = "deployment").performClick()
        rule.onNodeWithText(text = "Back to the chats").performClick()
        assertEquals(
            expected = listOf(
                CommandsAction.Run(commandId = "chats"),
                CommandsAction.Run(commandId = "new_chat_in"),
                CommandsAction.Choose(number = 1, value = null),
                CommandsAction.Run(commandId = "chats"),
            ).map { it.toString() },
            actual = actions,
        )
    }

    @Test
    fun theLineOfTheBackgroundTasksIsBetweenTheWorkAndTheError() {
        show(conversation = mutableStateOf(connected.copy(notice = "Voice off: no reply for 15 min")))
        val work: Dp = rule.onNodeWithText(text = "idle", substring = true).getUnclippedBoundsInRoot().top
        val tasks: Dp = rule.onNodeWithText(text = "Background tasks unknown").assertIsDisplayed().getUnclippedBoundsInRoot().top
        val problem: Dp = rule.onNodeWithText(text = "Voice off: no reply for 15 min").getUnclippedBoundsInRoot().top
        assertTrue(work < tasks && tasks < problem, "$work, $tasks, $problem")
    }

    @Test
    fun theUserSettingsAreAViewOfTheirOwn() {
        show(view = AppView.UserSettings, connection = connectionValues(password = true))
        rule.onNodeWithText(text = "User settings").assertIsDisplayed()
        rule.onAllNodesWithText(text = "Guard").assertCountEquals(expectedSize = 0)
        rule.onNodeWithContentDescription(label = "Close").assertIsDisplayed()
    }

    @Test
    fun theButtonSendWaitsForAText() {
        show()
        rule.onNodeWithContentDescription(label = "Send").assertIsNotEnabled()
        rule.onNodeWithText(text = "Type a command").performTextInput(text = "run the tests")
        rule.onNodeWithContentDescription(label = "Send").assertIsEnabled()
        picture(name = "portrait_send")
        click(description = "Send")
        assertEquals(expected = listOf(ConversationAction.SendTyped(text = "run the tests").toString()), actual = actions)
    }

    @Test
    fun theMenuOpensTheOtherViews() {
        show()
        click(description = "Menu")
        picture(name = "portrait_menu")
        for (label in listOf("Commands", "App settings", "User settings", "Exit application")) {
            rule.onNodeWithText(text = label).performClick()
        }
        click(description = "Close the popup")
        rule.onAllNodesWithText(text = "App settings").assertCountEquals(expectedSize = 0)
        assertEquals(
            expected = listOf(AppView.Commands, AppView.Settings, AppView.UserSettings).map { NavigationAction.Open(view = it).toString() } +
                NavigationAction.Quit.toString(),
            actual = actions,
        )
    }

    @Test
    fun theGuardThatIsOffGoesOn() {
        show(guard = "off")
        click(description = "Guard")
        assertEquals(expected = listOf(SettingsAction.Set(key = ConfigKey.GuardEnabled, value = "on").toString()), actual = actions)
    }

    @Test
    fun theGuardThatIsOnGoesOff() {
        show(guard = "on")
        picture(name = "portrait_guard_on")
        click(description = "Guard")
        assertEquals(expected = listOf(SettingsAction.Set(key = ConfigKey.GuardEnabled, value = "off").toString()), actual = actions)
    }

    private fun connectionValues(password: Boolean): List<SettingValue> = listOf(
        SettingValue(key = ConfigKey.ServiceUrl, value = "https://voice-code.example.org", source = ValueSource.Local, isSet = true),
        SettingValue(key = ConfigKey.Username, value = "tester", source = ValueSource.Local, isSet = true),
        SettingValue(key = ConfigKey.Password, value = "", source = ValueSource.Local, isSet = password),
    )

    @Test
    fun withAMissingValueTheSettingsShowOnlyTheConnection() {
        show(view = AppView.Settings, connection = connectionValues(password = false))
        for (text in listOf("Address of the service", "Username", "Password")) {
            rule.onNodeWithText(text = text).assertIsDisplayed()
        }
        rule.onAllNodesWithText(text = "Guard").assertCountEquals(expectedSize = 0)
        picture(name = "portrait_settings_missing")
    }

    @Test
    fun withAllValuesOfTheConnectionTheSettingsShowEachValue() {
        show(view = AppView.Settings, connection = connectionValues(password = true))
        rule.onNodeWithText(text = "Password").assertExists()
        rule.onNodeWithText(text = "Guard").assertExists()
    }

    @Test
    fun anotherViewHasOnlyTheButtonClose() {
        show(view = AppView.Commands)
        rule.onAllNodesWithText(text = "Settings").assertCountEquals(expectedSize = 0)
        picture(name = "portrait_commands")
        click(description = "Close")
        assertEquals(expected = listOf(NavigationAction.Back.toString()), actual = actions)
    }

    /** Checks that the buttons are one below the other at the right side, and that each of them is in the window. */
    private fun checkButtonColumn() {
        val places: List<DpRect> = listOf("Connection", "Microphone", "Voice", "Audio devices", "Guard", "Chats", "Menu").map { boundsOf(description = it) }
        val window: DpRect = rule.onRoot().getUnclippedBoundsInRoot()
        assertEquals(expected = 1, actual = places.map { it.left }.distinct().size)
        for ((upper: DpRect, lower: DpRect) in places.zipWithNext()) {
            assertTrue(upper.bottom <= lower.top + 1.dp, "$upper, $lower")
        }
        assertTrue(places.last().bottom <= window.bottom && places.first().top >= window.top, "$places")
        assertTrue(boundsOf(description = "Send").right <= places.first().left)
    }

    @Test
    @Config(qualifiers = "w832dp-h384dp-land-xxhdpi")
    fun inLandscapeTheButtonsAreAtTheRightSide() {
        show()
        checkButtonColumn()
        val status: Dp = rule.onNodeWithText(text = "Connected · Phone mic · Speakerphone").getUnclippedBoundsInRoot().top
        val entry: Dp = rule.onNodeWithText(text = "The tests are correct now", substring = true).assertIsDisplayed().getUnclippedBoundsInRoot().top
        val field: Dp = rule.onNode(matcher = hasSetTextAction()).getUnclippedBoundsInRoot().top
        assertTrue(status < entry && entry < field, "$status, $entry, $field")
        rule.onAllNodesWithText(text = "Output").assertCountEquals(expectedSize = 0)
        picture(name = "landscape")
        click(description = "Audio devices")
        rule.onNodeWithText(text = "Output").assertIsDisplayed()
        picture(name = "landscape_devices")
        click(description = "Chats")
        rule.onNodeWithText(text = "Plan the release", substring = true).assertIsDisplayed()
        picture(name = "landscape_chats")
        click(description = "Menu")
        picture(name = "landscape_menu")
        rule.onNodeWithText(text = "App settings").performClick()
        assertEquals(
            expected = listOf(CommandsAction.Run(commandId = "chats").toString(), NavigationAction.Open(view = AppView.Settings).toString()),
            actual = actions,
        )
    }

    @Test
    @Config(qualifiers = "w640dp-h300dp-land-xxhdpi")
    fun inALowWindowEachButtonIsVisible() {
        show()
        checkButtonColumn()
        picture(name = "landscape_low")
    }

    @Test
    @Config(qualifiers = "w832dp-h384dp-land-xxhdpi")
    fun inLandscapeAnotherViewHasTheButtonCloseAtTheRightSide() {
        show(view = AppView.Commands)
        assertTrue(boundsOf(description = "Close").left > rule.onRoot().getUnclippedBoundsInRoot().right - 80.dp)
        picture(name = "landscape_commands")
        click(description = "Close")
        assertEquals(expected = listOf(NavigationAction.Back.toString()), actual = actions)
    }

    @Test
    @Config(qualifiers = "w800dp-h480dp-land-mdpi")
    fun theCarHasTheButtonsAtTheBottomAndNoCommandFieldNoCopyAndNoMenu() {
        rule.setContent { CarContent(commands = listed) }
        val places: List<DpRect> = listOf("Connection", "Microphone", "Voice", "Audio devices", "Guard", "Chats").map { boundsOf(description = it) }
        assertEquals(expected = places.map { it.left }.sorted(), actual = places.map { it.left })
        assertEquals(expected = 1, actual = places.map { it.top }.distinct().size)
        assertTrue(rule.onNodeWithText(text = "idle", substring = true).getUnclippedBoundsInRoot().bottom <= places.first().top)
        rule.onNode(matcher = hasSetTextAction()).assertDoesNotExist()
        for (description in listOf("Copy", "Menu", "Send")) {
            rule.onAllNodesWithContentDescription(label = description).assertCountEquals(expectedSize = 0)
        }
        assertTrue(rule.onAllNodesWithContentDescription(label = "Replay").fetchSemanticsNodes().isNotEmpty())
        picture(name = "car")
        click(description = "Chats")
        rule.onNodeWithText(text = "Plan the release", substring = true).assertIsDisplayed()
        picture(name = "car_chats")
        click(description = "Audio devices")
        picture(name = "car_devices")
        rule.onNodeWithText(text = "Car").performClick()
        click(description = "Guard")
        click(description = "Connection")
        assertEquals(
            expected = listOf(
                CommandsAction.Run(commandId = "chats").toString(),
                "Select(deviceId=b)",
                SettingsAction.Set(key = ConfigKey.GuardEnabled, value = "on").toString(),
                ConversationAction.Disconnect.toString(),
            ),
            actual = actions,
        )
    }

    /** The pixels of the picture of a button: in the colour of the red circle, and white. */
    private fun colours(description: String, name: String): Pair<Int, Int> {
        pictures.mkdirs()
        val file = File(pictures, "$name.png")
        rule.onNodeWithContentDescription(label = description).captureRoboImage(file = file)
        val image: Bitmap = BitmapFactory.decodeFile(file.path)
        var red = 0
        var white = 0
        for (x in 0 until image.width) {
            for (y in 0 until image.height) {
                val pixel = Color(image.getPixel(x, y))
                if (pixel.red > 0.5f && pixel.red - pixel.green > 0.25f && pixel.red - pixel.blue > 0.25f) red += 1
                if (pixel.red > 0.6f && pixel.green > 0.6f && pixel.blue > 0.6f) white += 1
            }
        }
        return red to white
    }

    @Test
    @Config(qualifiers = "w800dp-h480dp-land-mdpi")
    fun theCarGuardThatIsOnIsRedAndNotDimmed() {
        rule.setContent { CarContent(commands = listed, guard = "on") }
        rule.onNodeWithContentDescription(label = "Guard").assertIsEnabled().assert(hasStateDescription(value = "on"))
        val (red: Int, _) = colours(description = "Guard", name = "car_guard_on")
        assertTrue(red > 20, "red pixels: $red")
        click(description = "Guard")
        assertEquals(expected = listOf(SettingsAction.Set(key = ConfigKey.GuardEnabled, value = "off").toString()), actual = actions)
    }

    @Test
    @Config(qualifiers = "w800dp-h480dp-land-mdpi")
    fun theCarGuardThatIsOffIsWhiteAndNotDimmed() {
        rule.setContent { CarContent(commands = listed, guard = "off") }
        rule.onNodeWithContentDescription(label = "Guard").assertIsEnabled().assert(hasStateDescription(value = "off"))
        val (red: Int, white: Int) = colours(description = "Guard", name = "car_guard_off")
        assertEquals(expected = 0, actual = red)
        assertTrue(white > 20, "white pixels: $white")
        click(description = "Guard")
        assertEquals(expected = listOf(SettingsAction.Set(key = ConfigKey.GuardEnabled, value = "on").toString()), actual = actions)
    }

    @Test
    @Config(qualifiers = "w800dp-h480dp-land-mdpi")
    fun theCarOffersNoWorkspaceThatNeedsAName() {
        rule.setContent { CarContent(commands = workspaces("Back", "deployment", "New workspace")) }
        click(description = "Chats")
        rule.onNodeWithText(text = "deployment").assertIsDisplayed()
        rule.onAllNodesWithText(text = "New workspace").assertCountEquals(expectedSize = 0)
    }

    @Test
    @Config(qualifiers = "w800dp-h480dp-land-mdpi")
    fun theCarHasLargerEntriesThanTheTelephone() {
        val car: MutableState<Boolean> = mutableStateOf(false)
        rule.setContent {
            if (car.value) {
                CarContent(commands = listed)
            } else {
                AppUi(
                    navigation = NavigationState(view = AppView.Conversation),
                    conversation = connected,
                    commands = listed,
                    devices = devices,
                    settings = SettingsState(),
                    serviceSettings = ServiceSettingsState(),
                    sound = { SoundLevel.Silence },
                    elapsed = { Duration.ZERO },
                    onNavigation = {},
                    onConversation = {},
                    onCommands = {},
                    onDevices = {},
                    onSettings = {},
                    onServiceSettings = {},
                )
            }
        }
        fun height(): Int = rule.onNodeWithText(text = "The tests are correct now", substring = true).fetchSemanticsNode().size.height
        val telephone: Int = height()
        car.value = true
        rule.waitForIdle()
        assertTrue(height() > telephone * 1.2, "${height()}, $telephone")
    }

    /** An area on the screen of a car, in pixels, and the density that the car gives. */
    private data class CarArea(val width: Int, val height: Int, val density: Float)

    private fun showCarArea(area: MutableState<CarArea>, conversation: ConversationState = connected) {
        rule.setContent {
            CompositionLocalProvider(LocalDensity provides Density(density = area.value.density, fontScale = 1f)) {
                val size: DpSize = with(LocalDensity.current) { DpSize(width = area.value.width.toDp(), height = area.value.height.toDp()) }
                Box(modifier = Modifier.requiredSize(size = size)) { CarContent(commands = listed, conversation = conversation) }
            }
        }
    }

    @Test
    @Config(qualifiers = "w1920dp-h1080dp-land-mdpi")
    fun theCarViewHasTheSameSizeAtEachResolutionAndDensity() {
        val area: MutableState<CarArea> = mutableStateOf(CarArea(width = 800, height = 480, density = 1f))
        // The reply fits on one line in each area: its height gives the size of the text.
        val reply = "All tests pass now."
        showCarArea(area = area, conversation = connected.copy(entries = connected.entries.dropLast(n = 1) + connected.entries.last().copy(text = reply)))
        fun shares(): List<Float> = listOf(
            rule.onNodeWithContentDescription(label = "Connection"),
            rule.onNodeWithText(text = "Fix the tests · voice_code_workspace"),
            rule.onNodeWithText(text = reply),
        ).map { it.fetchSemanticsNode().size.height.toFloat() / area.value.height }
        val expected: List<Float> = shares()
        for (other in listOf(
            CarArea(width = 1192, height = 1056, density = 1f),
            CarArea(width = 1192, height = 1056, density = 2f),
            CarArea(width = 1900, height = 1056, density = 1.5f),
            CarArea(width = 1280, height = 720, density = 1f),
        )) {
            area.value = other
            rule.waitForIdle()
            for ((share: Float, reference: Float) in shares().zip(expected)) {
                assertEquals(expected = reference, actual = share, absoluteTolerance = reference * 0.05f, message = other.toString())
            }
            picture(name = "car_${other.width}x${other.height}_${other.density}")
        }
    }

    /** The newest reply has more than one line in the area, and each of its lines is visible. */
    private fun assertNewestReplyIsVisible() {
        rule.waitForIdle()
        val reply: SemanticsNode = rule.onNodeWithText(text = "The tests are correct now", substring = true).fetchSemanticsNode()
        val line: SemanticsNode = rule.onNodeWithText(text = "Correct them").fetchSemanticsNode()
        assertTrue(reply.size.height > line.size.height * 1.5, "${reply.size}, ${line.size}")
        assertEquals(expected = reply.size.height.toFloat(), actual = reply.boundsInRoot.height, absoluteTolerance = 1f)
    }

    @Test
    @Config(qualifiers = "w1920dp-h1080dp-land-mdpi")
    fun theCarViewOpensWithAllLinesOfTheNewestReply() {
        showCarArea(area = mutableStateOf(CarArea(width = 1192, height = 1056, density = 1f)))
        assertNewestReplyIsVisible()
    }

    @Test
    @Config(qualifiers = "w1920dp-h1080dp-land-mdpi")
    fun aNewAreaOfTheCarKeepsAllLinesOfTheNewestReplyVisible() {
        val area: MutableState<CarArea> = mutableStateOf(CarArea(width = 800, height = 480, density = 1f))
        showCarArea(area = area)
        rule.waitForIdle()
        area.value = CarArea(width = 1192, height = 1056, density = 1f)
        assertNewestReplyIsVisible()
        picture(name = "car_new_area")
    }

    @Test
    @Config(qualifiers = "w1920dp-h1080dp-land-mdpi")
    fun aNarrowCarAreaShowsAllButtons() {
        val area: MutableState<CarArea> = mutableStateOf(CarArea(width = 612, height = 1056, density = 1f))
        showCarArea(area = area)
        val places: List<Rect> = listOf("Connection", "Microphone", "Voice", "Audio devices", "Guard", "Chats")
            .map { rule.onNodeWithContentDescription(label = it).fetchSemanticsNode().let { node -> Rect(offset = node.positionInRoot, size = node.size.toSize()) } }
        for ((left: Rect, right: Rect) in places.zipWithNext()) {
            assertTrue(left.right <= right.left, "$left, $right")
        }
        assertTrue(places.last().right - places.first().left <= area.value.width, places.toString())
        // Each edge is on a full pixel.
        assertTrue(places.maxOf { it.width } - places.minOf { it.width } <= 2f, places.toString())
        picture(name = "car_narrow")
        // An area without a size gives no error.
        area.value = CarArea(width = 0, height = 0, density = 1f)
        rule.waitForIdle()
    }
}
