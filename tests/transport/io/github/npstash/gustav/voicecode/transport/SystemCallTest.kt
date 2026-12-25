package io.github.npstash.gustav.voicecode.transport

import android.telecom.CallEndpoint
import io.github.npstash.gustav.voicecode.core.ports.AudioDeviceKind
import kotlin.test.Test
import kotlin.test.assertEquals

class SystemCallTest {
    private val car: CallDevice = CallDevice(id = "Bluetooth:CAR", names = setOf("CAR", "My car"))

    private fun kind(name: String, type: Int): AudioDeviceKind? =
        endpointKind(name = name, type = type, wanted = car, hearingAids = setOf("Aids"))

    @Test
    fun onlyTheDeviceThatTheAppAskedForIsTheBluetoothRoute() {
        assertEquals(expected = AudioDeviceKind.Bluetooth, actual = kind(name = "CAR", type = CallEndpoint.TYPE_BLUETOOTH))
        assertEquals(expected = AudioDeviceKind.Bluetooth, actual = kind(name = "My car", type = CallEndpoint.TYPE_BLUETOOTH))
        assertEquals(expected = AudioDeviceKind.HearingAid, actual = kind(name = "Aids", type = CallEndpoint.TYPE_BLUETOOTH))
        assertEquals(expected = null, actual = kind(name = "Headset", type = CallEndpoint.TYPE_BLUETOOTH))
        assertEquals(expected = AudioDeviceKind.Speaker, actual = kind(name = "CAR", type = CallEndpoint.TYPE_SPEAKER))
        assertEquals(expected = AudioDeviceKind.Earpiece, actual = kind(name = "Phone", type = CallEndpoint.TYPE_EARPIECE))
        assertEquals(expected = AudioDeviceKind.Wired, actual = kind(name = "Wired", type = CallEndpoint.TYPE_WIRED_HEADSET))
        assertEquals(expected = null, actual = kind(name = "Other", type = CallEndpoint.TYPE_STREAMING))
    }
}
