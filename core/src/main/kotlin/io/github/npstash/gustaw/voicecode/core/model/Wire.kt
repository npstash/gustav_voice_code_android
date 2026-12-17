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

/** What the app knows of a speech item that it cannot play. */
data class BrokenSpeech(val load: Int, val output: String, val index: Int, val last: Boolean)

/** The place of a content item in the order of its load. */
data class ContentPlace(val load: Int, val seq: Long)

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

    /** Parses a content item of the service. The item keeps the text, so that a receiver can get it unchanged. */
    fun parseContent(text: String): Parsed<ContentItem> {
        val parsed: Parsed<ContentItem> =
            parseTyped(text = text, types = contentTypes, strategy = ContentItem.serializer())
        if (parsed is Parsed.Item) {
            keepSource(item = parsed.item, text = text)
        }
        return parsed
    }

    /** The place of a content item that the app cannot use, or null if the text does not have it. */
    fun contentPlace(text: String): ContentPlace? {
        val element: JsonObject = jsonObject(text = text) ?: return null
        val load: Int = number(element = element, key = "load")?.toIntOrNull() ?: return null
        val seq: Long = number(element = element, key = "seq")?.toLongOrNull() ?: return null
        return ContentPlace(load = load, seq = seq)
    }

    private fun jsonObject(text: String): JsonObject? = try {
        json.parseToJsonElement(text) as? JsonObject
    } catch (_: SerializationException) {
        null
    }

    private fun number(element: JsonObject, key: String): String? =
        (element[key] as? JsonPrimitive)?.takeIf { !it.isString }?.content

    private fun keepSource(item: ContentItem, text: String) {
        when (item) {
            is StateItem -> item.source = text
            is EntryItem -> item.source = text
            is HistoryEndItem -> item.source = text
            is DeliveryItem -> item.source = text
            is CatalogItem -> item.source = text
            is CommandOutputItem -> item.source = text
            is ConnectionItem -> Unit
        }
    }

    fun parseSpeech(text: String): Parsed<SpeechTopicItem> =
        parseTyped(text = text, types = speechTypes, strategy = SpeechTopicItem.serializer())

    /**
     * The output, the index and the mark `last` of a speech item that is not valid, if the text has them.
     * The app reports such an item as failed, so that the service does not wait for it.
     */
    fun brokenSpeech(text: String): BrokenSpeech? {
        val element: JsonObject = jsonObject(text = text) ?: return null
        val type: JsonPrimitive? = element["type"] as? JsonPrimitive
        val output: JsonPrimitive? = element["output"] as? JsonPrimitive
        val index: Int? = number(element = element, key = "index")?.toIntOrNull()
        val load: Int? = number(element = element, key = "load")?.toIntOrNull()
        if (type?.content != "speech" || output == null || !output.isString || index == null || load == null) {
            return null
        }
        return BrokenSpeech(
            load = load,
            output = output.content,
            index = index,
            last = (element["last"] as? JsonPrimitive)?.content == "true",
        )
    }

    /** The JSON of the item: the text of the service if the item came from it, else the text that the app writes. */
    fun content(item: ContentItem): String = item.source ?: encodeContent(item = item)

    /** The JSON that the app writes for the item. A value that the app does not know is written as `unknown`. */
    fun encodeContent(item: ContentItem): String = json.encodeToString(ContentItem.serializer(), item)

    fun speech(item: SpeechTopicItem): String = json.encodeToString(SpeechTopicItem.serializer(), item)

    fun loginRequest(request: LoginRequest): String = json.encodeToString(LoginRequest.serializer(), request)

    fun parseLoginResult(text: String): LoginResult? = parseOrNull(text = text, strategy = LoginResult.serializer())

    fun parseLoginError(text: String): LoginError? = parseOrNull(text = text, strategy = LoginError.serializer())

    fun hello(hello: Hello): String = json.encodeToString(Hello.serializer(), hello)

    fun parseWelcome(text: String): Welcome? = parseOrNull(text = text, strategy = Welcome.serializer())

    fun typedCommand(command: TypedCommand): String = json.encodeToString(TypedCommand.serializer(), command)

    fun commandRun(run: CommandRun): String = json.encodeToString(CommandRun.serializer(), run)

    fun playbackReport(report: PlaybackReport): String = json.encodeToString(PlaybackReport.serializer(), report)

    fun hold(hold: Hold): String = json.encodeToString(Hold.serializer(), hold)

    fun replay(replay: Replay): String = json.encodeToString(Replay.serializer(), replay)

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
