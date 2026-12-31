package io.github.npstash.gustav.voicecode.core.model

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/** The state of the connection of the app. */
enum class ConnectionState {
    Disconnected,
    Connecting,
    Connected,
    Reconnecting,
    Replaced,
    Failed,
}

/** The state of the conversation at the service. */
@Serializable(with = ConversationPhaseSerializer::class)
enum class ConversationPhase {
    Listening,

    /** The service transcribes an utterance and still records speech. */
    Transcribing,
    Working,
    Speaking,

    /** A value of the service that the app does not know. */
    Unknown,
}

internal object ConversationPhaseSerializer : FallbackEnumSerializer<ConversationPhase>(
    name = "ConversationPhase",
    values = mapOf(
        "Listening" to ConversationPhase.Listening,
        "Transcribing" to ConversationPhase.Transcribing,
        "Working" to ConversationPhase.Working,
        "Speaking" to ConversationPhase.Speaking,
    ),
    fallback = ConversationPhase.Unknown,
)

@Serializable(with = AgentStateSerializer::class)
enum class AgentState {
    Idle,
    Working,
    Stopped,

    /** A value of the service that the app does not know. */
    Unknown,
}

internal object AgentStateSerializer : FallbackEnumSerializer<AgentState>(
    name = "AgentState",
    values = mapOf("idle" to AgentState.Idle, "working" to AgentState.Working, "stopped" to AgentState.Stopped),
    fallback = AgentState.Unknown,
)

@Serializable(with = EntryKindSerializer::class)
enum class EntryKind {
    Spoken,
    Typed,
    Reply,
    Notice,

    /** A value of the service that the app does not know. */
    Unknown,
}

internal object EntryKindSerializer : FallbackEnumSerializer<EntryKind>(
    name = "EntryKind",
    values = mapOf(
        "spoken" to EntryKind.Spoken,
        "typed" to EntryKind.Typed,
        "reply" to EntryKind.Reply,
        "notice" to EntryKind.Notice,
    ),
    fallback = EntryKind.Unknown,
)

@Serializable(with = DeliveryResultSerializer::class)
enum class DeliveryResult {
    Waiting,
    Accepted,
    Failed,

    /** A value of the service that the app does not know. */
    Unknown,
}

internal object DeliveryResultSerializer : FallbackEnumSerializer<DeliveryResult>(
    name = "DeliveryResult",
    values = mapOf(
        "waiting" to DeliveryResult.Waiting,
        "accepted" to DeliveryResult.Accepted,
        "failed" to DeliveryResult.Failed,
    ),
    fallback = DeliveryResult.Unknown,
)

@Serializable(with = ChoiceInputSerializer::class)
enum class ChoiceInput {
    None,
    Text,

    /** A value of the service that the app does not know. */
    Unknown,
}

internal object ChoiceInputSerializer : FallbackEnumSerializer<ChoiceInput>(
    name = "ChoiceInput",
    values = mapOf("none" to ChoiceInput.None, "text" to ChoiceInput.Text),
    fallback = ChoiceInput.Unknown,
)

@Serializable
data class AgentChat(
    val id: String,
    val title: String? = null,
    val workspace: String,
)

@Serializable
data class Command(
    val id: String,
    val number: Int,
    val title: String,
)

@Serializable
data class Choice(
    val number: Int,
    val label: String,
    val current: String? = null,
    val note: String? = null,
    val input: ChoiceInput,
)

/**
 * One spoken word of an entry: its characters in the spoken text and in the text of the entry, and its time from
 * the start of the speech of the entry. Each position counts Unicode code points.
 */
@Serializable
data class SpokenWord(
    /** The position of the first character of the word in the spoken text. */
    val start: Int,
    /** The position after the last character of the word in the spoken text. */
    val end: Int,
    /** The position of the first character in the text of the entry. A word of a replacement has the replaced text. */
    @SerialName("text_start") val textStart: Int,
    /** The position after the last character in the text of the entry. */
    @SerialName("text_end") val textEnd: Int,
    @SerialName("start_ms") val startMs: Int,
    @SerialName("end_ms") val endMs: Int,
)

/** One content item of the service. */
@Serializable
sealed interface ContentItem {
    val seq: Long
    val time: String

    /** The load of the item: the number of the Hello whose answer started it. */
    val load: Int
}

@Serializable
@SerialName("state")
data class StateItem(
    override val seq: Long,
    override val time: String,
    override val load: Int,
    val state: ConversationPhase,
    val muted: Boolean,
    /** The ID of the conversation entry that the service speaks again, or that waits for it. */
    val replay: Long? = null,
    val agent: String,
    @SerialName("agent_state") val agentState: AgentState? = null,
    val chat: AgentChat? = null,
    val status: String? = null,
    @SerialName("status_language") val statusLanguage: String? = null,
) : ContentItem

@Serializable
@SerialName("entry")
data class EntryItem(
    override val seq: Long,
    override val time: String,
    override val load: Int,
    val id: Long? = null,
    val kind: EntryKind,
    val text: String,
    val original: String? = null,
    val language: String? = null,
    @SerialName("notice_kind") val noticeKind: String? = null,
    val agent: String,
    val history: Boolean,
    /** The text that the service speaks for a reply, or null: an entry of an earlier service, or not a reply. */
    @SerialName("spoken_text") val spokenText: String? = null,
    /** The words of the spoken text with their times, or null if the service does not send them. */
    @SerialName("spoken_words") val spokenWords: List<SpokenWord>? = null,
) : ContentItem

/** The times of the words of one sentence of a reply. It comes before the sentence plays. */
@Serializable
@SerialName("speech_timing")
data class SpeechTimingItem(
    override val seq: Long,
    override val time: String,
    override val load: Int,
    /** The ID of the conversation entry of the reply. */
    val entry: Long,
    val words: List<SpokenWord>,
) : ContentItem

@Serializable
@SerialName("history_end")
data class HistoryEndItem(
    override val seq: Long,
    override val time: String,
    override val load: Int,
    val count: Int,
) : ContentItem

@Serializable
@SerialName("delivery")
data class DeliveryItem(
    override val seq: Long,
    override val time: String,
    override val load: Int,
    val request: String,
    val result: DeliveryResult,
    val reason: String? = null,
) : ContentItem

@Serializable
@SerialName("catalog")
data class CatalogItem(
    override val seq: Long,
    override val time: String,
    override val load: Int,
    val commands: List<Command>,
) : ContentItem

@Serializable
@SerialName("command_output")
data class CommandOutputItem(
    override val seq: Long,
    override val time: String,
    override val load: Int,
    val request: String,
    val command: String,
    val lines: List<String>,
    val choices: List<Choice>,
) : ContentItem

/** The kind of the value of a user setting. */
@Serializable(with = SettingKindSerializer::class)
enum class SettingKind {
    Choice,
    Text,

    /** A value of the service that the app does not know. */
    Unknown,
}

internal object SettingKindSerializer : FallbackEnumSerializer<SettingKind>(
    name = "SettingKind",
    values = mapOf("choice" to SettingKind.Choice, "text" to SettingKind.Text),
    fallback = SettingKind.Unknown,
)

/** One permitted value of a user setting. */
@Serializable
data class SettingOption(
    val value: String,
    val title: String,
)

/** One setting of the user at the service. */
@Serializable
data class UserSetting(
    val name: String,
    val title: String,
    val kind: SettingKind,
    val value: String,
    val default: String,
    @SerialName("is_default") val isDefault: Boolean,
    val values: List<SettingOption>,
)

/** The user settings after a request. With an error, the service refused the request. */
@Serializable
@SerialName("settings")
data class SettingsItem(
    override val seq: Long,
    override val time: String,
    override val load: Int,
    val request: String,
    val error: String? = null,
    /** Null: the settings did not change. */
    val settings: List<UserSetting>? = null,
) : ContentItem

/** The result of a change of the password. With an error, the password did not change. */
@Serializable
@SerialName("password")
data class PasswordItem(
    override val seq: Long,
    override val time: String,
    override val load: Int,
    val request: String,
    val error: String? = null,
) : ContentItem

/** One change of the connection state. `load` is the load of the last Welcome, or 0 while the session has no load. */
data class ConnectionChange(
    val load: Int = 0,
    val connection: ConnectionState,
    val message: String? = null,
    val username: String? = null,
)
