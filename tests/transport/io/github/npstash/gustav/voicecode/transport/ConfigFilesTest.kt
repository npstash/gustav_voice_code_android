package io.github.npstash.gustav.voicecode.transport

import io.github.npstash.gustav.voicecode.core.config.ConfigKey
import io.github.npstash.gustav.voicecode.core.config.Configuration
import io.github.npstash.gustav.voicecode.core.config.LoadedConfig
import io.github.npstash.gustav.voicecode.core.config.SetResult
import io.github.npstash.gustav.voicecode.core.config.ValueSource
import io.github.npstash.gustav.voicecode.core.ports.LocalText
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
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
        assertEquals(expected = LocalText.Absent, actual = files.readLocal())
        val loaded: LoadedConfig = Configuration(store = files).load()
        assertEquals(expected = emptyList(), actual = loaded.problems)
        assertTrue(actual = loaded.values.all { it.source == ValueSource.Default })
        assertEquals(expected = "", actual = loaded.config.serviceUrl)
        assertEquals(expected = "", actual = loaded.config.username)
        assertEquals(expected = "", actual = loaded.config.password)
        assertEquals(
            expected = ConfigKey.entries.map { it.wireName }.toSet(),
            actual = Json.parseToJsonElement(files.readDefaults()).jsonObject.keys,
        )
    }

    @Test
    fun aWriteReplacesTheLocalFileInOneStepAndKeepsOnlyTheLocalKeys() {
        localFile.writeText("""{"username": "tester", "login_timeout_s": 10}""")
        val configuration = Configuration(store = files)
        assertEquals(expected = "tester", actual = configuration.load().config.username)

        assertEquals(
            expected = SetResult.Written,
            actual = configuration.set(key = ConfigKey.ServiceUrl, text = "https://voice-code.example.org"),
        )
        assertEquals(
            expected = setOf("username", "service_url"),
            actual = Json.parseToJsonElement(localFile.readText()).jsonObject.keys,
        )
        assertEquals(expected = "https://voice-code.example.org", actual = configuration.load().config.serviceUrl)
        // The temporary file of the write is gone.
        assertEquals(expected = listOf(LOCAL_FILE), actual = folder.list().orEmpty().toList())

        localFile.delete()
        File(folder, "later").also { it.mkdirs() }
        val nested = ConfigFiles(defaults = { defaultsFile.readText() }, localFile = File(folder, "new/$LOCAL_FILE"))
        assertNull(actual = nested.writeLocal(text = "{}"))
        assertEquals(expected = LocalText.Present(text = "{}"), actual = nested.readLocal())
        assertFalse(actual = localFile.exists())
    }

    @Test
    fun aLocalFileThatCannotBeReadIsAProblemAndTheDefaultValuesApply() {
        val secret = "example-password"
        val content = """{"username": "tester", "password": "$secret"}"""

        // The file has no read permission for the app.
        localFile.writeText(content)
        assertTrue(actual = localFile.setReadable(false, false))
        try {
            val denied: LocalText.NotReadable = assertIs<LocalText.NotReadable>(files.readLocal())
            assertFalse(actual = denied.reason.contains(other = secret))
            val loaded: LoadedConfig = Configuration(store = files).load()
            assertTrue(actual = loaded.problems.single().reason.startsWith(prefix = "The local file cannot be read: "))
            assertNull(actual = loaded.problems.single().key)
            assertTrue(actual = loaded.values.all { it.source == ValueSource.Default })
            // A write does not replace the file.
            val result: SetResult = Configuration(store = files).set(key = ConfigKey.Username, text = "other")
            assertIs<SetResult.NotWritten>(result)
        } finally {
            localFile.setReadable(true, false)
        }
        assertEquals(expected = content, actual = localFile.readText())

        // The bytes of the file are not UTF-8.
        localFile.writeBytes(byteArrayOf(0x7B, 0xC3.toByte(), 0x28, 0x7D))
        assertEquals(expected = LocalText.NotReadable(reason = "the text is not UTF-8"), actual = files.readLocal())

        // A folder has the name of the file.
        localFile.delete()
        File(localFile, "inner").mkdirs()
        assertEquals(expected = LocalText.NotReadable(reason = "a folder has the name of the file"), actual = files.readLocal())
        assertEquals(expected = "a folder has the name of the file", actual = files.writeLocal(text = "{}"))
        assertTrue(actual = File(localFile, "inner").isDirectory)
        assertEquals(
            expected = listOf("The local file cannot be read: a folder has the name of the file"),
            actual = Configuration(store = files).load().problems.map { it.reason },
        )
    }

    @Test
    fun aWriteThatFailsKeepsTheLocalFileFromBefore() {
        val content = """{"username": "tester"}"""
        localFile.writeText(content)
        assertTrue(actual = folder.setWritable(false, false))
        try {
            assertNotNull(actual = files.writeLocal(text = "{}"))
            val result: SetResult = Configuration(store = files).set(key = ConfigKey.Username, text = "other")
            assertTrue(actual = assertIs<SetResult.NotWritten>(result).reason.startsWith(prefix = "The local file cannot be written: "))
        } finally {
            folder.setWritable(true, false)
        }
        assertEquals(expected = content, actual = localFile.readText())
        assertEquals(expected = listOf(LOCAL_FILE), actual = folder.list().orEmpty().toList())
    }
}
