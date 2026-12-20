package io.github.npstash.gustav.voicecode.core.config

import io.github.npstash.gustav.voicecode.core.ports.ConfigStore
import io.github.npstash.gustav.voicecode.core.ports.LocalText
import java.net.URI
import java.net.URISyntaxException
import kotlin.time.Duration
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.doubleOrNull

/** The keys of the configuration files. */
enum class ConfigKey(val wireName: String, val secret: Boolean = false) {
    ServiceUrl(wireName = "service_url"),
    User(wireName = "user"),
    Password(wireName = "password", secret = true),
    LoginTimeoutS(wireName = "login_timeout_s"),
    RejoinIntervalS(wireName = "rejoin_interval_s"),
    ChatEntriesMax(wireName = "chat_entries_max"),
    Background(wireName = "background"),
    GuardEnabled(wireName = "guard_enabled"),
    GuardPhrase(wireName = "guard_phrase"),
    VoiceIdleTimeoutMin(wireName = "voice_idle_timeout_min"),
    VoiceOffTimeoutMin(wireName = "voice_off_timeout_min"),
    BackgroundTimeMaxMin(wireName = "background_time_max_min"),
}

/** The backgrounds of the view Conversation. */
val BACKGROUNDS: List<String> = listOf("flames", "plain")

/** The values of the guard: the configuration of the service, on or off. */
const val GUARD_SERVICE: String = "service"
val GUARD_CHOICES: List<String> = listOf(GUARD_SERVICE, "on", "off")

/** The keys whose change applies at once, without a new connect. */
val LIVE_KEYS: Set<ConfigKey> = setOf(
    ConfigKey.Background,
    ConfigKey.GuardEnabled,
    ConfigKey.GuardPhrase,
    ConfigKey.VoiceIdleTimeoutMin,
    ConfigKey.VoiceOffTimeoutMin,
    ConfigKey.BackgroundTimeMaxMin,
)

/**
 * Tells why the text is not a valid guard phrase, or null if it is valid. The phrase uses the syntax of Python: the
 * check reads its named groups in the syntax of Java.
 */
fun guardPhraseProblem(text: String): String? {
    val java: String = text.replace("(?P<", "(?<").replace(Regex("""\(\?P=(\w+)\)""")) { "\\k<${it.groupValues[1]}>" }
    return try {
        Regex(pattern = java)
        null
    } catch (error: IllegalArgumentException) {
        "Must be a valid regular expression: ${error.message?.lineSequence()?.firstOrNull() ?: ""}"
    }
}

enum class ValueSource {
    Default,
    Local,
}

/** The effective configuration. */
data class AppConfig(
    val serviceUrl: String,
    val user: String,
    val password: String,
    val loginTimeout: Duration,
    val rejoinInterval: Duration,
    val chatEntriesMax: Int,
    val background: String,
    /** The guard on or off for the conversation of the app. Null: the configuration of the service. */
    val guardEnabled: Boolean?,
    /** The guard phrase for the conversation of the app. Empty: the configuration of the service. */
    val guardPhrase: String,
    /** The time without a new conversation entry until the voice goes off. */
    val voiceIdleTimeout: Duration,
    /** The time with the voice off until the app disconnects. */
    val voiceOffTimeout: Duration,
    /** The time in the background until the app disconnects. */
    val backgroundTimeMax: Duration,
) {
    /** The keys that a connect needs and that have no value. */
    val missingForConnect: List<ConfigKey>
        get() = buildList {
            if (serviceUrl.isEmpty()) add(ConfigKey.ServiceUrl)
            if (user.isEmpty()) add(ConfigKey.User)
            if (password.isEmpty()) add(ConfigKey.Password)
        }

    override fun toString(): String =
        "AppConfig(serviceUrl=$serviceUrl, user=$user, loginTimeout=$loginTimeout, " +
            "rejoinInterval=$rejoinInterval, chatEntriesMax=$chatEntriesMax, background=$background, " +
            "guardEnabled=$guardEnabled, guardPhrase=$guardPhrase, voiceIdleTimeout=$voiceIdleTimeout, " +
            "voiceOffTimeout=$voiceOffTimeout, backgroundTimeMax=$backgroundTimeMax)"
}

/** The effective value of one key as text, and the file that gives it. */
data class ConfigValue(
    val key: ConfigKey,
    val text: String,
    val source: ValueSource,
) {
    override fun toString(): String = "ConfigValue(key=$key, source=$source)"
}

/** A value or a file that is not valid. `key` is null for the local file as a whole. */
data class ConfigProblem(
    val key: ConfigKey?,
    val reason: String,
)

data class LoadedConfig(
    val config: AppConfig,
    val values: List<ConfigValue>,
    val problems: List<ConfigProblem>,
)

sealed interface SetResult {
    data object Written : SetResult

    data class NotValid(val reason: String) : SetResult

    /** The local file cannot be read or written. The file is as before. */
    data class NotWritten(val reason: String) : SetResult
}

/** Merges the default values and the local values, checks each value and writes the local values. */
class Configuration(private val store: ConfigStore) {
    private val json: Json = Json { prettyPrint = true }

    fun load(): LoadedConfig {
        val defaults: Map<ConfigKey, JsonPrimitive> = readDefaults()
        val local: LocalFile = readLocal()
        val problems: MutableList<ConfigProblem> = mutableListOf()
        if (local.problem != null) {
            problems += ConfigProblem(key = null, reason = local.problem)
        }
        val effective: MutableMap<ConfigKey, JsonPrimitive> = mutableMapOf()
        val values: List<ConfigValue> = ConfigKey.entries.map { key ->
            val default: JsonPrimitive = defaults.getValue(key)
            val localElement: JsonElement? = local.values[key.wireName]
            val checked: Checked? = localElement?.let { check(key = key, element = it) }
            val value: JsonPrimitive = when (checked) {
                is Checked.Valid -> checked.value
                is Checked.NotValid -> {
                    problems += ConfigProblem(key = key, reason = checked.reason)
                    default
                }
                null -> default
            }
            effective[key] = value
            ConfigValue(
                key = key,
                text = value.content,
                source = if (checked is Checked.Valid) ValueSource.Local else ValueSource.Default,
            )
        }
        // A key of the local file that the app does not know has no effect.
        return LoadedConfig(config = toConfig(values = effective), values = values, problems = problems)
    }

    /** Checks the text as the value of the key and writes it into the local file. */
    fun set(key: ConfigKey, text: String): SetResult {
        return when (val checked: Checked = check(key = key, element = fromText(key = key, text = text))) {
            is Checked.NotValid -> SetResult.NotValid(reason = checked.reason)
            is Checked.Valid -> writeLocal(change = { values -> values[key.wireName] = checked.value })
        }
    }

    /** Removes the key from the local file. */
    fun reset(key: ConfigKey): SetResult = writeLocal(change = { values -> values.remove(key.wireName) })

    private fun writeLocal(change: (MutableMap<String, JsonElement>) -> Unit): SetResult {
        val defaults: Map<ConfigKey, JsonPrimitive> = readDefaults()
        val local: LocalFile = readLocal()
        if (local.problem != null) {
            // A write would replace a file whose values the app does not know, e.g. the password.
            return SetResult.NotWritten(reason = "${local.problem}. The value is not written")
        }
        val values: MutableMap<String, JsonElement> = local.values.toMutableMap()
        change(values)
        for (key in ConfigKey.entries) {
            val element: JsonElement = values[key.wireName] ?: continue
            val checked: Checked = check(key = key, element = element)
            if (checked is Checked.Valid && checked.value == defaults.getValue(key)) {
                values.remove(key.wireName)
            }
        }
        val failure: String? = store.writeLocal(text = json.encodeToString(JsonObject.serializer(), JsonObject(values)) + "\n")
        return if (failure == null) {
            SetResult.Written
        } else {
            SetResult.NotWritten(reason = "The local file cannot be written: $failure")
        }
    }

    private fun readDefaults(): Map<ConfigKey, JsonPrimitive> {
        val file: JsonObject = parseObject(text = store.readDefaults())
            ?: throw IllegalStateException("The default values are not a JSON object")
        return ConfigKey.entries.associateWith { key ->
            val element: JsonElement = file[key.wireName]
                ?: throw IllegalStateException("The default values have no key ${key.wireName}")
            when (val checked: Checked = check(key = key, element = element)) {
                is Checked.Valid -> checked.value
                is Checked.NotValid ->
                    throw IllegalStateException("The default value of ${key.wireName} is not valid: ${checked.reason}")
            }
        }
    }

    private fun readLocal(): LocalFile {
        val text: String = when (val read: LocalText = store.readLocal()) {
            is LocalText.Absent -> return LocalFile(values = emptyMap(), problem = null)
            is LocalText.NotReadable ->
                return LocalFile(values = emptyMap(), problem = "The local file cannot be read: ${read.reason}")
            is LocalText.Present -> read.text
        }
        if (text.isBlank()) {
            // A file with no content is as no file: it has no value that a write can lose.
            return LocalFile(values = emptyMap(), problem = null)
        }
        val file: JsonObject = parseObject(text = text)
            ?: return LocalFile(values = emptyMap(), problem = "The local file is not a valid JSON object")
        return LocalFile(values = file, problem = null)
    }

    private fun parseObject(text: String): JsonObject? =
        try {
            Json.parseToJsonElement(text) as? JsonObject
        } catch (_: SerializationException) {
            null
        }

    private fun toConfig(values: Map<ConfigKey, JsonPrimitive>): AppConfig = AppConfig(
        serviceUrl = values.getValue(ConfigKey.ServiceUrl).content,
        user = values.getValue(ConfigKey.User).content,
        password = values.getValue(ConfigKey.Password).content,
        loginTimeout = number(values = values, key = ConfigKey.LoginTimeoutS).seconds,
        rejoinInterval = number(values = values, key = ConfigKey.RejoinIntervalS).seconds,
        chatEntriesMax = number(values = values, key = ConfigKey.ChatEntriesMax).toInt(),
        background = values.getValue(ConfigKey.Background).content,
        guardEnabled = when (values.getValue(ConfigKey.GuardEnabled).content) {
            "on" -> true
            "off" -> false
            else -> null
        },
        guardPhrase = values.getValue(ConfigKey.GuardPhrase).content,
        voiceIdleTimeout = number(values = values, key = ConfigKey.VoiceIdleTimeoutMin).minutes,
        voiceOffTimeout = number(values = values, key = ConfigKey.VoiceOffTimeoutMin).minutes,
        backgroundTimeMax = number(values = values, key = ConfigKey.BackgroundTimeMaxMin).minutes,
    )

    private fun number(values: Map<ConfigKey, JsonPrimitive>, key: ConfigKey): Double =
        values.getValue(key).doubleOrNull ?: throw IllegalStateException("${key.wireName} is not a number")

    /** The values of the local file. With a problem, the app does not know the values of the file. */
    private class LocalFile(val values: Map<String, JsonElement>, val problem: String?)

    private sealed interface Checked {
        data class Valid(val value: JsonPrimitive) : Checked

        data class NotValid(val reason: String) : Checked
    }

    private fun fromText(key: ConfigKey, text: String): JsonElement = when (key) {
        ConfigKey.ServiceUrl, ConfigKey.User, ConfigKey.Background, ConfigKey.GuardEnabled -> JsonPrimitive(text.trim())
        ConfigKey.Password, ConfigKey.GuardPhrase -> JsonPrimitive(text)
        ConfigKey.LoginTimeoutS, ConfigKey.RejoinIntervalS, ConfigKey.ChatEntriesMax, ConfigKey.VoiceIdleTimeoutMin,
        ConfigKey.VoiceOffTimeoutMin, ConfigKey.BackgroundTimeMaxMin ->
            text.trim().toDoubleOrNull()?.let { JsonPrimitive(it) } ?: JsonPrimitive(text)
    }

    private fun check(key: ConfigKey, element: JsonElement): Checked = when (key) {
        ConfigKey.ServiceUrl -> checkText(element = element) { text ->
            if (text.isEmpty() || isServiceUrl(text = text)) null else "Must be an https:// address with a host and no path"
        }
        ConfigKey.User -> checkText(element = element) { text ->
            if (text.isEmpty() || userId.matches(text)) null else "Must be 1 to 32 characters of a-z, 0-9, _ and -"
        }
        ConfigKey.Password -> checkText(element = element) { null }
        ConfigKey.Background -> checkText(element = element) { text ->
            if (text in BACKGROUNDS) null else "Must be ${BACKGROUNDS.joinToString(separator = " or ")}"
        }
        ConfigKey.GuardEnabled -> checkText(element = element) { text ->
            if (text in GUARD_CHOICES) null else "Must be ${GUARD_CHOICES.joinToString(separator = ", ")}"
        }
        ConfigKey.GuardPhrase -> checkText(element = element) { text -> if (text.isEmpty()) null else guardPhraseProblem(text = text) }
        ConfigKey.LoginTimeoutS -> checkNumber(element = element, min = 1.0, max = 60.0, integer = false)
        ConfigKey.RejoinIntervalS -> checkNumber(element = element, min = 1.0, max = 300.0, integer = false)
        ConfigKey.ChatEntriesMax -> checkNumber(element = element, min = 50.0, max = 5000.0, integer = true)
        ConfigKey.VoiceIdleTimeoutMin -> checkNumber(element = element, min = 1.0, max = 60.0, integer = true)
        ConfigKey.VoiceOffTimeoutMin -> checkNumber(element = element, min = 1.0, max = 60.0, integer = true)
        ConfigKey.BackgroundTimeMaxMin -> checkNumber(element = element, min = 1.0, max = 240.0, integer = true)
    }

    private fun checkText(element: JsonElement, reason: (String) -> String?): Checked {
        if (element !is JsonPrimitive || !element.isString) {
            return Checked.NotValid(reason = "Must be a text")
        }
        val problem: String? = reason(element.content)
        return if (problem == null) Checked.Valid(value = element) else Checked.NotValid(reason = problem)
    }

    private fun checkNumber(element: JsonElement, min: Double, max: Double, integer: Boolean): Checked {
        val number: Double? = (element as? JsonPrimitive)?.takeIf { !it.isString }?.doubleOrNull
        val range = "${formatNumber(min)} to ${formatNumber(max)}"
        if (number == null || number.isNaN()) {
            return Checked.NotValid(reason = "Must be a number from $range")
        }
        val whole: Boolean = number == Math.floor(number)
        if (integer && !whole) {
            return Checked.NotValid(reason = "Must be a whole number from $range")
        }
        if (number < min || number > max) {
            return Checked.NotValid(reason = "Must be from $range")
        }
        return Checked.Valid(value = if (whole) JsonPrimitive(number.toLong()) else JsonPrimitive(number))
    }

    private fun formatNumber(number: Double): String = number.toLong().toString()

    private fun isServiceUrl(text: String): Boolean {
        val uri: URI = try {
            URI(text)
        } catch (_: URISyntaxException) {
            return false
        }
        return uri.scheme == "https" && !uri.host.isNullOrEmpty() && uri.rawPath.isNullOrEmpty() &&
            uri.rawQuery == null && uri.rawFragment == null && uri.rawUserInfo == null
    }

    private companion object {
        val userId: Regex = Regex("[a-z0-9_-]{1,32}")
    }
}
