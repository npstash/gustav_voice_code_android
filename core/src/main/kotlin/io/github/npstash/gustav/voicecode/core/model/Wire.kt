package io.github.npstash.gustav.voicecode.core.model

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

/** The place of a content item in the order of its load. */
data class ContentPlace(val load: Int, val seq: Long)

/** Reads and writes the messages of the service as JSON. */
object Wire {
    private val contentTypes: Set<String> =
        setOf(
            "state",
            "entry",
            "speech_timing",
            "history_end",
            "delivery",
            "catalog",
            "command_output",
            "settings",
            "password",
        )

    private val json: Json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
        explicitNulls = true
        classDiscriminator = "type"
    }

    /** Parses a content item of the service. */
    fun parseContent(text: String): Parsed<ContentItem> {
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
        if (type.content !in contentTypes) {
            return Parsed.UnknownType(type = type.content)
        }
        val item: ContentItem = try {
            json.decodeFromJsonElement(ContentItem.serializer(), element)
        } catch (error: SerializationException) {
            return Parsed.Invalid(reason = firstLine(error))
        } catch (error: IllegalArgumentException) {
            return Parsed.Invalid(reason = firstLine(error))
        }
        return Parsed.Item(item = item)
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

    fun loginRequest(request: LoginRequest): String = json.encodeToString(LoginRequest.serializer(), request)

    fun parseLoginResult(text: String): LoginResult? = parseOrNull(text = text, strategy = LoginResult.serializer())

    fun parseLoginError(text: String): LoginError? = parseOrNull(text = text, strategy = LoginError.serializer())

    fun hello(hello: Hello): String = json.encodeToString(Hello.serializer(), hello)

    fun parseWelcome(text: String): Welcome? = parseOrNull(text = text, strategy = Welcome.serializer())

    fun typedCommand(command: TypedCommand): String = json.encodeToString(TypedCommand.serializer(), command)

    fun commandRun(run: CommandRun): String = json.encodeToString(CommandRun.serializer(), run)

    fun replay(replay: Replay): String = json.encodeToString(Replay.serializer(), replay)

    fun settingsRequest(request: SettingsRequest): String = json.encodeToString(SettingsRequest.serializer(), request)

    fun settingChange(change: SettingChange): String = json.encodeToString(SettingChange.serializer(), change)

    fun passwordChange(change: PasswordChange): String = json.encodeToString(PasswordChange.serializer(), change)

    private fun <T> parseOrNull(text: String, strategy: DeserializationStrategy<T>): T? =
        try {
            json.decodeFromString(strategy, text)
        } catch (_: SerializationException) {
            null
        } catch (_: IllegalArgumentException) {
            null
        }

    private fun firstLine(error: Exception): String = error.message.orEmpty().lineSequence().firstOrNull().orEmpty()
}
