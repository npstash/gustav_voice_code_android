package io.github.npstash.gustaw.voicecode.core.model

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/** The state of the connection of the app. */
@Serializable
enum class ConnectionState {
    Disconnected,
    Connecting,
    Connected,
    Reconnecting,
    Replaced,
    Failed,
}

/** The place where the speech of the replies is made. */
@Serializable
enum class SpeechSide {
    @SerialName("service")
    Service,

    @SerialName("app")
    App,
}

/** The state of the conversation at the service. */
@Serializable(with = ConversationPhaseSerializer::class)
enum class ConversationPhase {
    Listening,
    Working,
    Speaking,

    /** A value of the service that the app does not know. */
    Unknown,
}

internal object ConversationPhaseSerializer : FallbackEnumSerializer<ConversationPhase>(
    name = "ConversationPhase",
    values = mapOf(
        "Listening" to ConversationPhase.Listening,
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
    NotSent,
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
        "not_sent" to EntryKind.NotSent,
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
    val global: Boolean,
)

@Serializable
data class Choice(
    val number: Int,
    val label: String,
    val current: String? = null,
    val note: String? = null,
    val input: ChoiceInput,
)

/** One item of the content channel: a content item of the service, or the connection item of the app. */
@Serializable
sealed interface ContentItem {
    val seq: Long
    val time: String
}

@Serializable
@SerialName("state")
data class StateItem(
    override val seq: Long,
    override val time: String,
    val state: ConversationPhase,
    val muted: Boolean,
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
    val id: Long? = null,
    val kind: EntryKind,
    val text: String,
    val original: String? = null,
    val language: String? = null,
    @SerialName("notice_kind") val noticeKind: String? = null,
    val agent: String,
    val history: Boolean,
) : ContentItem

@Serializable
@SerialName("history_end")
data class HistoryEndItem(
    override val seq: Long,
    override val time: String,
    val count: Int,
) : ContentItem

@Serializable
@SerialName("delivery")
data class DeliveryItem(
    override val seq: Long,
    override val time: String,
    val request: String,
    val result: DeliveryResult,
    val reason: String? = null,
) : ContentItem

@Serializable
@SerialName("catalog")
data class CatalogItem(
    override val seq: Long,
    override val time: String,
    val commands: List<Command>,
) : ContentItem

@Serializable
@SerialName("command_output")
data class CommandOutputItem(
    override val seq: Long,
    override val time: String,
    val request: String,
    val command: String,
    val lines: List<String>,
    val choices: List<Choice>,
) : ContentItem

/** The item of the app for each change of the connection state. It is not from the service: `seq` is 0. */
@Serializable
@SerialName("app.connection")
data class ConnectionItem(
    override val seq: Long = 0,
    override val time: String,
    val connection: ConnectionState,
    val message: String? = null,
    val user: String? = null,
    val administrator: Boolean? = null,
    @SerialName("speech_side") val speechSide: SpeechSide? = null,
) : ContentItem
