package io.github.npstash.gustav.voicecode.core

import io.github.npstash.gustav.voicecode.core.config.ConfigKey
import io.github.npstash.gustav.voicecode.core.config.ConfigProblem
import io.github.npstash.gustav.voicecode.core.config.Configuration
import io.github.npstash.gustav.voicecode.core.config.LoadedConfig
import io.github.npstash.gustav.voicecode.core.config.SetResult
import io.github.npstash.gustav.voicecode.core.config.ValueSource
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.seconds
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject

class ConfigurationTest {
    private fun localKeys(store: FakeConfigStore): JsonObject = Json.parseToJsonElement(store.local.orEmpty()).jsonObject

    @Test
    fun withoutALocalFileEachValueIsTheDefault() {
        val loaded: LoadedConfig = Configuration(store = FakeConfigStore(local = null)).load()
        assertEquals(expected = "", actual = loaded.config.serviceUrl)
        assertEquals(expected = 10.seconds, actual = loaded.config.loginTimeout)
        assertEquals(expected = 5.seconds, actual = loaded.config.rejoinInterval)
        assertEquals(expected = 500, actual = loaded.config.chatEntriesMax)
        assertEquals(expected = null, actual = loaded.config.guardEnabled)
        assertEquals(expected = "", actual = loaded.config.guardPhrase)
        assertTrue(actual = loaded.values.all { it.source == ValueSource.Default })
        assertEquals(
            expected = listOf(ConfigKey.ServiceUrl, ConfigKey.User, ConfigKey.Password),
            actual = loaded.config.missingForConnect,
        )
        assertEquals(expected = emptyList(), actual = loaded.problems)
    }

    @Test
    fun validLocalValuesWinAndOtherValuesGiveTheDefaultWithAReason() {
        val store = FakeConfigStore(
            local = """{"service_url": "http://voice-code.example.org", "user": "tester", "password": "example-password",
                "login_timeout_s": 2.5, "rejoin_interval_s": 0, "chat_entries_max": 60.5,
                "later_key": true, "theme": "dark"}""",
        )
        val loaded: LoadedConfig = Configuration(store = store).load()
        assertEquals(expected = "tester", actual = loaded.config.user)
        assertEquals(expected = 2.5.seconds, actual = loaded.config.loginTimeout)
        assertEquals(expected = "", actual = loaded.config.serviceUrl)
        assertEquals(expected = 5.seconds, actual = loaded.config.rejoinInterval)
        assertEquals(expected = 500, actual = loaded.config.chatEntriesMax)
        assertEquals(
            expected = setOf(ConfigKey.ServiceUrl, ConfigKey.RejoinIntervalS, ConfigKey.ChatEntriesMax),
            actual = loaded.problems.map { it.key }.toSet(),
        )
        assertTrue(actual = loaded.problems.all { it.reason.isNotEmpty() })
        // A key that the app does not know gives no value and no problem.
        assertEquals(expected = ConfigKey.entries, actual = loaded.values.map { it.key })
        val sources: Map<ConfigKey, ValueSource> = loaded.values.associate { it.key to it.source }
        assertEquals(expected = ValueSource.Local, actual = sources[ConfigKey.User])
        assertEquals(expected = ValueSource.Default, actual = sources[ConfigKey.ServiceUrl])
        assertTrue(actual = "example-password" !in loaded.toString())
    }

    @Test
    fun aLocalFileThatIsNotJsonGivesTheDefaultsAndAReason() {
        for (text in listOf("{not json", "[1, 2]")) {
            val loaded: LoadedConfig = Configuration(store = FakeConfigStore(local = text)).load()
            assertEquals(expected = "", actual = loaded.config.user)
            assertEquals(expected = 1, actual = loaded.problems.size)
            assertEquals(expected = null, actual = loaded.problems.single().key)
        }
    }

    @Test
    fun eachKeyChecksItsValue() {
        val configuration = Configuration(store = FakeConfigStore(local = null))
        val valid: Map<ConfigKey, List<String>> = mapOf(
            ConfigKey.ServiceUrl to listOf("https://voice-code.example.org", "https://voice-code.example.org:8443", ""),
            ConfigKey.User to listOf("a", "user_01-x", "a".repeat(32)),
            ConfigKey.Password to listOf("with space \" and quote"),
            ConfigKey.LoginTimeoutS to listOf("1", "60", "2.5"),
            ConfigKey.RejoinIntervalS to listOf("1", "300"),
            ConfigKey.ChatEntriesMax to listOf("50", "5000"),
            ConfigKey.GuardEnabled to listOf("service", "on", "off"),
            ConfigKey.GuardPhrase to listOf("", "^gusta(v|w)(?P<command>.*)", "^go (?P<command>.*) (?P=command)$"),
            ConfigKey.VoiceIdleTimeoutMin to listOf("1", "60"),
            ConfigKey.VoiceOffTimeoutMin to listOf("1", "60"),
            ConfigKey.BackgroundTimeMaxMin to listOf("1", "240"),
        )
        val notValid: Map<ConfigKey, List<String>> = mapOf(
            ConfigKey.ServiceUrl to listOf(
                "http://voice-code.example.org",
                "https://voice-code.example.org/path",
                "https://",
                "voice-code.example.org",
                "https://voice-code.example.org?x=1",
            ),
            ConfigKey.User to listOf("Upper", "a".repeat(33), "with space", "dot.name"),
            ConfigKey.LoginTimeoutS to listOf("0", "61", "ten"),
            ConfigKey.RejoinIntervalS to listOf("0.5", "301"),
            ConfigKey.ChatEntriesMax to listOf("49", "5001", "100.5"),
            ConfigKey.GuardEnabled to listOf("true", "yes", ""),
            ConfigKey.GuardPhrase to listOf("(go", "[a-", "go)"),
            ConfigKey.VoiceIdleTimeoutMin to listOf("0", "61", "2.5"),
            ConfigKey.VoiceOffTimeoutMin to listOf("0", "61", "2.5"),
            ConfigKey.BackgroundTimeMaxMin to listOf("0", "241", "2.5"),
        )
        for ((key, texts) in valid) {
            for (text in texts) {
                assertEquals(expected = SetResult.Written, actual = configuration.set(key = key, text = text), "$key $text")
            }
        }
        for ((key, texts) in notValid) {
            for (text in texts) {
                assertIs<SetResult.NotValid>(configuration.set(key = key, text = text), "$key $text")
            }
        }
    }

    @Test
    fun theLocalFileGetsOnlyTheKeysThatDiffer() {
        val store = FakeConfigStore(local = """{"user": "tester", "chat_entries_max": 500, "later_key": 1}""")
        val configuration = Configuration(store = store)
        assertEquals(expected = SetResult.Written, actual = configuration.set(key = ConfigKey.LoginTimeoutS, text = "20"))
        assertEquals(expected = setOf("user", "login_timeout_s", "later_key"), actual = localKeys(store = store).keys)
        assertEquals(expected = "20", actual = localKeys(store = store).getValue("login_timeout_s").toString())

        // The default value of a key removes the key. A reset removes it too.
        configuration.set(key = ConfigKey.LoginTimeoutS, text = "10")
        configuration.reset(key = ConfigKey.User)
        assertEquals(expected = setOf("later_key"), actual = localKeys(store = store).keys)

        // A value that is not valid changes nothing.
        val writes: Int = store.writes
        assertIs<SetResult.NotValid>(configuration.set(key = ConfigKey.LoginTimeoutS, text = "0"))
        assertEquals(expected = writes, actual = store.writes)
    }

    @Test
    fun aLocalFileWithNoContentIsAsNoFile() {
        for (empty in listOf("", " \n\t ")) {
            val store = FakeConfigStore(local = empty)
            val configuration = Configuration(store = store)
            val loaded: LoadedConfig = configuration.load()
            assertEquals(expected = emptyList(), actual = loaded.problems)
            assertTrue(actual = loaded.values.all { it.source == ValueSource.Default })
            // A write is possible: the file has no value that it can lose.
            assertEquals(expected = SetResult.Written, actual = configuration.set(key = ConfigKey.User, text = "tester"))
            assertEquals(expected = setOf("user"), actual = localKeys(store = store).keys)
            assertEquals(expected = "tester", actual = configuration.load().config.user)
        }
    }

    @Test
    fun aWriteDoesNotReplaceALocalFileThatIsNotJson() {
        // The file has values that the app cannot read, e.g. the password: a write would lose them.
        for (broken in listOf("""{"password": "example-password", "user": "tester"""", """["a list"]""")) {
            val store = FakeConfigStore(local = broken)
            val configuration = Configuration(store = store)
            val set: SetResult = configuration.set(key = ConfigKey.User, text = "other")
            assertEquals(
                expected = SetResult.NotWritten(reason = "The local file is not a valid JSON object. The value is not written"),
                actual = set,
            )
            assertIs<SetResult.NotWritten>(configuration.reset(key = ConfigKey.User))
            assertEquals(expected = 0, actual = store.writes)
            assertEquals(expected = broken, actual = store.local)
            assertEquals(
                expected = listOf(ConfigProblem(key = null, reason = "The local file is not a valid JSON object")),
                actual = configuration.load().problems,
            )
        }
    }
}
