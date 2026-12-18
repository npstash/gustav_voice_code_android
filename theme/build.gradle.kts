import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

buildscript {
    repositories {
        mavenCentral()
    }
    dependencies {
        classpath(libs.serialization.json)
    }
}

plugins {
    alias(libs.plugins.android.library)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
}

/** Makes the Kotlin constants of the theme from the design tokens. */
abstract class GenerateTokens : DefaultTask() {
    @get:InputFile
    abstract val tokens: RegularFileProperty

    @get:OutputDirectory
    abstract val output: DirectoryProperty

    @TaskAction
    fun generate() {
        val root: JsonElement = Json.parseToJsonElement(tokens.get().asFile.readText())
        val lines: MutableList<String> = mutableListOf()
        collect(element = root, path = emptyList(), lines = lines)
        val file: File = output.get().file("io/github/npstash/gustaw/voicecode/theme/Tokens.kt").asFile
        file.parentFile.mkdirs()
        file.writeText(
            "package io.github.npstash.gustaw.voicecode.theme\n\n" +
                "/** The design tokens. The build makes this file from tokens.json; run.sh design-import makes tokens.json from the Figma file. */\n" +
                "internal object Tokens {\n" + lines.joinToString(separator = "") { "    $it\n" } + "}\n",
        )
    }

    private fun collect(element: JsonElement, path: List<String>, lines: MutableList<String>) {
        if (element !is JsonObject) {
            throw GradleException("The token group ${path.joinToString(".")} is not an object")
        }
        val value: JsonElement? = element["\$value"]
        if (value == null) {
            for ((name, child) in element) {
                if (!name.startsWith("\$")) {
                    collect(element = child, path = path + name, lines = lines)
                }
            }
            return
        }
        val name: String = path.first() + path.drop(1).joinToString("") { it.replaceFirstChar(Char::uppercase) }
        val type: String = (element["\$type"] as? JsonPrimitive)?.content.orEmpty()
        val text: String = (value as? JsonPrimitive)?.content.orEmpty()
        val number = Regex("-?[0-9]+(\\.[0-9]+)?")
        lines += when {
            type == "color" && Regex("#[0-9A-Fa-f]{6}").matches(text) ->
                "const val $name: Long = 0xFF${text.drop(1).uppercase()}"
            type == "color" && Regex("#[0-9A-Fa-f]{8}").matches(text) ->
                "const val $name: Long = 0x${text.substring(7).uppercase()}${text.substring(1, 7).uppercase()}"
            type == "dimension" && text.endsWith("px") && number.matches(text.removeSuffix("px")) ->
                "const val $name: Float = ${text.removeSuffix("px")}f"
            type == "number" && number.matches(text) -> "const val $name: Float = ${text}f"
            type == "fontWeight" && Regex("[0-9]+").matches(text) -> "const val $name: Int = $text"
            type == "boolean" && (text == "true" || text == "false") -> "const val $name: Boolean = $text"
            type == "axis" && text == "row" -> "val $name: Axis = Axis.Row"
            type == "axis" && text == "column" -> "val $name: Axis = Axis.Column"
            else -> throw GradleException(
                "The token ${path.joinToString(".")} has no supported type and value. Run: run.sh design-import",
            )
        }
    }
}

val generateTokens = tasks.register<GenerateTokens>("generateTokens") {
    tokens.set(layout.projectDirectory.file("tokens.json"))
    output.set(layout.buildDirectory.dir("generated/tokens"))
}

android {
    namespace = "io.github.npstash.gustaw.voicecode.theme"
    compileSdk = 36
    buildToolsVersion = "36.1.0"
    defaultConfig {
        minSdk = 34
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

kotlin {
    jvmToolchain(17)
}

androidComponents {
    onVariants { variant ->
        variant.sources.java?.addGeneratedSourceDirectory(generateTokens, GenerateTokens::output)
    }
}

dependencies {
    implementation(platform(libs.compose.bom))
    api(libs.compose.ui)
    api(libs.compose.material3)
}
