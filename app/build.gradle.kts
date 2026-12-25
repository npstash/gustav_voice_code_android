import com.android.build.api.artifact.SingleArtifact

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
}

val uiModule: String = providers.gradleProperty("uiModule").get()

// The projection view draws the screens of the module ui. A build with a second UI module has no projection view.
val hasProjection: Boolean = uiModule == ":ui" && findProject(":car_projection") != null
val projectionSources: String = if (hasProjection) "src/projection" else "src/no_projection"

android {
    namespace = "io.github.npstash.gustav.voicecode"
    compileSdk = 36
    buildToolsVersion = "36.1.0"
    defaultConfig {
        applicationId = "io.github.npstash.gustav.voicecode"
        minSdk = 34
        targetSdk = 36
        versionCode = 26
        versionName = "0.6.0"
        // A release of a branch adds the name of the branch and the commit.
        versionNameSuffix = providers.gradleProperty("versionSuffix").orNull
    }
    buildFeatures {
        buildConfig = true
    }
    sourceSets {
        getByName("main") {
            kotlin.srcDir("$projectionSources/kotlin")
            res.srcDir("$projectionSources/res")
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    lint {
        checkDependencies = true
        abortOnError = true
    }
}

kotlin {
    jvmToolchain(17)
}

dependencies {
    implementation(project(":core"))
    implementation(project(":transport"))
    // The UI module of the app. The property uiModule selects it.
    implementation(project(uiModule))
    if (hasProjection) {
        implementation(project(":car_projection"))
        // A library module cannot carry a local library file: the app adds it.
        implementation(files(rootProject.file(".local_assets/aauto/gustav-aauto-sdk.aar")))
    }
    implementation(platform(libs.compose.bom))
    implementation(libs.compose.ui)
    implementation(libs.activity.compose)
    implementation(libs.coroutines.android)
}

/** Checks the merged manifest of the app: the items that the app needs, and the items of a library that it removes. */
abstract class ManifestCheck : DefaultTask() {
    @get:InputFile
    abstract val manifest: RegularFileProperty

    @TaskAction
    fun check() {
        val text: String = manifest.get().asFile.readText()
        val needed: List<String> = listOf(
            "android.permission.RECORD_AUDIO",
            "android.permission.FOREGROUND_SERVICE_MICROPHONE",
            "android.permission.FOREGROUND_SERVICE_PHONE_CALL",
            "android.permission.MANAGE_OWN_CALLS",
            "android.permission.WAKE_LOCK",
            "android:allowBackup=\"false\"",
            "android:fullBackupContent=\"false\"",
            "android:dataExtractionRules=\"@xml/data_extraction_rules\"",
            "android:foregroundServiceType=\"microphone|phoneCall\"",
            "android:networkSecurityConfig=\"@xml/network_security_config\"",
        )
        val forbidden: List<String> = listOf(
            "android.permission.CAMERA",
            "android.permission.FOREGROUND_SERVICE_MEDIA_PROJECTION",
            "ScreenCaptureService",
            "usesCleartextTraffic=\"true\"",
        )
        val problems: List<String> = needed.filter { it !in text }.map { "missing: $it" } +
            forbidden.filter { it in text }.map { "not allowed: $it" }
        if (problems.isNotEmpty()) {
            throw GradleException("The merged manifest is not correct: ${problems.joinToString()}")
        }
    }
}

androidComponents {
    onVariants(selector().withName("debug")) { variant ->
        tasks.register<ManifestCheck>("manifestCheck") {
            description = "Checks the merged manifest of the debug build."
            manifest.set(variant.artifacts.get(SingleArtifact.MERGED_MANIFEST))
        }
    }
}
