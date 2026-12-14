package io.github.npstash.gustaw.voicecode.core.model

import kotlinx.serialization.DeserializationStrategy
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/** The result of the parse of one message. */
sealed interface Parsed<out T> {
    data class Item<T>(val item: T) : Parsed<T>

    /** The message has a type that the app does not know. */
    data class UnknownType(val type: String) : Parsed<Nothing>

    /** The message does not agree with its schema. */
    data class Invalid(val reason: String) : Parsed<Nothing>
}

/** Reads and writes the messages of the service as JSON. */
object Wire {
    private val contentTypes: Set<String> =
        setOf("state", "entry", "history_end", "delivery", "catalog", "command_output", "app.connection")
    private val speechTypes: Set<String> = setOf("speech", "sounds")

    private val json: Json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
        explicitNulls = true
        classDiscriminator = "type"
    }

    fun parseContent(text: String): Parsed<ContentItem> =
        parseTyped(text = text, types = contentTypes, strategy = ContentItem.serializer())

    fun parseSpeech(text: String): Parsed<SpeechTopicItem> =
        parseTyped(text = text, types = speechTypes, strategy = SpeechTopicItem.serializer())

    fun content(item: ContentItem): String = json.encodeToString(ContentItem.serializer(), item)

    fun speech(item: SpeechTopicItem): String = json.encodeToString(SpeechTopicItem.serializer(), item)

    fun loginRequest(request: LoginRequest): String = json.encodeToString(LoginRequest.serializer(), request)

    fun parseLoginResult(text: String): LoginResult? = parseOrNull(text = text, strategy = LoginResult.serializer())

    fun parseLoginError(text: String): LoginError? = parseOrNull(text = text, strategy = LoginError.serializer())

    fun hello(hello: Hello): String = json.encodeToString(Hello.serializer(), hello)

    fun parseWelcome(text: String): Welcome? = parseOrNull(text = text, strategy = Welcome.serializer())

    fun typedCommand(command: TypedCommand): String = json.encodeToString(TypedCommand.serializer(), command)

    fun commandRun(run: CommandRun): String = json.encodeToString(CommandRun.serializer(), run)

    fun playbackReport(report: PlaybackReport): String = json.encodeToString(PlaybackReport.serializer(), report)

    private fun <T> parseOrNull(text: String, strategy: DeserializationStrategy<T>): T? =
        try {
            json.decodeFromString(strategy, text)
        } catch (_: SerializationException) {
            null
        } catch (_: IllegalArgumentException) {
            null
        }

    private fun <T> parseTyped(text: String, types: Set<String>, strategy: DeserializationStrategy<T>): Parsed<T> {
        val element: JsonElement = try {
            json.parseToJsonElement(text)
        } catch (_: SerializationException) {
            return Parsed.Invalid(reason = "not JSON")
        }
        if (element !is JsonObject) {
            return Parsed.Invalid(reason = "not a JSON object")
        }
        val type: JsonElement? = element["type"]
        if (type !is JsonPrimitive || !type.isString) {
            return Parsed.Invalid(reason = "no type")
        }
        if (type.content !in types) {
            return Parsed.UnknownType(type = type.content)
        }
        return try {
            Parsed.Item(item = json.decodeFromJsonElement(strategy, element))
        } catch (error: SerializationException) {
            Parsed.Invalid(reason = firstLine(error))
        } catch (error: IllegalArgumentException) {
            Parsed.Invalid(reason = firstLine(error))
        }
    }

    private fun firstLine(error: Exception): String = error.message.orEmpty().lineSequence().firstOrNull().orEmpty()
}
