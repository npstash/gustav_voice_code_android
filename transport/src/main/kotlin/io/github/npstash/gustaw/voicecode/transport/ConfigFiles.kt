package io.github.npstash.gustaw.voicecode.transport

import android.content.Context
import io.github.npstash.gustaw.voicecode.core.ports.ConfigStore
import io.github.npstash.gustaw.voicecode.core.ports.LocalText
import java.io.File
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.nio.charset.CodingErrorAction
import java.nio.file.Files
import java.nio.file.StandardCopyOption

/** The name of the file with the default values, in the assets of the APK. */
const val DEFAULTS_ASSET: String = "defaults.json"

/** The name of the local file, in the folder of the app. */
const val LOCAL_FILE: String = "config.json"

/**
 * Reads the default values and the local file. Writes the local file in one step. An error of the local file
 * is a result, not an exception: the app starts without the file.
 */
class ConfigFiles(
    private val defaults: () -> String,
    private val localFile: File,
) : ConfigStore {
    override fun readDefaults(): String = defaults()

    override fun readLocal(): LocalText = try {
        when {
            localFile.isDirectory -> LocalText.NotReadable(reason = "a folder has the name of the file")
            !localFile.exists() -> LocalText.Absent
            else -> {
                val decoder = Charsets.UTF_8.newDecoder()
                    .onMalformedInput(CodingErrorAction.REPORT)
                    .onUnmappableCharacter(CodingErrorAction.REPORT)
                LocalText.Present(text = decoder.decode(ByteBuffer.wrap(localFile.readBytes())).toString())
            }
        }
    } catch (_: CharacterCodingException) {
        LocalText.NotReadable(reason = "the text is not UTF-8")
    } catch (error: IOException) {
        LocalText.NotReadable(reason = reason(error = error))
    } catch (error: SecurityException) {
        LocalText.NotReadable(reason = reason(error = error))
    }

    override fun writeLocal(text: String): String? {
        if (localFile.isDirectory) {
            return "a folder has the name of the file"
        }
        val temporary = File(localFile.parentFile, localFile.name + ".tmp")
        return try {
            localFile.parentFile?.mkdirs()
            temporary.writeText(text)
            Files.move(
                temporary.toPath(),
                localFile.toPath(),
                StandardCopyOption.REPLACE_EXISTING,
                StandardCopyOption.ATOMIC_MOVE,
            )
            null
        } catch (error: IOException) {
            temporary.delete()
            reason(error = error)
        } catch (error: SecurityException) {
            temporary.delete()
            reason(error = error)
        }
    }

    /** The reason of an error of the file system. It has the path and the error of the system, not the content. */
    private fun reason(error: Exception): String = error.message ?: error.javaClass.simpleName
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
