plugins {
    alias(libs.plugins.android.library)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
}

android {
    namespace = "io.github.npstash.gustav.voicecode.carprojection"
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

dependencies {
    api(project(":core"))
    // A library module cannot carry a local library file: the module app adds it to the APK.
    compileOnly(files(rootProject.file(".local_assets/aauto/aauto.aar")))
    // The library file uses the classes of these two libraries.
    implementation(libs.fragment)
    implementation(libs.recyclerview)
    implementation(project(":ui"))
    implementation(platform(libs.compose.bom))
    implementation(libs.compose.ui)
}
