package io.github.npstash.gustaw.voicecode.core.model

import kotlinx.serialization.KSerializer
import kotlinx.serialization.descriptors.PrimitiveKind
import kotlinx.serialization.descriptors.PrimitiveSerialDescriptor
import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder

/** The name of a value that the app does not know, when the app writes it. */
const val UNKNOWN_VALUE: String = "unknown"

/**
 * Reads a text value of the service as an enum value. A text that the app does not know gives the
 * fallback value, so that a new value of the service does not make the whole item not valid.
 */
internal abstract class FallbackEnumSerializer<E : Enum<E>>(
    name: String,
    private val values: Map<String, E>,
    private val fallback: E,
) : KSerializer<E> {
    override val descriptor: SerialDescriptor = PrimitiveSerialDescriptor(serialName = name, kind = PrimitiveKind.STRING)

    override fun deserialize(decoder: Decoder): E = values[decoder.decodeString()] ?: fallback

    override fun serialize(encoder: Encoder, value: E) {
        encoder.encodeString(values.entries.firstOrNull { it.value == value }?.key ?: UNKNOWN_VALUE)
    }
}
