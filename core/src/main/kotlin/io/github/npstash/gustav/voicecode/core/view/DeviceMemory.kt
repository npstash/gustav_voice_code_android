package io.github.npstash.gustav.voicecode.core.view

import io.github.npstash.gustav.voicecode.core.ports.AppLog
import io.github.npstash.gustav.voicecode.core.ports.AudioDevice
import io.github.npstash.gustav.voicecode.core.ports.AudioDeviceKind
import io.github.npstash.gustav.voicecode.core.ports.ConfigStore
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json

/** An output device that the app saw one time. `enabled`: the app can use it. */
@Serializable
data class KnownDevice(
    val id: String,
    val name: String,
    val kind: AudioDeviceKind,
    val enabled: Boolean = true,
)

/** Keeps the output devices that the app saw, and if the app can use each of them. The speaker is never off. */
class DeviceMemory(private val store: ConfigStore, private val log: AppLog) {
    private val json: Json = Json { ignoreUnknownKeys = true }

    var devices: List<KnownDevice> = read()
        private set

    /** The IDs of the devices that the app does not use. */
    val disabled: Set<String>
        get() = devices.filter { !it.enabled }.map { it.id }.toSet()

    /** Adds each device that the app did not see before. */
    fun see(connected: List<AudioDevice>) {
        val new: List<KnownDevice> = connected
            .filter { device -> device.kind != AudioDeviceKind.Earpiece && devices.none { it.id == device.id } }
            .map { KnownDevice(id = it.id, name = it.name, kind = it.kind) }
        if (new.isNotEmpty()) {
            write(changed = devices + new)
        }
    }

    fun setEnabled(id: String, enabled: Boolean) {
        write(changed = devices.map { if (it.id == id && canDisable(kind = it.kind)) it.copy(enabled = enabled) else it })
    }

    fun remove(id: String) {
        write(changed = devices.filter { it.id != id })
    }

    private fun write(changed: List<KnownDevice>) {
        if (changed == devices) {
            return
        }
        devices = changed
        val text: String = json.encodeToString(ListSerializer(KnownDevice.serializer()), changed)
        store.writeDevices(text = text)?.let { log.warning(message = "The list of the devices is not written: $it") }
    }

    private fun read(): List<KnownDevice> {
        val text: String = store.readDevices() ?: return emptyList()
        return try {
            json.decodeFromString(ListSerializer(KnownDevice.serializer()), text)
        } catch (_: SerializationException) {
            log.warning(message = "The list of the devices is not valid: it starts empty")
            emptyList()
        }
    }

    companion object {
        fun canDisable(kind: AudioDeviceKind): Boolean = kind != AudioDeviceKind.Speaker
    }
}
