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

/** The name of the file with the audio devices that the app saw. */
const val DEVICES_FILE: String = "devices.json"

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

    private val devicesFile: File = File(localFile.parentFile, DEVICES_FILE)

    override fun readDevices(): String? = try {
        if (devicesFile.isFile) devicesFile.readText() else null
    } catch (_: IOException) {
        null
    } catch (_: SecurityException) {
        null
    }

    override fun writeDevices(text: String): String? = write(target = devicesFile, text = text)

    override fun writeLocal(text: String): String? = write(target = localFile, text = text)

    /** Writes the file in one step. Gives the reason of a failure: the file from before stays then. */
    private fun write(target: File, text: String): String? {
        if (target.isDirectory) {
            return "a folder has the name of the file"
        }
        val temporary = File(target.parentFile, target.name + ".tmp")
        return try {
            target.parentFile?.mkdirs()
            temporary.writeText(text)
            Files.move(
                temporary.toPath(),
                target.toPath(),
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
