package io.github.npstash.gustav.voicecode.core

import io.github.npstash.gustav.voicecode.core.model.ConnectionState
import io.github.npstash.gustav.voicecode.core.ports.DisconnectReason
import io.github.npstash.gustav.voicecode.core.ports.LinkEvent
import io.github.npstash.gustav.voicecode.core.ports.RpcMethod
import io.github.npstash.gustav.voicecode.core.ports.RpcOutcome
import io.github.npstash.gustav.voicecode.core.view.ConversationAction
import io.github.npstash.gustav.voicecode.core.view.PasswordState
import io.github.npstash.gustav.voicecode.core.view.ServiceSettingError
import io.github.npstash.gustav.voicecode.core.view.ServiceSettingsAction
import io.github.npstash.gustav.voicecode.core.view.ServiceSettingsLogic
import io.github.npstash.gustav.voicecode.core.view.ServiceSettingsState
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.minutes
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

class ServiceSettingsTest {
    private val change = ServiceSettingsAction.ChangePassword(current = "example-password", new = "example-new", repeated = "example-new")

    private fun TestScope.connected(): TestApp {
        val app = TestApp(scope = this)
        app.core.conversation.onAction(ConversationAction.Connect)
        runCurrent()
        app.link.content(json = Examples.catalog(seq = 1))
        runCurrent()
        assertEquals(expected = ConnectionState.Connected, actual = app.core.conversation.state.value.connection)
        return app
    }

    private fun last(app: TestApp, method: RpcMethod): JsonObject =
        Json.parseToJsonElement(app.link.rpc(method = method).last()).jsonObject

    private fun request(app: TestApp, method: RpcMethod): String =
        last(app = app, method = method).getValue("request").jsonPrimitive.content

    @Test
    fun theSettingsOfTheServiceShowAndChangeOnlyDuringAConnection() = runTest {
        val idle = TestApp(scope = this)
        idle.core.serviceSettings.onAction(ServiceSettingsAction.Refresh)
        idle.core.serviceSettings.onAction(change)
        runCurrent()
        assertEquals(expected = ServiceSettingsState(), actual = idle.core.serviceSettings.state.value)
        assertEquals(expected = emptyList(), actual = idle.link.rpcCalls)

        val app: TestApp = connected()
        val logic: ServiceSettingsLogic = app.core.serviceSettings
        logic.onAction(ServiceSettingsAction.Refresh)
        runCurrent()
        assertTrue(actual = logic.state.value.running)
        app.link.content(json = Examples.settings(seq = 2, request = request(app = app, method = RpcMethod.Settings)))
        runCurrent()
        assertFalse(actual = logic.state.value.running)
        assertEquals(expected = listOf("voice_pair_en", "guard_phrase"), actual = logic.state.value.settings.map { it.name })

        logic.onAction(ServiceSettingsAction.Set(name = "voice_pair_en", value = "en-2"))
        runCurrent()
        assertEquals(expected = "en-2", actual = last(app = app, method = RpcMethod.SetSetting).getValue("value").jsonPrimitive.content)
        app.link.content(
            json = Examples.settings(seq = 3, request = request(app = app, method = RpcMethod.SetSetting), value = "en-2"),
        )
        runCurrent()
        assertEquals(expected = "en-2", actual = logic.state.value.settings.first().value)

        app.core.conversation.onAction(ConversationAction.Disconnect)
        runCurrent()
        assertEquals(expected = ServiceSettingsState(), actual = logic.state.value)
    }

    @Test
    fun aRefusedChangeOfASettingGivesItsReasonAndKeepsTheValues() = runTest {
        val app: TestApp = connected()
        val logic: ServiceSettingsLogic = app.core.serviceSettings
        logic.onAction(ServiceSettingsAction.Refresh)
        runCurrent()
        app.link.content(json = Examples.settings(seq = 2, request = request(app = app, method = RpcMethod.Settings)))
        runCurrent()
        logic.onAction(ServiceSettingsAction.Set(name = "guard_phrase", value = "(go"))
        runCurrent()
        app.link.content(
            json = Examples.settingsError(seq = 3, request = request(app = app, method = RpcMethod.SetSetting), error = "Not valid"),
        )
        runCurrent()
        assertEquals(
            expected = ServiceSettingError(name = "guard_phrase", reason = "Not valid"),
            actual = logic.state.value.error,
        )
        assertEquals(expected = 2, actual = logic.state.value.settings.size)

        app.link.rpcAnswer = { RpcOutcome.Error(code = 1500, message = "No answer") }
        logic.onAction(ServiceSettingsAction.Set(name = "guard_phrase", value = null))
        runCurrent()
        assertEquals(
            expected = ServiceSettingError(name = "guard_phrase", reason = "No answer"),
            actual = logic.state.value.error,
        )
        assertFalse(actual = logic.state.value.running)
    }

    @Test
    fun aNewPasswordGoesToTheServiceThenIntoTheLocalFile() = runTest {
        val app: TestApp = connected()
        val logic: ServiceSettingsLogic = app.core.serviceSettings
        logic.onAction(change.copy(repeated = "example-other"))
        runCurrent()
        assertIs<PasswordState.Refused>(logic.state.value.password)
        assertEquals(expected = 0, actual = app.link.rpc(method = RpcMethod.ChangePassword).size)

        logic.onAction(change)
        runCurrent()
        assertEquals(expected = PasswordState.Running, actual = logic.state.value.password)
        app.link.content(
            json = Examples.password(seq = 2, request = request(app = app, method = RpcMethod.ChangePassword), error = "Too short"),
        )
        runCurrent()
        assertEquals(expected = PasswordState.Refused(reason = "Too short"), actual = logic.state.value.password)
        assertEquals(expected = "example-password", actual = app.core.configuration.load().config.password)

        logic.onAction(change)
        runCurrent()
        app.link.content(json = Examples.password(seq = 3, request = request(app = app, method = RpcMethod.ChangePassword)))
        runCurrent()
        assertEquals(expected = PasswordState.Changed, actual = logic.state.value.password)
        assertEquals(expected = "example-new", actual = app.core.configuration.load().config.password)
        assertFalse(actual = app.core.settings.state.value.pendingConnect)
        logic.onAction(ServiceSettingsAction.PasswordSeen)
        assertEquals(expected = PasswordState.Idle, actual = logic.state.value.password)
        assertTrue(actual = (app.log.warnings + app.log.infos + app.log.debugs).none { "example-" in it })
    }

    @Test
    fun aPasswordThatTheAppCannotStoreAndALostResultGiveAReason() = runTest {
        val app: TestApp = connected()
        val logic: ServiceSettingsLogic = app.core.serviceSettings
        app.configStore.writeFailure = "no space"
        logic.onAction(change)
        runCurrent()
        app.link.content(json = Examples.password(seq = 2, request = request(app = app, method = RpcMethod.ChangePassword)))
        runCurrent()
        val refused: PasswordState = logic.state.value.password
        assertTrue(actual = refused is PasswordState.Refused && "no space" in refused.reason)

        logic.onAction(change)
        advanceTimeBy(delayTime = 1.minutes)
        app.link.emit(event = LinkEvent.Disconnected(reason = DisconnectReason.Other(text = "lost")))
        runCurrent()
        assertTrue(actual = logic.state.value.available)
        assertIs<PasswordState.Refused>(logic.state.value.password)
        assertEquals(expected = 2, actual = logic.state.value.load)
    }
}
