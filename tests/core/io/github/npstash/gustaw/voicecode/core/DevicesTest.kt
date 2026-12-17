package io.github.npstash.gustaw.voicecode.core

import io.github.npstash.gustaw.voicecode.core.ports.AudioInput
import io.github.npstash.gustaw.voicecode.core.view.DeviceSetting
import io.github.npstash.gustaw.voicecode.core.view.DevicesAction
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest

class DevicesTest {
    @Test
    fun theAppKeepsTheDevicesThatItSawAndTheUserSwitchesThemOffOrRemovesThem() = runTest {
        val app = TestApp(scope = this)
        val logic = app.core.devices
        fun known(): List<DeviceSetting> = logic.state.value.known
        app.audioDevices.offered.value =
            listOf(FakeAudioDevices.speaker, FakeAudioDevices.earpiece, FakeAudioDevices.aid, FakeAudioDevices.headset)
        runCurrent()
        assertEquals(expected = listOf("bt", "aid", "speaker"), actual = known().map { it.id })
        assertTrue(actual = known().all { it.enabled && it.connected })

        logic.onAction(DevicesAction.SetEnabled(deviceId = "bt", enabled = false))
        assertEquals(expected = setOf("bt"), actual = app.audioDevices.off)
        // The speaker is the last choice: it stays on. A connected device stays in the list.
        logic.onAction(DevicesAction.SetEnabled(deviceId = "speaker", enabled = false))
        logic.onAction(DevicesAction.Remove(deviceId = "bt"))
        assertEquals(expected = listOf(false, true, true), actual = known().map { it.enabled })

        // Without the headset, the app still knows it and its setting, also after a new start.
        app.audioDevices.offered.value = listOf(FakeAudioDevices.speaker)
        runCurrent()
        assertEquals(expected = listOf(false, false, true), actual = known().map { it.connected })
        val later = TestApp(scope = this)
        later.configStore.devices = app.configStore.devices
        val started = later.core.devices
        runCurrent()
        assertEquals(expected = listOf(false, true, true), actual = started.state.value.known.map { it.enabled })
        assertEquals(expected = setOf("bt"), actual = later.audioDevices.off)

        // Now it can be removed. It comes back with a new connection, and the app uses it.
        logic.onAction(DevicesAction.Remove(deviceId = "bt"))
        logic.onAction(DevicesAction.Remove(deviceId = "speaker"))
        assertEquals(expected = listOf("aid", "speaker"), actual = known().map { it.id })
        assertEquals(expected = emptySet(), actual = app.audioDevices.off)
        app.audioDevices.offered.value = listOf(FakeAudioDevices.speaker, FakeAudioDevices.headset)
        runCurrent()
        assertTrue(actual = known().first { it.id == "bt" }.enabled)
    }

    @Test
    fun aStoredListThatIsNotValidStartsEmpty() = runTest {
        val app = TestApp(scope = this)
        app.configStore.devices = "{ not a list"
        runCurrent()
        assertEquals(expected = emptyList(), actual = app.core.devices.state.value.known)
        assertEquals(expected = 1, actual = app.log.warnings.size)
    }

    @Test
    fun aHeadsetInUseBringsItsOwnMicrophone() = runTest {
        val app = TestApp(scope = this)
        val logic = app.core.devices
        logic.onAction(DevicesAction.SelectInput(input = AudioInput.Phone))
        assertEquals(expected = AudioInput.Automatic, actual = logic.state.value.input)
        app.audioDevices.set(devices = listOf(FakeAudioDevices.speaker, FakeAudioDevices.aid, FakeAudioDevices.headset), selectedId = "bt")
        runCurrent()
        assertEquals(expected = listOf("bt", "aid", "speaker"), actual = logic.state.value.devices.map { it.id })
        assertEquals(expected = "Car", actual = logic.state.value.ownMicrophone?.name)
        // A hearing aid has no microphone for the app: the choice of the user applies.
        logic.onAction(DevicesAction.Select(deviceId = "aid"))
        logic.onAction(DevicesAction.SelectInput(input = AudioInput.Phone))
        runCurrent()
        assertNull(actual = logic.state.value.ownMicrophone)
        assertEquals(expected = AudioInput.Phone, actual = logic.state.value.input)
        assertFalse(actual = logic.state.value.automatic)
    }
}
