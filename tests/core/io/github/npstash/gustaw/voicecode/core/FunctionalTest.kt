package io.github.npstash.gustaw.voicecode.core

import io.github.npstash.gustaw.voicecode.core.channel.toJson
import io.github.npstash.gustaw.voicecode.core.config.ConfigKey
import io.github.npstash.gustaw.voicecode.core.model.ConnectionState
import io.github.npstash.gustaw.voicecode.core.model.ContentItem
import io.github.npstash.gustaw.voicecode.core.ports.PermissionAnswer
import io.github.npstash.gustaw.voicecode.core.ports.RpcMethod
import io.github.npstash.gustaw.voicecode.core.view.CommandsAction
import io.github.npstash.gustaw.voicecode.core.view.CommandsState
import io.github.npstash.gustaw.voicecode.core.view.ConversationAction
import io.github.npstash.gustaw.voicecode.core.view.ConversationState
import io.github.npstash.gustaw.voicecode.core.view.DeliveryStage
import io.github.npstash.gustaw.voicecode.core.view.SettingsAction
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.jsonObject

/** The requirements of the app, through the logic of `core` with a fake of each port. */
class FunctionalTest {
    private fun TestScope.connect(app: TestApp) {
        app.core.conversation.onAction(ConversationAction.Connect)
        runCurrent()
        assertEquals(expected = ConnectionState.Connected, actual = app.core.conversation.state.value.connection)
    }

    private fun startItems(app: TestApp) {
        app.link.content(json = Examples.catalog(seq = 1))
        app.link.content(json = Examples.state(seq = 2))
        app.link.content(json = Examples.entry(seq = 3, kind = "spoken", text = "What is the date", history = true))
        app.link.content(json = Examples.entry(seq = 4, text = "It is Monday", history = true))
        app.link.content(json = Examples.historyEnd(seq = 5, count = 2))
    }

    private fun json(text: String): JsonElement = Json.parseToJsonElement(text)

    @Test
    fun connectShowsTheStartItemsAndDisconnectClearsTheViews() = runTest {
        val app = TestApp(scope = this)
        connect(app = app)
        assertTrue(actual = app.foreground.running)
        startItems(app = app)
        runCurrent()
        assertEquals(
            expected = listOf("What is the date", "It is Monday"),
            actual = app.core.conversation.state.value.entries.map { it.text },
        )
        assertEquals(expected = 3, actual = app.core.commands.state.value.commands.size)
        assertTrue(actual = app.core.conversation.state.value.micOn)

        app.core.conversation.onAction(ConversationAction.Disconnect)
        runCurrent()
        assertFalse(actual = app.foreground.running)
        assertEquals(expected = "leave", actual = app.link.calls.last())
        assertEquals(expected = ConversationState(), actual = app.core.conversation.state.value)
        assertEquals(expected = CommandsState(), actual = app.core.commands.state.value)
        // The app stored no content: the configuration file is the only file that it writes.
        assertEquals(expected = 0, actual = app.configStore.writes)
    }

    @Test
    fun theMicrophoneSwitchMutesTheTrackAndKeepsTheConnection() = runTest {
        val app = TestApp(scope = this)
        connect(app = app)
        assertEquals(expected = listOf(false), actual = app.link.muted)

        app.core.conversation.onAction(ConversationAction.SetMic(on = false))
        runCurrent()
        assertFalse(actual = app.core.conversation.state.value.micOn)
        app.link.content(json = Examples.state(seq = 1, muted = true))
        runCurrent()
        assertFalse(actual = app.core.conversation.state.value.micOn)
        app.core.conversation.onAction(ConversationAction.SetMic(on = true))
        runCurrent()
        assertEquals(expected = listOf(false, true, false), actual = app.link.muted)
        assertTrue(actual = app.core.conversation.state.value.micOn)
        assertEquals(expected = ConnectionState.Connected, actual = app.core.conversation.state.value.connection)
        assertEquals(expected = 1, actual = app.link.count(call = "join"))
        assertEquals(expected = 0, actual = app.link.count(call = "leave"))

        // A closed voice gate also mutes the track.
        app.gate.open.value = false
        runCurrent()
        assertEquals(expected = true, actual = app.link.muted.last())

        // After a new connect the microphone is on.
        app.gate.open.value = true
        app.core.conversation.onAction(ConversationAction.SetMic(on = false))
        app.core.conversation.onAction(ConversationAction.Disconnect)
        runCurrent()
        connect(app = app)
        assertTrue(actual = app.core.conversation.state.value.micOn)
        assertEquals(expected = false, actual = app.link.muted.last())
    }

    @Test
    fun aTypedCommandGoesOutAndShowsItsDelivery() = runTest {
        val app = TestApp(scope = this)
        connect(app = app)
        startItems(app = app)
        runCurrent()
        app.core.conversation.onAction(ConversationAction.SendTyped(text = "run the tests"))
        runCurrent()
        val call = json(text = app.link.rpc(method = RpcMethod.Typed).single()).jsonObject
        assertEquals(expected = setOf("request", "text"), actual = call.keys)
        assertEquals(expected = "\"run the tests\"", actual = call.getValue("text").toString())
        val request: String = call.getValue("request").toString().trim('"')
        assertTrue(actual = request.length in 1..64)
        assertEquals(
            expected = DeliveryStage.Sending,
            actual = app.core.conversation.state.value.entries.last().delivery?.stage,
        )

        app.link.content(json = Examples.entry(seq = 6, kind = "typed", text = "run the tests"))
        app.link.content(json = Examples.delivery(seq = 7, request = request, result = "waiting"))
        runCurrent()
        assertEquals(
            expected = DeliveryStage.Waiting,
            actual = app.core.conversation.state.value.entries.last().delivery?.stage,
        )
        app.link.content(json = Examples.delivery(seq = 8, request = request, result = "accepted"))
        app.link.content(json = Examples.entry(seq = 9, text = "All tests pass"))
        runCurrent()
        val entries = app.core.conversation.state.value.entries
        assertEquals(expected = 4, actual = entries.size)
        assertEquals(expected = DeliveryStage.Accepted, actual = entries[2].delivery?.stage)
        assertEquals(expected = "All tests pass", actual = entries[3].text)
    }

    @Test
    fun theSpeechSideOfTheConfigurationGoesIntoHello() = runTest {
        val app = TestApp(scope = this)
        connect(app = app)
        assertEquals(
            expected = "\"service\"",
            actual = json(text = app.link.rpc(method = RpcMethod.Hello).last()).jsonObject.getValue("speech_side").toString(),
        )
        // With the speech side service, the app plays no speech item.
        app.link.speech(json = Examples.speech(output = "o0", index = 0, last = true, text = "Not for the app."))
        advanceTimeBy(delayTime = 1.seconds)
        runCurrent()
        assertEquals(expected = emptyList(), actual = app.speechEngine.spoken)
        assertEquals(expected = emptyList(), actual = app.link.rpc(method = RpcMethod.Playback))

        // A change applies at the next connect.
        app.core.settings.onAction(SettingsAction.Set(key = ConfigKey.SpeechSide, value = "app"))
        assertEquals(expected = 1, actual = app.link.rpc(method = RpcMethod.Hello).size)
        app.core.conversation.onAction(ConversationAction.Disconnect)
        runCurrent()
        connect(app = app)
        assertEquals(
            expected = "\"app\"",
            actual = json(text = app.link.rpc(method = RpcMethod.Hello).last()).jsonObject.getValue("speech_side").toString(),
        )
    }

    @Test
    fun withTheSpeechSideAppTheAppPlaysTheItemsAndReportsThem() = runTest {
        val app = TestApp(scope = this)
        app.core.settings.onAction(SettingsAction.Set(key = ConfigKey.SpeechSide, value = "app"))
        connect(app = app)
        startItems(app = app)
        app.link.speech(json = Examples.SOUNDS)
        app.link.speech(json = Examples.sound(output = "s1", number = 1))
        val parts = """[{"text": "Plik ", "language": "pl"}, {"text": "README", "language": "en"}]"""
        app.link.speech(
            json = Examples.speech(output = "o1", index = 0, last = false, text = "Plik README", language = "pl", parts = parts),
        )
        app.link.speech(json = Examples.speech(output = "o1", index = 1, last = true, text = "Done."))
        advanceTimeBy(delayTime = 10.seconds)
        runCurrent()

        assertEquals(expected = setOf(1, 2, 3), actual = app.soundPlayer.loaded.keys)
        assertEquals(expected = listOf(1), actual = app.soundPlayer.played)
        assertEquals(expected = listOf("pl:Plik ", "en:README", "en:Done."), actual = app.speechEngine.spoken)
        assertEquals(
            expected = listOf(
                """{"output":"s1","index":0,"event":"started"}""",
                """{"output":"s1","index":0,"event":"ended"}""",
                """{"output":"o1","index":0,"event":"started"}""",
                """{"output":"o1","index":0,"event":"ended"}""",
                """{"output":"o1","index":1,"event":"started"}""",
                """{"output":"o1","index":1,"event":"ended"}""",
            ),
            actual = app.link.rpc(method = RpcMethod.Playback),
        )

        // A disconnect stops the speech and drops the items that wait.
        app.link.speech(json = Examples.speech(output = "o2", index = 0, last = false, text = "Long one."))
        app.link.speech(json = Examples.speech(output = "o2", index = 1, last = true, text = "Never spoken."))
        runCurrent()
        app.core.conversation.onAction(ConversationAction.Disconnect)
        advanceTimeBy(delayTime = 10.seconds)
        runCurrent()
        // The disconnect stops the speech and ends the speech engine.
        assertEquals(expected = listOf("stop", "shutdown"), actual = app.speechEngine.spoken.takeLast(2))
        assertFalse(actual = "en:Never spoken." in app.speechEngine.spoken)
    }

    @Test
    fun aSecondReceiverGetsTheItemsOfTheScreenInTheSameOrder() = runTest {
        val app = TestApp(scope = this)
        val first = ListReceiver()
        app.core.contentChannel.register(receiver = first)
        connect(app = app)
        startItems(app = app)
        runCurrent()

        // The second receiver registers during the connection.
        val second = ListReceiver()
        app.core.contentChannel.register(receiver = second)
        app.link.content(json = Examples.entry(seq = 6, text = "A new reply"))
        app.link.content(json = Examples.state(seq = 7, state = "Speaking"))
        runCurrent()

        val expected: List<ContentItem> = first.items.dropWhile { it.seq == 0L && first.items.indexOf(it) == 0 }
        assertEquals(expected = 8, actual = second.items.size)
        assertEquals(expected = expected, actual = second.items)
        assertEquals(expected = "app.connection", actual = json(text = second.items.first().toJson()).jsonObject.getValue("type").toString().trim('"'))
        assertEquals(
            expected = json(text = Examples.entry(seq = 6, text = "A new reply")),
            actual = json(text = second.items[6].toJson()),
        )
        assertEquals(
            expected = app.core.conversation.state.value.entries.map { it.text },
            actual = listOf("What is the date", "It is Monday", "A new reply"),
        )
    }

    @Test
    fun theAppAsksForThePermissionsAndConnectsWithoutAFunctionThatTheUserRefused() = runTest {
        val refused = TestApp(scope = this)
        refused.permissions.answer = PermissionAnswer(recordAudio = false, notifications = true, bluetooth = true)
        refused.core.conversation.onAction(ConversationAction.Connect)
        runCurrent()
        assertEquals(expected = 1, actual = refused.permissions.requests)
        assertEquals(expected = ConnectionState.Failed, actual = refused.core.conversation.state.value.connection)
        assertEquals(
            expected = "No permission to record audio",
            actual = refused.core.conversation.state.value.connectionMessage,
        )
        assertEquals(expected = emptyList(), actual = refused.link.calls)
        assertFalse(actual = refused.foreground.running)

        val partly = TestApp(scope = this)
        partly.permissions.answer = PermissionAnswer(recordAudio = true, notifications = true, bluetooth = false)
        connect(app = partly)
        assertEquals(expected = 1, actual = partly.permissions.requests)
        assertEquals(
            expected = "No permission for Bluetooth devices",
            actual = partly.core.conversation.state.value.connectionMessage,
        )
    }

    @Test
    fun theViewCommandsRunsACommandOfTheServiceAndShowsItsOutput() = runTest {
        val app = TestApp(scope = this)
        app.link.administrator = false
        connect(app = app)
        assertEquals(expected = emptyList(), actual = app.core.commands.state.value.commands)
        startItems(app = app)
        runCurrent()
        // The user is not an administrator: no global command.
        assertEquals(expected = listOf("Status", "Agent"), actual = app.core.commands.state.value.commands.map { it.title })

        app.core.commands.onAction(CommandsAction.Run(commandId = "agent"))
        runCurrent()
        val request: String = app.core.commands.state.value.running.orEmpty()
        app.link.content(json = Examples.commandOutput(seq = 6, request = request))
        runCurrent()
        val output = app.core.commands.state.value.output
        assertEquals(expected = listOf("Current agent: claude"), actual = output?.lines)
        assertEquals(expected = listOf("Back", "codex", "Model"), actual = output?.choices?.map { it.label })
        assertEquals(expected = "Applies to a new chat", actual = output?.choices?.last()?.note)

        app.core.commands.onAction(CommandsAction.Choose(number = 2, value = "fast"))
        runCurrent()
        val run = json(text = app.link.rpc(method = RpcMethod.Run).last()).jsonObject
        assertEquals(expected = "\"agent\"", actual = run.getValue("command").toString())
        assertEquals(expected = "2", actual = run.getValue("choice").toString())
        assertEquals(expected = "\"fast\"", actual = run.getValue("value").toString())

        // The view starts empty at each connect.
        app.core.conversation.onAction(ConversationAction.Disconnect)
        runCurrent()
        connect(app = app)
        assertEquals(expected = CommandsState(available = true, load = 2), actual = app.core.commands.state.value)
    }

    @Test
    fun aSpeechItemThatIsNotValidGetsTheReportFailed() = runTest {
        val app = TestApp(scope = this)
        app.core.settings.onAction(SettingsAction.Set(key = ConfigKey.SpeechSide, value = "app"))
        connect(app = app)
        // The item has no parts: the app cannot play it. The service still waits for its report.
        app.link.speech(json = """{"type": "speech", "load": 1, "output": "o1", "index": 0, "last": true, "kind": "reply"}""")
        app.link.speech(json = Examples.speech(output = "o2", index = 0, last = true, text = "Next."))
        advanceTimeBy(delayTime = 1.seconds)
        runCurrent()
        assertEquals(
            expected = listOf(
                """{"output":"o1","index":0,"event":"failed"}""",
                """{"output":"o2","index":0,"event":"started"}""",
                """{"output":"o2","index":0,"event":"ended"}""",
            ),
            actual = app.link.rpc(method = RpcMethod.Playback),
        )
    }
}
