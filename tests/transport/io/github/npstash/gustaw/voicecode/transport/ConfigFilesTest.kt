package io.github.npstash.gustaw.voicecode.transport

import io.github.npstash.gustaw.voicecode.core.config.ConfigKey
import io.github.npstash.gustaw.voicecode.core.config.Configuration
import io.github.npstash.gustaw.voicecode.core.config.LoadedConfig
import io.github.npstash.gustaw.voicecode.core.config.SetResult
import io.github.npstash.gustaw.voicecode.core.config.ValueSource
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject

/** The config files with the default file of the APK and a local file in a test folder. */
class ConfigFilesTest {
    private val defaultsFile =
        File(System.getProperty("project.root.dir"), "transport/src/main/assets/$DEFAULTS_ASSET")
    private val folder: File = File(System.getProperty("test.output.dir"), "config-files").also {
        it.deleteRecursively()
        it.mkdirs()
    }
    private val localFile = File(folder, LOCAL_FILE)
    private val files = ConfigFiles(defaults = { defaultsFile.readText() }, localFile = localFile)

    @Test
    fun theDefaultFileOfTheApkIsValidAndNamesNoHostAndNoUser() {
        assertNull(actual = files.readLocal())
        val loaded: LoadedConfig = Configuration(store = files).load()
        assertEquals(expected = emptyList(), actual = loaded.problems)
        assertTrue(actual = loaded.values.all { it.source == ValueSource.Default })
        assertEquals(expected = "", actual = loaded.config.serviceUrl)
        assertEquals(expected = "", actual = loaded.config.user)
        assertEquals(expected = "", actual = loaded.config.password)
        assertEquals(
            expected = ConfigKey.entries.map { it.wireName }.toSet(),
            actual = Json.parseToJsonElement(files.readDefaults()).jsonObject.keys,
        )
    }

    @Test
    fun aWriteReplacesTheLocalFileInOneStepAndKeepsOnlyTheLocalKeys() {
        localFile.writeText("""{"user": "tester", "speech_side": "service"}""")
        val configuration = Configuration(store = files)
        assertEquals(expected = "tester", actual = configuration.load().config.user)

        assertEquals(
            expected = SetResult.Written,
            actual = configuration.set(key = ConfigKey.ServiceUrl, text = "https://voice-code.example.org"),
        )
        assertEquals(
            expected = setOf("user", "service_url"),
            actual = Json.parseToJsonElement(localFile.readText()).jsonObject.keys,
        )
        assertEquals(expected = "https://voice-code.example.org", actual = configuration.load().config.serviceUrl)
        // The temporary file of the write is gone.
        assertEquals(expected = listOf(LOCAL_FILE), actual = folder.list().orEmpty().toList())

        localFile.delete()
        File(folder, "later").also { it.mkdirs() }
        val nested = ConfigFiles(defaults = { defaultsFile.readText() }, localFile = File(folder, "new/$LOCAL_FILE"))
        nested.writeLocal(text = "{}")
        assertEquals(expected = "{}", actual = nested.readLocal())
        assertFalse(actual = localFile.exists())
    }
}
