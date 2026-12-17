package io.github.npstash.gustaw.voicecode.core.model

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable(with = SpeechKindSerializer::class)
enum class SpeechKind {
    Reply,
    Notice,
    Message,
    Cue,
    Sound,

    /** A value of the service that the app does not know. The app speaks the text of the item. */
    Unknown,
}

internal object SpeechKindSerializer : FallbackEnumSerializer<SpeechKind>(
    name = "SpeechKind",
    values = mapOf(
        "reply" to SpeechKind.Reply,
        "notice" to SpeechKind.Notice,
        "message" to SpeechKind.Message,
        "cue" to SpeechKind.Cue,
        "sound" to SpeechKind.Sound,
    ),
    fallback = SpeechKind.Unknown,
)

@Serializable
data class SpeechPart(
    val text: String,
    val language: String,
)

@Serializable
data class Sound(
    val number: Int,
    val wav: String,
)

/** One item of the speech topic of the service. */
@Serializable
sealed interface SpeechTopicItem {
    /** The load of the item: the number of the Hello whose answer started it. */
    val load: Int
}

/** One sentence or one sound that the app plays. */
@Serializable
@SerialName("speech")
data class SpeechItem(
    override val load: Int,
    val output: String,
    val index: Int,
    val last: Boolean,
    val kind: SpeechKind,
    val text: String,
    val language: String,
    val parts: List<SpeechPart>,
    val sound: Int? = null,
    /** The ID of the conversation entry that the output speaks again, or null. */
    val replay: Long? = null,
) : SpeechTopicItem

/** The sounds that the service sends at the connect. */
@Serializable
@SerialName("sounds")
data class SoundsItem(
    override val load: Int,
    val sounds: List<Sound>,
) : SpeechTopicItem
