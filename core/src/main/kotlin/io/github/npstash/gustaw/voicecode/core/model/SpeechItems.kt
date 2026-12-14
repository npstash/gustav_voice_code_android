package io.github.npstash.gustaw.voicecode.core.model

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
enum class SpeechKind {
    @SerialName("reply")
    Reply,

    @SerialName("notice")
    Notice,

    @SerialName("message")
    Message,

    @SerialName("cue")
    Cue,

    @SerialName("sound")
    Sound,
}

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
sealed interface SpeechTopicItem

/** One sentence or one sound that the app plays. */
@Serializable
@SerialName("speech")
data class SpeechItem(
    val output: String,
    val index: Int,
    val last: Boolean,
    val kind: SpeechKind,
    val text: String,
    val language: String,
    val parts: List<SpeechPart>,
    val sound: Int? = null,
) : SpeechTopicItem

/** The sounds that the service sends at the connect. */
@Serializable
@SerialName("sounds")
data class SoundsItem(
    val sounds: List<Sound>,
) : SpeechTopicItem
