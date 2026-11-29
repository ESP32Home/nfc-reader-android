package io.github.esp32home.nfcreader

import android.content.Context
import android.net.Uri
import android.os.Environment
import android.webkit.MimeTypeMap
import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.util.Locale

internal data class FolderSound(val name: String, val uri: Uri)

internal object SoundFolder {
    const val NAME = "NFC-Reader"

    @Suppress("DEPRECATION") // Android/media is directly accessible through USB file transfer.
    @Synchronized
    fun list(context: Context): List<FolderSound> {
        val base = context.externalMediaDirs.firstOrNull()
            ?: throw IOException("Phone storage is unavailable.")
        if (Environment.getExternalStorageState(base) != Environment.MEDIA_MOUNTED)
            throw IOException("Phone storage is unavailable.")
        val folder = File(base, NAME)
        if (!folder.isDirectory && !folder.mkdirs()) throw IOException("Could not open the sound folder.")
        val prefs = context.getSharedPreferences("sound_folder", Context.MODE_PRIVATE)
        if (!prefs.getBoolean("seeded", false)) {
            for (name in context.assets.list(NAME).orEmpty()) {
                val dest = File(folder, name)
                if (dest.exists()) continue
                val temp = File.createTempFile(".starter-", ".tmp", folder)
                try {
                    context.assets.open("$NAME/$name").use { input ->
                        temp.outputStream().use { output -> input.copyTo(output) }
                    }
                    if (!dest.exists()) Files.move(temp.toPath(), dest.toPath())
                } finally {
                    temp.delete()
                }
            }
            prefs.edit().putBoolean("seeded", true).apply()
        }
        val files = folder.listFiles() ?: throw IOException("Could not read the sound folder.")
        return files.filter { file ->
            val type = MimeTypeMap.getSingleton().getMimeTypeFromExtension(file.extension.lowercase(Locale.ROOT))
            file.isFile && !file.isHidden && type?.startsWith("audio/") == true
        }.sortedBy { it.name.lowercase(Locale.ROOT) }
            .map { FolderSound(it.name, Uri.fromFile(it)) }
    }
}
