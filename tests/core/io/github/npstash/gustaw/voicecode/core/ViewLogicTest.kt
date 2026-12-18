package io.github.npstash.gustaw.voicecode.core

import io.github.npstash.gustaw.voicecode.core.config.ConfigKey
import io.github.npstash.gustaw.voicecode.core.config.ValueSource
import io.github.npstash.gustaw.voicecode.core.model.AgentState
import io.github.npstash.gustaw.voicecode.core.model.ConnectionState
import io.github.npstash.gustaw.voicecode.core.model.ConversationPhase
import io.github.npstash.gustaw.voicecode.core.model.EntryKind
import io.github.npstash.gustaw.voicecode.core.ports.DisconnectReason
import io.github.npstash.gustaw.voicecode.core.ports.LinkEvent
import io.github.npstash.gustaw.voicecode.core.ports.RpcMethod
import io.github.npstash.gustaw.voicecode.core.ports.RpcOutcome
import io.github.npstash.gustaw.voicecode.core.view.AppView
import io.github.npstash.gustaw.voicecode.core.view.ChoiceView
import io.github.npstash.gustaw.voicecode.core.view.CommandView
import io.github.npstash.gustaw.voicecode.core.view.CommandsAction
import io.github.npstash.gustaw.voicecode.core.view.CommandsState
import io.github.npstash.gustaw.voicecode.core.view.ConversationAction
import io.github.npstash.gustaw.voicecode.core.view.ConversationState
import io.github.npstash.gustaw.voicecode.core.view.DeliveryStage
import io.github.npstash.gustaw.voicecode.core.view.EntryDelivery
import io.github.npstash.gustaw.voicecode.core.view.DevicesAction
import io.github.npstash.gustaw.voicecode.core.view.DevicesState
import io.github.npstash.gustaw.voicecode.core.view.ReplayFailure
import io.github.npstash.gustaw.voicecode.core.view.NavigationAction
import io.github.npstash.gustaw.voicecode.core.view.heardText
import io.github.npstash.gustaw.voicecode.core.view.SettingError
import io.github.npstash.gustaw.voicecode.core.view.SettingValue
import io.github.npstash.gustaw.voicecode.core.view.SettingsAction
import io.github.npstash.gustaw.voicecode.core.view.SettingsState
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject

class ViewLogicTest {
    private fun TestScope.connected(local: String = LOCAL_JSON, administrator: Boolean = true): TestApp {
        val app = TestApp(scope = this)
        app.configStore.local = local
        app.link.administrator = administrator
        app.core.conversation.onAction(ConversationAction.Connect)
        runCurrent()
        assertEquals(expected = ConnectionState.Connected, actual = app.core.conversation.state.value.connection)
        return app
    }

    private fun texts(state: ConversationState): List<String> = state.entries.map { it.text }

    @Test
    fun conversationShowsTheHistoryThenEachNewEntry() = runTest {
        val app: TestApp = connected(
            local = """{"service_url": "https://voice-code.example.org", "user": "tester",
                "password": "example-password", "chat_entries_max": 50}""",
        )
        val conversation = app.core.conversation
        app.link.content(json = Examples.catalog(seq = 1))
        app.link.content(json = Examples.state(seq = 2, state = "Working", status = "Reads the files"))
        app.link.content(json = Examples.entry(seq = 3, kind = "spoken", text = "Old command", history = true))
        app.link.content(json = Examples.entry(seq = 4, text = "Old reply", history = true))
        runCurrent()
        assertTrue(actual = conversation.state.value.historyLoading)
        app.link.content(json = Examples.historyEnd(seq = 5, count = 2))
        app.link.content(json = Examples.entry(seq = 6, kind = "not_sent", text = "Mumble"))
        app.link.content(json = Examples.entry(seq = 7, kind = "notice", text = "The agent started"))
        runCurrent()

        val state: ConversationState = conversation.state.value
        assertEquals(
            expected = listOf("Old command", "Old reply", "Heard: \"Mumble\"", "The agent started"),
            actual = texts(state = state),
        )
        assertEquals(expected = listOf(true, true, false, false), actual = state.entries.map { it.history })
        assertEquals(expected = EntryKind.NotSent, actual = state.entries[2].kind)
        assertFalse(actual = state.historyLoading)
        assertEquals(expected = ConversationPhase.Working, actual = state.conversationState)
        assertEquals(expected = "claude", actual = state.agent)
        assertEquals(expected = AgentState.Idle, actual = state.agentState)
        assertEquals(expected = "First chat", actual = state.agentChat?.title)
        assertEquals(expected = "Reads the files", actual = state.status)
        assertTrue(actual = state.canSend)

        // The view keeps the last CHAT_ENTRIES_MAX entries: 50 in this configuration.
        for (seq in 8..80) {
            app.link.content(json = Examples.entry(seq = seq, text = "Entry $seq"))
        }
        runCurrent()
        assertEquals(expected = 50, actual = conversation.state.value.entries.size)
        assertEquals(expected = "Entry 80", actual = conversation.state.value.entries.last().text)
        assertEquals(expected = "Entry 31", actual = conversation.state.value.entries.first().text)
    }

    @Test
    fun conversationReplacesItsContentAfterANewHello() = runTest {
        val app: TestApp = connected()
        val conversation = app.core.conversation
        app.link.content(json = Examples.state(seq = 1))
        app.link.content(json = Examples.entry(seq = 2, text = "Before the break"))
        runCurrent()

        // A reconnect of the SDK keeps the content until the answer Welcome of the new Hello.
        app.link.emit(event = LinkEvent.Reconnecting)
        runCurrent()
        assertEquals(expected = ConnectionState.Reconnecting, actual = conversation.state.value.connection)
        assertFalse(actual = conversation.state.value.canSend)
        assertEquals(expected = listOf("Before the break"), actual = texts(state = conversation.state.value))
        app.link.emit(event = LinkEvent.Reconnected)
        runCurrent()
        // The Welcome starts a load: the content starts again, also when no start item came yet.
        assertEquals(expected = emptyList(), actual = texts(state = conversation.state.value))
        assertNull(actual = conversation.state.value.conversationState)
        app.link.content(json = Examples.entry(seq = 1, text = "After the reconnect", load = 2))
        runCurrent()
        assertEquals(expected = listOf("After the reconnect"), actual = texts(state = conversation.state.value))

        // A rejoin sends Hello again. The start items replace the content.
        advanceTimeBy(delayTime = 10.seconds)
        app.link.emit(event = LinkEvent.Disconnected(reason = DisconnectReason.Other(text = "lost")))
        runCurrent()
        assertEquals(expected = ConnectionState.Connected, actual = conversation.state.value.connection)
        assertEquals(expected = emptyList(), actual = texts(state = conversation.state.value))
        app.link.content(json = Examples.catalog(seq = 1, load = 3))
        app.link.content(json = Examples.entry(seq = 2, text = "From the history", history = true, load = 3))
        app.link.content(json = Examples.historyEnd(seq = 3, count = 1, load = 3))
        runCurrent()
        assertEquals(expected = listOf("From the history"), actual = texts(state = conversation.state.value))
    }

    @Test
    fun conversationShowsTheDeliveryResultAtItsEntry() = runTest {
        val app: TestApp = connected()
        val conversation = app.core.conversation
        app.link.content(json = Examples.state(seq = 1))
        runCurrent()
        conversation.onAction(ConversationAction.SendTyped(text = "  first command "))
        conversation.onAction(ConversationAction.SendTyped(text = "second command"))
        conversation.onAction(ConversationAction.SendTyped(text = "   "))
        runCurrent()
        val requests: List<String> = conversation.state.value.entries.mapNotNull { it.request }
        assertEquals(expected = 2, actual = requests.distinct().size)
        assertEquals(expected = listOf("first command", "second command"), actual = texts(state = conversation.state.value))
        assertTrue(actual = conversation.state.value.entries.all { it.delivery?.stage == DeliveryStage.Sending && it.local })

        // The delivery of the second command comes before its entry.
        app.link.content(json = Examples.delivery(seq = 2, request = requests[1], result = "failed", reason = "busy"))
        app.link.content(json = Examples.entry(seq = 3, kind = "typed", text = "first command", id = 41))
        app.link.content(json = Examples.delivery(seq = 4, request = requests[0], result = "waiting"))
        app.link.content(json = Examples.entry(seq = 5, kind = "typed", text = "from another place", id = 42))
        app.link.content(json = Examples.delivery(seq = 6, request = "other-1", result = "accepted"))
        runCurrent()
        var state: ConversationState = conversation.state.value
        assertEquals(
            expected = listOf("first command", "second command", "from another place"),
            actual = texts(state = state),
        )
        assertEquals(expected = 41L, actual = state.entries[0].id)
        assertFalse(actual = state.entries[0].local)
        assertEquals(expected = DeliveryStage.Waiting, actual = state.entries[0].delivery?.stage)
        assertEquals(expected = DeliveryStage.Failed, actual = state.entries[1].delivery?.stage)
        assertEquals(expected = "busy", actual = state.entries[1].delivery?.reason)
        assertNull(actual = state.entries[2].delivery)

        app.link.content(json = Examples.delivery(seq = 7, request = requests[0], result = "accepted"))
        runCurrent()
        state = conversation.state.value
        assertEquals(expected = DeliveryStage.Accepted, actual = state.entries[0].delivery?.stage)
    }

    @Test
    fun conversationRemovesItsOwnEntryWhenTheServiceChangedTheText() = runTest {
        val app: TestApp = connected()
        val conversation = app.core.conversation
        app.link.content(json = Examples.state(seq = 1))
        runCurrent()
        conversation.onAction(ConversationAction.SendTyped(text = "a very long command"))
        runCurrent()
        val request: String = conversation.state.value.entries.single().request.orEmpty()
        // The service cut the text: its entry does not have the text of the entry of the app.
        app.link.content(json = Examples.entry(seq = 2, kind = "typed", text = "a very long (cut)", id = 50))
        app.link.content(json = Examples.delivery(seq = 3, request = request, result = "waiting"))
        runCurrent()
        assertEquals(expected = 2, actual = conversation.state.value.entries.size)
        // The delivery ends: the entry of the service is the command, the entry of the app goes away.
        app.link.content(json = Examples.delivery(seq = 4, request = request, result = "accepted"))
        runCurrent()
        val entry = conversation.state.value.entries.single()
        assertEquals(expected = "a very long (cut)", actual = entry.text)
        assertEquals(expected = 50L, actual = entry.id)
        assertEquals(expected = request, actual = entry.request)
        assertEquals(expected = DeliveryStage.Accepted, actual = entry.delivery?.stage)
        assertFalse(actual = entry.local)

        // Without an entry of the service, the entry of the app stays with its result.
        conversation.onAction(ConversationAction.SendTyped(text = "second"))
        runCurrent()
        val second: String = conversation.state.value.entries.last().request.orEmpty()
        app.link.content(json = Examples.delivery(seq = 5, request = second, result = "failed", reason = "busy"))
        runCurrent()
        assertEquals(expected = listOf("a very long (cut)", "second"), actual = texts(state = conversation.state.value))
        assertEquals(expected = DeliveryStage.Failed, actual = conversation.state.value.entries.last().delivery?.stage)
    }

    @Test
    fun conversationSendsNothingWithoutAConnection() = runTest {
        val app = TestApp(scope = this)
        val conversation = app.core.conversation
        conversation.onAction(ConversationAction.SendTyped(text = "a command"))
        runCurrent()
        assertEquals(expected = emptyList(), actual = app.link.calls)
        assertEquals(expected = emptyList(), actual = conversation.state.value.entries)
        assertFalse(actual = conversation.state.value.canSend)

        // A call that the service refuses gives its message at the entry.
        conversation.onAction(ConversationAction.Connect)
        runCurrent()
        app.link.rpcAnswer = { RpcOutcome.Error(code = 2001, message = "The text is empty") }
        conversation.onAction(ConversationAction.SendTyped(text = "a command"))
        runCurrent()
        val entry = conversation.state.value.entries.single()
        assertEquals(expected = DeliveryStage.Failed, actual = entry.delivery?.stage)
        assertEquals(expected = "The text is empty", actual = entry.delivery?.reason)
    }

    @Test
    fun conversationOpensSettingsWhenAValueForTheConnectIsMissing() = runTest {
        val app = TestApp(scope = this)
        app.configStore.local = """{"user": "tester"}"""
        app.core.conversation.onAction(ConversationAction.Connect)
        runCurrent()
        assertEquals(expected = AppView.Settings, actual = app.core.navigation.state.value.view)
        assertEquals(
            expected = listOf(
                SettingError(key = ConfigKey.ServiceUrl, reason = "A connect needs this value"),
                SettingError(key = ConfigKey.Password, reason = "A connect needs this value"),
            ),
            actual = app.core.settings.state.value.errors,
        )
        assertEquals(expected = ConnectionState.Disconnected, actual = app.core.conversation.state.value.connection)
        assertEquals(expected = emptyList(), actual = app.link.calls)

        app.core.navigation.onAction(NavigationAction.Back)
        app.core.navigation.onAction(NavigationAction.Open(view = AppView.Commands))
        assertEquals(expected = AppView.Commands, actual = app.core.navigation.state.value.view)
    }

    @Test
    fun commandsRunACommandAndAChoiceWithAValue() = runTest {
        val app: TestApp = connected()
        val commands = app.core.commands
        assertEquals(
            expected = CommandsState(available = true, administrator = true, load = 1),
            actual = commands.state.value,
        )
        app.link.content(json = Examples.catalog(seq = 1))
        runCurrent()
        assertEquals(
            expected = listOf(
                CommandView(id = "status", number = 1, title = "Status"),
                CommandView(id = "restart_bot", number = 5, title = "Restart bot"),
                CommandView(id = "agent", number = 6, title = "Agent"),
            ),
            actual = commands.state.value.commands,
        )

        commands.onAction(CommandsAction.Run(commandId = "agent"))
        runCurrent()
        val first: String = assertNotNull(actual = commands.state.value.running)
        app.link.content(json = Examples.commandOutput(seq = 2, request = first))
        runCurrent()
        val output = assertNotNull(actual = commands.state.value.output)
        assertNull(actual = commands.state.value.running)
        assertEquals(expected = listOf("Current agent: claude"), actual = output.lines)
        assertEquals(
            expected = ChoiceView(
                number = 2,
                label = "Model",
                current = "default",
                note = "Applies to a new chat",
                needsValue = true,
            ),
            actual = output.choices[2],
        )
        assertFalse(actual = output.choices[1].needsValue)

        commands.onAction(CommandsAction.Choose(number = 2, value = "fast"))
        commands.onAction(CommandsAction.Back)
        runCurrent()
        val runs = app.link.rpc(method = RpcMethod.Run).map { Json.parseToJsonElement(it).jsonObject }
        assertEquals(expected = 3, actual = runs.size)
        assertEquals(
            expected = Json.parseToJsonElement("""{"request": "$first", "command": "agent", "choice": null, "value": null}"""),
            actual = runs[0],
        )
        assertEquals(expected = "agent", actual = runs[1].getValue("command").toString().trim('"'))
        assertEquals(expected = "2", actual = runs[1].getValue("choice").toString())
        assertEquals(expected = "\"fast\"", actual = runs[1].getValue("value").toString())
        assertEquals(expected = "0", actual = runs[2].getValue("choice").toString())
        assertEquals(expected = "null", actual = runs[2].getValue("value").toString())
        assertEquals(expected = 3, actual = runs.map { it.getValue("request") }.distinct().size)
    }

    @Test
    fun commandsShowTheMessageOfARefusedCall() = runTest {
        val app: TestApp = connected()
        val commands = app.core.commands
        app.link.content(json = Examples.catalog(seq = 1))
        runCurrent()
        app.link.rpcAnswer = { RpcOutcome.Error(code = 2005, message = "The command is not in the list") }
        commands.onAction(CommandsAction.Run(commandId = "gone"))
        runCurrent()
        assertNull(actual = commands.state.value.running)
        assertEquals(expected = "The command is not in the list", actual = commands.state.value.error)
        // A choice without an output does nothing.
        commands.onAction(CommandsAction.Choose(number = 1, value = null))
        runCurrent()
        assertEquals(expected = 1, actual = app.link.rpc(method = RpcMethod.Run).size)
    }

    @Test
    fun commandsHideTheGlobalCommandsAndStartEmptyAtEachConnect() = runTest {
        val app: TestApp = connected(administrator = false)
        val commands = app.core.commands
        app.link.content(json = Examples.catalog(seq = 1))
        runCurrent()
        assertEquals(expected = listOf("status", "agent"), actual = commands.state.value.commands.map { it.id })
        commands.onAction(CommandsAction.Run(commandId = "status"))
        runCurrent()
        app.link.content(
            json = Examples.commandOutput(seq = 2, request = commands.state.value.running.orEmpty(), command = "status"),
        )
        runCurrent()
        assertNotNull(actual = commands.state.value.output)

        // A rejoin: the answer Welcome of the new Hello starts the view again.
        advanceTimeBy(delayTime = 10.seconds)
        app.link.emit(event = LinkEvent.Disconnected(reason = DisconnectReason.Other(text = "lost")))
        runCurrent()
        assertNull(actual = commands.state.value.output)
        assertEquals(expected = emptyList(), actual = commands.state.value.commands)
        app.link.content(json = Examples.catalog(seq = 1, load = 2))
        runCurrent()
        assertEquals(expected = 2, actual = commands.state.value.commands.size)

        app.core.conversation.onAction(ConversationAction.Disconnect)
        runCurrent()
        assertEquals(expected = CommandsState(), actual = commands.state.value)
        commands.onAction(CommandsAction.Run(commandId = "status"))
        runCurrent()
        assertEquals(expected = 1, actual = app.link.rpc(method = RpcMethod.Run).size)
    }

    @Test
    fun theDeviceListHasAFixedOrderAndNoEarpiece() = runTest {
        val app = TestApp(scope = this)
        val devices = app.core.devices
        runCurrent()
        assertEquals(expected = DevicesState(), actual = devices.state.value)
        // Without the audio, a selection goes nowhere.
        devices.onAction(DevicesAction.Automatic)
        assertEquals(expected = emptyList(), actual = app.audioDevices.selections)

        val all = listOf(FakeAudioDevices.speaker, FakeAudioDevices.wired, FakeAudioDevices.earpiece, FakeAudioDevices.headset)
        app.audioDevices.set(devices = all, selectedId = "bt")
        runCurrent()
        assertTrue(actual = devices.state.value.available)
        assertTrue(actual = devices.state.value.automatic)
        assertEquals(expected = listOf("bt", "wired", "speaker"), actual = devices.state.value.devices.map { it.id })
        assertEquals(expected = listOf(true, false, false), actual = devices.state.value.devices.map { it.selected })

        devices.onAction(DevicesAction.Select(deviceId = "speaker"))
        devices.onAction(DevicesAction.Select(deviceId = "not-in-the-list"))
        runCurrent()
        assertEquals(expected = listOf("speaker"), actual = app.audioDevices.selections)
        assertEquals(expected = "speaker", actual = devices.state.value.selectedByUser)
        assertEquals(expected = listOf(false, false, true), actual = devices.state.value.devices.map { it.selected })
        devices.onAction(DevicesAction.Automatic)
        runCurrent()
        assertTrue(actual = devices.state.value.automatic)
    }

    @Test
    fun aLocalFileThatTheAppCannotReadOrWriteIsAProblemOfTheViewSettings() = runTest {
        val app = TestApp(scope = this)
        val before = """{"service_url": "https://voice-code.example.org", "user": "tester", "password": "example-password"}"""
        app.configStore.local = before
        app.configStore.readFailure = "config.json: open failed: EACCES (Permission denied)"
        // The app starts with the default values, and the view says why.
        val settings = app.core.settings
        val problem = SettingError(
            key = null,
            reason = "The local file cannot be read: config.json: open failed: EACCES (Permission denied)",
        )
        assertEquals(expected = listOf(problem), actual = settings.state.value.errors)
        assertTrue(actual = settings.state.value.values.all { it.source == ValueSource.Default })
        assertFalse(actual = settings.state.value.errors.any { it.reason.contains(other = "example-password") })

        // A connect says which values are missing.
        app.core.conversation.onAction(ConversationAction.Connect)
        runCurrent()
        assertEquals(expected = AppView.Settings, actual = app.core.navigation.state.value.view)
        assertEquals(
            expected = listOf(null, ConfigKey.ServiceUrl, ConfigKey.User, ConfigKey.Password),
            actual = settings.state.value.errors.map { it.key },
        )
        assertEquals(expected = emptyList(), actual = app.link.calls)

        // A write does not replace the file that the app cannot read.
        settings.onAction(SettingsAction.Set(key = ConfigKey.User, value = "other"))
        settings.onAction(SettingsAction.Reset(key = ConfigKey.User))
        assertEquals(expected = 0, actual = app.configStore.writes)
        assertEquals(expected = before, actual = app.configStore.local)
        assertEquals(
            expected = listOf(problem, SettingError(key = ConfigKey.User, reason = problem.reason + ". The value is not written")),
            actual = settings.state.value.errors,
        )
        assertFalse(actual = settings.state.value.pendingConnect)

        // The file can be read again, and a write fails: the view says so, and the value is as before.
        app.configStore.readFailure = null
        app.configStore.writeFailure = "config.json.tmp: open failed: EROFS (Read-only file system)"
        settings.onAction(SettingsAction.Set(key = ConfigKey.User, value = "other"))
        assertEquals(
            expected = listOf(
                SettingError(
                    key = ConfigKey.User,
                    reason = "The local file cannot be written: config.json.tmp: open failed: EROFS (Read-only file system)",
                ),
            ),
            actual = settings.state.value.errors,
        )
        assertEquals(expected = "tester", actual = settings.state.value.values.single { it.key == ConfigKey.User }.value)
        assertEquals(expected = before, actual = app.configStore.local)
    }

    @Test
    fun settingsWriteAValidValueAndKeepTheOldValueOtherwise() = runTest {
        val app = TestApp(scope = this)
        app.configStore.local = """{"user": "tester", "password": "example-password", "rejoin_interval_s": 0,
            "later_key": 1}"""
        val settings = app.core.settings
        fun value(key: ConfigKey): SettingValue = settings.state.value.values.single { it.key == key }

        var state: SettingsState = settings.state.value
        assertEquals(expected = ConfigKey.entries, actual = state.values.map { it.key })
        assertEquals(expected = ValueSource.Local, actual = value(key = ConfigKey.User).source)
        assertEquals(expected = ValueSource.Default, actual = value(key = ConfigKey.LoginTimeoutS).source)
        // The key that the app does not know gives no error.
        assertEquals(expected = listOf(ConfigKey.RejoinIntervalS), actual = state.errors.map { it.key })
        assertEquals(expected = "5", actual = value(key = ConfigKey.RejoinIntervalS).value)
        assertFalse(actual = state.pendingConnect)
        // The password shows only as set.
        assertEquals(
            expected = SettingValue(key = ConfigKey.Password, value = "", source = ValueSource.Local, isSet = true),
            actual = value(key = ConfigKey.Password),
        )
        assertTrue(actual = "example-password" !in state.toString())

        settings.onAction(SettingsAction.Set(key = ConfigKey.LoginTimeoutS, value = "20"))
        settings.onAction(SettingsAction.Set(key = ConfigKey.RejoinIntervalS, value = "5"))
        state = settings.state.value
        assertEquals(expected = "20", actual = value(key = ConfigKey.LoginTimeoutS).value)
        assertEquals(expected = ValueSource.Local, actual = value(key = ConfigKey.LoginTimeoutS).source)
        assertEquals(expected = emptyList(), actual = state.errors)
        assertTrue(actual = state.pendingConnect)
        assertEquals(
            expected = setOf("user", "password", "login_timeout_s", "later_key"),
            actual = Json.parseToJsonElement(app.configStore.local.orEmpty()).jsonObject.keys,
        )

        val writes: Int = app.configStore.writes
        settings.onAction(SettingsAction.Set(key = ConfigKey.LoginTimeoutS, value = "0"))
        state = settings.state.value
        assertEquals(expected = "20", actual = value(key = ConfigKey.LoginTimeoutS).value)
        assertEquals(expected = listOf(ConfigKey.LoginTimeoutS), actual = state.errors.map { it.key })
        assertEquals(expected = writes, actual = app.configStore.writes)

        settings.onAction(SettingsAction.Reset(key = ConfigKey.LoginTimeoutS))
        settings.onAction(SettingsAction.Reset(key = ConfigKey.Password))
        assertEquals(expected = ValueSource.Default, actual = value(key = ConfigKey.LoginTimeoutS).source)
        assertEquals(expected = "10", actual = value(key = ConfigKey.LoginTimeoutS).value)
        assertFalse(actual = value(key = ConfigKey.Password).isSet)
        assertEquals(
            expected = setOf("user", "later_key"),
            actual = Json.parseToJsonElement(app.configStore.local.orEmpty()).jsonObject.keys,
        )

        // The next connect uses each change.
        settings.onAction(SettingsAction.Set(key = ConfigKey.Password, value = "example-password"))
        settings.onAction(SettingsAction.Set(key = ConfigKey.ServiceUrl, value = "https://voice-code.example.org"))
        assertTrue(actual = settings.state.value.pendingConnect)
        app.core.conversation.onAction(ConversationAction.Connect)
        runCurrent()
        assertFalse(actual = settings.state.value.pendingConnect)
        assertEquals(expected = ConnectionState.Connected, actual = app.core.conversation.state.value.connection)
    }

    /** Lets the service refuse the calls of the method in sequence: each error code one time. */
    private fun refuse(app: TestApp, method: RpcMethod, codes: List<Int>) {
        val answers: ArrayDeque<Int> = ArrayDeque(codes)
        app.link.rpcAnswer = { call ->
            if (call.method == method) {
                answers.removeFirstOrNull()?.let { RpcOutcome.Error(code = it, message = "Error $it") }
            } else {
                null
            }
        }
    }

    @Test
    fun conversationKeepsATypedCommandWithoutItsResultInANewLoad() = runTest {
        // The command gets "no Hello", and after the new Hello an error.
        val failed: TestApp = connected()
        failed.link.content(json = Examples.catalog(seq = 1))
        failed.link.content(json = Examples.entry(seq = 2, text = "Before"))
        runCurrent()
        refuse(app = failed, method = RpcMethod.Typed, codes = listOf(2002, 1502))
        failed.core.conversation.onAction(ConversationAction.SendTyped(text = "my text"))
        runCurrent()
        val entry = failed.core.conversation.state.value.entries.single()
        assertEquals(expected = "my text", actual = entry.text)
        assertEquals(expected = EntryDelivery(stage = DeliveryStage.Failed, reason = "Error 1502"), actual = entry.delivery)
        // The history comes before the entry of the app.
        failed.link.content(json = Examples.catalog(seq = 1, load = 2))
        failed.link.content(json = Examples.entry(seq = 2, text = "Before", history = true, load = 2))
        failed.link.content(json = Examples.entry(seq = 3, text = "Before 2", history = true, load = 2))
        failed.link.content(json = Examples.historyEnd(seq = 4, count = 2, load = 2))
        runCurrent()
        assertEquals(
            expected = listOf("Before", "Before 2", "my text"),
            actual = texts(state = failed.core.conversation.state.value),
        )
        // The next load removes it: the user saw the failure.
        failed.link.emit(event = LinkEvent.Reconnecting)
        failed.link.emit(event = LinkEvent.Reconnected)
        runCurrent()
        assertEquals(expected = emptyList(), actual = texts(state = failed.core.conversation.state.value))

        // The repeated call works: the delivery result of the new load is at the entry.
        val delivered: TestApp = connected()
        delivered.link.content(json = Examples.catalog(seq = 1))
        runCurrent()
        refuse(app = delivered, method = RpcMethod.Typed, codes = listOf(2002))
        delivered.core.conversation.onAction(ConversationAction.SendTyped(text = "my text"))
        runCurrent()
        val request: String = delivered.core.conversation.state.value.entries.single().request.orEmpty()
        delivered.link.content(json = Examples.catalog(seq = 1, load = 2))
        delivered.link.content(json = Examples.historyEnd(seq = 2, count = 0, load = 2))
        delivered.link.content(json = Examples.entry(seq = 3, kind = "typed", text = "my text", load = 2))
        delivered.link.content(
            json = Examples.delivery(seq = 4, request = request, result = "failed", reason = "busy", load = 2),
        )
        runCurrent()
        assertEquals(
            expected = EntryDelivery(stage = DeliveryStage.Failed, reason = "busy"),
            actual = delivered.core.conversation.state.value.entries.single().delivery,
        )
    }

    @Test
    fun commandsKeepARunningCommandWithoutItsResultInANewLoad() = runTest {
        val failed: TestApp = connected()
        failed.link.content(json = Examples.catalog(seq = 1))
        runCurrent()
        refuse(app = failed, method = RpcMethod.Run, codes = listOf(2002, 1502))
        failed.core.commands.onAction(CommandsAction.Run(commandId = "status"))
        runCurrent()
        assertEquals(expected = 2, actual = failed.core.commands.state.value.load)
        assertNull(actual = failed.core.commands.state.value.running)
        assertEquals(expected = "Error 1502", actual = failed.core.commands.state.value.error)

        val done: TestApp = connected()
        done.link.content(json = Examples.catalog(seq = 1))
        runCurrent()
        refuse(app = done, method = RpcMethod.Run, codes = listOf(2002))
        done.core.commands.onAction(CommandsAction.Run(commandId = "status"))
        runCurrent()
        val request: String = assertNotNull(actual = done.core.commands.state.value.running)
        done.link.content(json = Examples.catalog(seq = 1, load = 2))
        done.link.content(json = Examples.commandOutput(seq = 2, request = request, command = "status", load = 2))
        runCurrent()
        assertNull(actual = done.core.commands.state.value.running)
        assertEquals(expected = "status", actual = done.core.commands.state.value.output?.command)
    }

    @Test
    fun conversationTakesTheMicrophoneSwitchOnlyFromTheSession() = runTest {
        val app: TestApp = connected()
        val conversation = app.core.conversation
        // The service did not get the unmute yet: its state does not change the switch.
        app.link.content(json = Examples.state(seq = 1, muted = true))
        runCurrent()
        assertTrue(actual = conversation.state.value.micOn)
        conversation.onAction(ConversationAction.SetMic(on = false))
        app.link.content(json = Examples.state(seq = 2, muted = false))
        runCurrent()
        assertFalse(actual = conversation.state.value.micOn)
        // A choice that comes from another part of the app shows too.
        app.core.session.setMic(on = true)
        runCurrent()
        assertTrue(actual = conversation.state.value.micOn)
    }

    @Test
    fun conversationShowsATypedCommandOfTheHistoryOneTime() = runTest {
        // The command gets "no Hello". The new load has the command already in its history.
        val app: TestApp = connected()
        app.link.content(json = Examples.catalog(seq = 1))
        runCurrent()
        refuse(app = app, method = RpcMethod.Typed, codes = listOf(2002))
        app.core.conversation.onAction(ConversationAction.SendTyped(text = "my text"))
        runCurrent()
        val request: String = app.core.conversation.state.value.entries.single().request.orEmpty()
        app.link.content(json = Examples.catalog(seq = 1, load = 2))
        app.link.content(json = Examples.entry(seq = 2, kind = "typed", text = "my text", history = true, load = 2))
        app.link.content(json = Examples.entry(seq = 3, text = "An old reply", history = true, load = 2))
        // The same text again: the newest entry of the history is the command of the app.
        app.link.content(json = Examples.entry(seq = 4, kind = "typed", text = "my text", history = true, load = 2))
        app.link.content(json = Examples.historyEnd(seq = 5, count = 3, load = 2))
        runCurrent()
        val entries = app.core.conversation.state.value.entries
        assertEquals(expected = listOf("my text", "An old reply", "my text"), actual = entries.map { it.text })
        assertEquals(expected = listOf(false, false, false), actual = entries.map { it.local })
        assertEquals(expected = listOf(null, null, request), actual = entries.map { it.request })
        app.link.content(json = Examples.delivery(seq = 6, request = request, result = "accepted", load = 2))
        runCurrent()
        assertEquals(
            expected = listOf(null, null, DeliveryStage.Accepted),
            actual = app.core.conversation.state.value.entries.map { it.delivery?.stage },
        )
    }

    @Test
    fun theButtonsShowTheSettingAndTheFact() = runTest {
        val app: TestApp = connected()
        val conversation = app.core.conversation
        app.link.content(json = Examples.state(seq = 1, state = "Listening"))
        runCurrent()
        fun state() = conversation.state.value
        assertEquals(expected = listOf(true, true), actual = listOf(state().micActive, state().voiceActive))
        assertEquals(expected = ConversationPhase.Listening, actual = state().shownPhase)

        // The voice off: the setting of the microphone stays and can change. The service does not listen.
        conversation.onAction(ConversationAction.SetVoice(on = false))
        runCurrent()
        assertEquals(expected = listOf(true, false), actual = listOf(state().micOn, state().voiceOn))
        assertEquals(expected = listOf(false, false), actual = listOf(state().micActive, state().voiceActive))
        assertTrue(actual = state().canSetMic && state().canSetVoice && state().canSend)
        assertNull(actual = state().shownPhase)
        conversation.onAction(ConversationAction.SetMic(on = false))
        conversation.onAction(ConversationAction.SetVoice(on = true))
        runCurrent()
        assertEquals(expected = listOf(false, true), actual = listOf(state().micActive, state().voiceActive))
        // The other phases stay with the microphone off.
        app.link.content(json = Examples.state(seq = 2, state = "Working"))
        conversation.onAction(ConversationAction.SetMic(on = true))
        runCurrent()
        assertEquals(expected = ConversationPhase.Working, actual = state().shownPhase)

        // A call: both are not active. The voice can go off, and then not on.
        app.gate.open.value = false
        runCurrent()
        assertEquals(expected = listOf(true, true), actual = listOf(state().micOn, state().voiceOn))
        assertEquals(expected = listOf(false, false), actual = listOf(state().micActive, state().voiceActive))
        assertTrue(actual = state().canSetMic && state().canSetVoice)
        conversation.onAction(ConversationAction.SetVoice(on = false))
        runCurrent()
        assertFalse(actual = state().canSetVoice)
        conversation.onAction(ConversationAction.SetVoice(on = true))
        runCurrent()
        assertFalse(actual = state().voiceOn)
        app.gate.open.value = true
        runCurrent()
        assertTrue(actual = state().canSetVoice)
        assertFalse(actual = state().voiceActive)

        // Without a connection, both buttons are off limits, and the settings start again.
        conversation.onAction(ConversationAction.Disconnect)
        runCurrent()
        assertEquals(expected = listOf(true, true), actual = listOf(state().micOn, state().voiceOn))
        assertFalse(actual = state().canSetMic || state().canSetVoice || state().voiceActive || state().micActive)
    }

    @Test
    fun aReplyCanBeSpokenAgainAndStopped() = runTest {
        val app: TestApp = connected()
        val conversation = app.core.conversation
        app.link.content(json = Examples.entry(seq = 1, id = 11, kind = "reply", text = "One.", history = true))
        app.link.content(json = Examples.entry(seq = 2, id = 12, kind = "notice", text = "Two."))
        app.link.content(json = Examples.entry(seq = 3, id = 13, kind = "spoken", text = "Mine"))
        runCurrent()
        fun state() = conversation.state.value
        fun replays(): List<String> = app.link.rpc(method = RpcMethod.Replay)
        assertEquals(expected = listOf(true, true, false), actual = state().entries.map { it.hasReplay && it.canCopy })

        // The state of the app shows the replay at once: a second tap stops it, also before the service tells it.
        conversation.onAction(ConversationAction.Replay(entryId = 11))
        assertEquals(expected = 11L, actual = state().replay)
        conversation.onAction(ConversationAction.Replay(entryId = 11))
        assertNull(actual = state().replay)
        runCurrent()
        assertEquals(expected = listOf("""{"entry":11,"active":true}""", """{"entry":11,"active":false}"""), actual = replays())

        // Another entry takes the place. The service tells the end.
        conversation.onAction(ConversationAction.Replay(entryId = 11))
        conversation.onAction(ConversationAction.Replay(entryId = 12))
        app.link.content(json = Examples.state(seq = 4, replay = 12))
        runCurrent()
        assertEquals(expected = 12L, actual = state().replay)
        assertEquals(expected = """{"entry":12,"active":true}""", actual = replays().last())
        app.link.content(json = Examples.state(seq = 5))
        runCurrent()
        assertNull(actual = state().replay)

        // An own command and an unknown entry have no replay.
        conversation.onAction(ConversationAction.Replay(entryId = 13))
        conversation.onAction(ConversationAction.Replay(entryId = 99))
        runCurrent()
        assertEquals(expected = 4, actual = replays().size)

        // A refused replay shows its reason at the entry, until the next replay.
        app.link.rpcAnswer = { call ->
            if (call.method == RpcMethod.Replay) RpcOutcome.Error(code = 2006, message = "unknown entry") else null
        }
        conversation.onAction(ConversationAction.Replay(entryId = 11))
        runCurrent()
        assertNull(actual = state().replay)
        assertEquals(expected = ReplayFailure(entryId = 11, message = "unknown entry"), actual = state().replayFailure)
        app.link.rpcAnswer = { null }
        conversation.onAction(ConversationAction.Replay(entryId = 11))
        runCurrent()
        assertNull(actual = state().replayFailure)

        // With the voice off and during a call there is no replay.
        conversation.onAction(ConversationAction.SetVoice(on = false))
        runCurrent()
        assertFalse(actual = state().canReplay)
        val sent: Int = replays().size
        conversation.onAction(ConversationAction.Replay(entryId = 12))
        runCurrent()
        assertEquals(expected = sent, actual = replays().size)
    }

    @Test
    fun anEntryThatWasNotSentShowsEachTextOfTheModelsOneTime() = runTest {
        assertEquals(
            expected = "Heard: \"I'll get this.\" or \"Audio test.\"",
            actual = heardText(text = "I'll get this. / Audio test.", original = "Audio test."),
        )
        assertEquals(expected = "Heard: \"Yes.\"", actual = heardText(text = "Yes. / Yes.", original = "Yes."))
        assertEquals(expected = "Heard: \"Mumble\"", actual = heardText(text = "Mumble", original = null))
        assertEquals(expected = "Heard: \"Yes.\" or \"Tak.\"", actual = heardText(text = "Yes. / Tak.", original = null))
        // No part is the original text, or a part is empty: the split is not safe.
        assertEquals(
            expected = "Heard: \"Take 1 / 2 of it. / Take half.\"",
            actual = heardText(text = "Take 1 / 2 of it. / Take half.", original = "Take 1 / 2 of it."),
        )
        assertEquals(expected = "Heard: \"Yes. /\"", actual = heardText(text = "Yes. / ", original = "Yes."))

        val app: TestApp = connected()
        app.link.content(
            json = Examples.entry(seq = 1, kind = "not_sent", text = "I'll get this. / Audio test.", original = "Audio test."),
        )
        app.link.content(json = Examples.entry(seq = 2, kind = "spoken", text = "Yes", original = "Yes."))
        runCurrent()
        val entries = app.core.conversation.state.value.entries
        assertEquals(expected = EntryKind.NotSent, actual = entries[0].kind)
        assertEquals(expected = "Not sent: too short to be sure", actual = entries[0].title)
        assertEquals(expected = "Heard: \"I'll get this.\" or \"Audio test.\"", actual = entries[0].text)
        assertNull(actual = entries[0].original)
        // Another kind keeps its text, its original text and the label of its kind.
        assertNull(actual = entries[1].title)
        assertEquals(expected = "Yes", actual = entries[1].text)
        assertEquals(expected = "Yes.", actual = entries[1].original)
    }

    @Test
    fun aTapOnTheDeviceWithoutAVoiceLinkAsksAgainAndTheVoiceOffKeepsTheList() = runTest {
        val app: TestApp = connected()
        val all = listOf(FakeAudioDevices.speaker, FakeAudioDevices.earpiece, FakeAudioDevices.headset)
        fun state() = app.core.devices.state.value
        // The headset is connected and has no voice link: the call uses the speaker.
        app.audioDevices.set(devices = all, selectedId = "speaker", waitingId = "bt")
        runCurrent()
        assertEquals(expected = listOf(true, false), actual = state().devices.map { it.waiting })
        assertEquals(expected = listOf(false, true), actual = state().devices.map { it.selected })
        // Each tap goes out, also for the device of the choice.
        app.core.devices.onAction(DevicesAction.Select(deviceId = "bt"))
        app.core.devices.onAction(DevicesAction.Select(deviceId = "bt"))
        assertEquals(expected = listOf("bt", "bt"), actual = app.audioDevices.selections)

        // The voice off: the devices and the choice stay in the list, with no mark, and a tap does nothing.
        app.core.session.setVoice(on = false)
        app.audioDevices.off()
        runCurrent()
        assertFalse(actual = state().available)
        assertEquals(expected = listOf("bt", "speaker"), actual = state().devices.map { it.id })
        assertTrue(actual = state().devices.none { it.selected || it.waiting })
        assertEquals(expected = "bt", actual = state().selectedByUser)
        app.core.devices.onAction(DevicesAction.Select(deviceId = "speaker"))
        assertEquals(expected = 2, actual = app.audioDevices.selections.size)

        // The end of the connection clears the list.
        app.core.session.disconnect()
        runCurrent()
        assertEquals(expected = emptyList(), actual = state().devices)
    }

    @Test
    fun theTextFormOfASettingsActionDoesNotHaveItsValue() {
        val action = SettingsAction.Set(key = ConfigKey.Password, value = "example-password")
        assertFalse(actual = action.toString().contains(other = "example-password"))
        assertTrue(actual = action.toString().contains(other = "Password"))
    }
}
