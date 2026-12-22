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
include(":core", ":theme", ":background", ":ui", ":car", ":transport", ":app")

// The projection view needs a library file that the repository does not have. Without the file, the build has no such module.
if (file(".local_assets/aauto/aauto.aar").isFile) {
    include(":car_projection")
}

// A second UI module. Only the check of the module replacement uses it.
include(":ui_minimal")
project(":ui_minimal").projectDir = file("tests/ui_minimal")
