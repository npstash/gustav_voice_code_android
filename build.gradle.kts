import kotlinx.kover.gradle.plugin.dsl.KoverProjectExtension
import org.gradle.api.artifacts.component.ModuleComponentIdentifier
import org.gradle.api.artifacts.component.ProjectComponentIdentifier
import org.jetbrains.kotlin.gradle.tasks.KotlinCompilationTask

plugins {
    alias(libs.plugins.android.application) apply false
    alias(libs.plugins.android.library) apply false
    alias(libs.plugins.kotlin.android) apply false
    alias(libs.plugins.kotlin.jvm) apply false
    alias(libs.plugins.kotlin.serialization) apply false
    alias(libs.plugins.kotlin.compose) apply false
    alias(libs.plugins.kover)
}

val defaultUiModule: String = ":ui"
val uiModule: String = providers.gradleProperty("uiModule").get()
val localAssets: Directory = layout.projectDirectory.dir(".local_assets")

/** The module of the projection view is in the build only with its library file. */
val projectionModule: String = ":car_projection"
val hasProjection: Boolean = findProject(projectionModule) != null

/** The rule of one module: the modules and the library groups that it can use. */
data class ModuleRule(
    val classpath: String,
    val allowedModules: Set<String>,
    val forbiddenGroups: List<String>,
)

val moduleRules: Map<String, ModuleRule> = mapOf(
    ":core" to ModuleRule(
        classpath = "runtimeClasspath",
        allowedModules = emptySet(),
        forbiddenGroups = listOf("androidx", "com.android", "com.google.android", "io.livekit", "io.github.webrtc-sdk"),
    ),
    ":theme" to ModuleRule(
        classpath = "debugRuntimeClasspath",
        allowedModules = emptySet(),
        forbiddenGroups = listOf("io.livekit", "io.github.webrtc-sdk"),
    ),
    ":background" to ModuleRule(
        classpath = "debugRuntimeClasspath",
        allowedModules = emptySet(),
        forbiddenGroups = listOf("io.livekit", "io.github.webrtc-sdk"),
    ),
    ":ui" to ModuleRule(
        classpath = "debugRuntimeClasspath",
        allowedModules = setOf(":core", ":theme", ":background"),
        forbiddenGroups = listOf("io.livekit", "io.github.webrtc-sdk"),
    ),
    ":ui_minimal" to ModuleRule(
        classpath = "debugRuntimeClasspath",
        allowedModules = setOf(":core", ":theme"),
        forbiddenGroups = listOf("io.livekit", "io.github.webrtc-sdk"),
    ),
    ":transport" to ModuleRule(
        classpath = "debugRuntimeClasspath",
        allowedModules = setOf(":core"),
        forbiddenGroups = listOf("androidx.compose"),
    ),
) + if (hasProjection) {
    mapOf(
        projectionModule to ModuleRule(
            classpath = "debugRuntimeClasspath",
            allowedModules = setOf(":core", ":theme", ":background", ":ui"),
            forbiddenGroups = listOf("io.livekit", "io.github.webrtc-sdk"),
        ),
    )
} else {
    emptyMap()
}

// The line coverage of the tests. Each module of the app gives the classes of one build variant to the report.
val coverageVariant: String = "coverage"
val coverageModules: Map<String, String> = mapOf(
    ":core" to "jvm",
    ":theme" to "debug",
    ":background" to "debug",
    ":ui" to "debug",
    ":transport" to "debug",
    ":app" to "debug",
) + if (hasProjection) mapOf(projectionModule to "debug") else emptyMap()

// The report makes build output of the root project. It goes into the folder for generated files too.
layout.buildDirectory.set(localAssets.dir("build/root"))

dependencies {
    coverageModules.keys.forEach { kover(project(it)) }
}

kover {
    currentProject {
        createVariant(coverageVariant) {}
    }
    reports {
        filters {
            excludes {
                classes("*.BuildConfig")
            }
        }
        variant(coverageVariant) {
            html {
                htmlDir.set(localAssets.dir("coverage/html"))
            }
            xml {
                xmlFile.set(localAssets.file("coverage/coverage.xml"))
            }
        }
    }
}

subprojects {
    val moduleVariant: String? = coverageModules[path]
    if (moduleVariant != null) {
        apply(plugin = "org.jetbrains.kotlinx.kover")
        extensions.configure<KoverProjectExtension> {
            currentProject {
                createVariant(coverageVariant) {
                    add(moduleVariant)
                }
            }
        }
    }

    // Each build output goes into the folder for generated files. A build with a second UI module has its own folder.
    val buildName: String = if (path == ":app" && uiModule != defaultUiModule) "app-${uiModule.removePrefix(":")}" else name
    layout.buildDirectory.set(localAssets.dir("build/$buildName"))

    tasks.withType<KotlinCompilationTask<*>>().configureEach {
        compilerOptions.allWarningsAsErrors.set(true)
    }
    tasks.withType<Test>().configureEach {
        val tmp: Directory = localAssets.dir("tmp")
        systemProperty("java.io.tmpdir", tmp.asFile.absolutePath)
        // A test library keeps its downloads below the home folder of the user.
        systemProperty("user.home", localAssets.dir("home").asFile.absolutePath)
        systemProperty("test.output.dir", localAssets.dir("test-output/${project.name}").asFile.absolutePath)
        systemProperty("project.root.dir", rootDir.absolutePath)
        testLogging {
            events("failed")
            exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.FULL
        }
    }

    val rule: ModuleRule? = moduleRules[path]
    if (rule != null) {
        val modulePath: String = path
        tasks.register("moduleCheck") {
            description = "Checks that the module uses only the modules and the libraries that its rule allows."
            val components = provider {
                configurations.getByName(rule.classpath).incoming.resolutionResult.allComponents.map { it.id }
            }
            doLast {
                val problems: List<String> = components.get().mapNotNull { id ->
                    when {
                        id is ProjectComponentIdentifier && id.projectPath != modulePath &&
                            id.projectPath !in rule.allowedModules -> "module ${id.projectPath}"
                        id is ModuleComponentIdentifier && rule.forbiddenGroups.any { group ->
                            id.group == group || id.group.startsWith("$group.")
                        } -> "library ${id.group}:${id.module}"
                        else -> null
                    }
                }
                if (problems.isNotEmpty()) {
                    throw GradleException("$modulePath must not depend on: ${problems.joinToString()}")
                }
            }
        }
    }
}

tasks.register("staticAnalysis") {
    description = "Compiles each module with warnings as errors and runs the Android lint of the debug build."
    dependsOn(":app:lintDebug", ":ui_minimal:compileDebugKotlin")
}

tasks.register("unitTests") {
    description = "Runs each test that needs no device."
    dependsOn(":core:test", ":transport:testDebugUnitTest", ":background:testDebugUnitTest", ":ui:testDebugUnitTest")
}

tasks.register("coverage") {
    description = "Writes the line coverage of the tests into .local_assets/coverage/: html/index.html and coverage.xml."
    dependsOn("koverHtmlReportCoverage", "koverXmlReportCoverage")
}

tasks.register("moduleChecks") {
    description = "Checks the dependencies of each module and the merged manifest of the app."
    dependsOn(moduleRules.keys.map { "$it:moduleCheck" })
    dependsOn(":app:manifestCheck")
}

tasks.register("secondUiCheck") {
    description = "Compiles the module app with a second UI module in place of the default one."
    dependsOn(":app:compileDebugKotlin")
    doFirst {
        if (uiModule == defaultUiModule) {
            throw GradleException("Give a second UI module, e.g. -PuiModule=:ui_minimal")
        }
    }
}
