package io.github.npstash.gustaw.voicecode.transport

import android.content.Context
import io.github.npstash.gustaw.voicecode.core.ports.ConfigStore
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption

/** The name of the file with the default values, in the assets of the APK. */
const val DEFAULTS_ASSET: String = "defaults.json"

/** The name of the local file, in the folder of the app. */
const val LOCAL_FILE: String = "config.json"

/** Reads the default values and the local file. Writes the local file in one step. */
class ConfigFiles(
    private val defaults: () -> String,
    private val localFile: File,
) : ConfigStore {
    override fun readDefaults(): String = defaults()

    override fun readLocal(): String? = if (localFile.isFile) localFile.readText() else null

    override fun writeLocal(text: String) {
        localFile.parentFile?.mkdirs()
        val temporary = File(localFile.parentFile, localFile.name + ".tmp")
        temporary.writeText(text)
        Files.move(
            temporary.toPath(),
            localFile.toPath(),
            StandardCopyOption.REPLACE_EXISTING,
            StandardCopyOption.ATOMIC_MOVE,
        )
    }
}

/**
 * The configuration files of the app: the defaults of the APK, and the local file in the folder of the app
 * for external files. Without that folder, the local file is in the internal folder.
 */
fun configFiles(context: Context): ConfigFiles {
    val folder: File = context.getExternalFilesDir(null) ?: context.filesDir
    return ConfigFiles(
        defaults = { context.assets.open(DEFAULTS_ASSET).bufferedReader().use { it.readText() } },
        localFile = File(folder, LOCAL_FILE),
    )
}
