pluginManagement {
    repositories {
        google()
        mavenCentral()
        gradlePluginPortal()
    }
}
dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        mavenCentral()
        // The LiveKit SDK uses a library that only this repository has.
        maven("https://jitpack.io") {
            content { includeGroupByRegex("com\\.github\\..*") }
        }
    }
}
rootProject.name = "gustav_voice_code_android"
include(":core", ":theme", ":background", ":ui", ":transport", ":app")

// The projection view needs the library file of the Gustav Android Auto SDK. The repository does not have it.
// Without the file, the build has no such module.
if (file(".local_assets/aauto/gustav-aauto-sdk.aar").isFile) {
    include(":car_projection")
}

// A second UI module. Only the check of the module replacement uses it.
include(":ui_minimal")
project(":ui_minimal").projectDir = file("tests/ui_minimal")
