package io.github.npstash.gustav.voicecode.core

import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Checks of the Kotlin sources of each module that the compiler does not make. */
class SourceRulesTest {
    private val root: File = File(System.getProperty("project.root.dir"))

    private fun sources(): List<File> = listOf("core", "theme", "ui", "car", "car_projection", "transport", "app", "tests")
        .map { File(root, it) }
        .filter { it.isDirectory }
        .flatMap { folder -> folder.walkTopDown().filter { it.isFile && it.extension in setOf("kt", "kts") } }

    @Test
    fun noSourceUsesTheTypeWithoutAStaticCheck() {
        val untyped = Regex("""\b""" + "An" + """y\b[^(]""")
        val found: List<String> = sources().flatMap { file ->
            file.readLines().mapIndexedNotNull { index, line ->
                if (untyped.containsMatchIn("$line ")) "${file.relativeTo(root)}:${index + 1}" else null
            }
        }
        assertTrue(actual = sources().size > 10)
        assertEquals(expected = emptyList(), actual = found)
    }

    @Test
    fun coreImportsNoAndroidAndNoTransportLibrary() {
        val forbidden: List<String> = listOf("import android.", "import androidx.", "import io.livekit.")
        val found: List<String> = File(root, "core").walkTopDown()
            .filter { it.isFile && it.extension == "kt" }
            .flatMap { file -> file.readLines().filter { line -> forbidden.any { line.startsWith(it) } } }
            .toList()
        assertEquals(expected = emptyList(), actual = found)
    }
}
