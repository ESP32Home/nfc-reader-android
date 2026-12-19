package io.github.esp32home.nfcreader

import android.content.Context
import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URI

internal data class LibrarySettings(val server: String, val phone: String) {
    companion object {
        private val phonePattern = Regex("[a-z0-9][a-z0-9-]{0,31}")

        fun read(context: Context): LibrarySettings? {
            val prefs = context.getSharedPreferences("library_sync", Context.MODE_PRIVATE)
            val server = prefs.getString("server_url", null) ?: return null
            val phone = prefs.getString("phone_name", null) ?: return null
            return runCatching { validate(server, phone) }.getOrNull()
        }

        fun validate(address: String, name: String): LibrarySettings {
            val server = address.trim().trimEnd('/')
            val uri = URI(server)
            val host = uri.host ?: throw IllegalArgumentException("Enter the server URL, including http:// or https://.")
            require(uri.scheme == "https" || uri.scheme == "http" && privateAddress(host)) {
                "Use HTTPS or the server's private LAN IPv4 address."
            }
            require(uri.userInfo == null && uri.path.isEmpty() && uri.query == null && uri.fragment == null &&
                (uri.port == -1 || uri.port in 1..65535)) { "Enter only the server address and optional port." }
            val phone = name.trim().lowercase(java.util.Locale.ROOT)
            require(phonePattern.matches(phone)) { "Use a short phone name with letters, digits or hyphens." }
            return LibrarySettings(server, phone)
        }

        private fun privateAddress(host: String): Boolean {
            val parts = host.split('.').map { it.toIntOrNull() ?: return false }
            if (parts.size != 4 || parts.any { it !in 0..255 }) return false
            return parts[0] == 10 || parts[0] == 172 && parts[1] in 16..31 || parts[0] == 192 && parts[1] == 168
        }
    }

    fun save(context: Context) {
        val saved = context.getSharedPreferences("library_sync", Context.MODE_PRIVATE).edit()
            .putString("server_url", server).putString("phone_name", phone).commit()
        check(saved) { "Could not save library settings." }
    }

    fun <T> request(path: String, body: ByteArray? = null, read: (InputStream) -> T): T {
        val connection = URI.create("$server/api/library-sync/$path").toURL().openConnection() as HttpURLConnection
        try {
            connection.connectTimeout = 5_000
            connection.readTimeout = 15_000
            connection.instanceFollowRedirects = false
            if (body != null) {
                connection.requestMethod = "POST"
                connection.doOutput = true
                connection.setRequestProperty("Content-Type", "application/json")
                connection.setFixedLengthStreamingMode(body.size)
                connection.outputStream.use { it.write(body) }
            }
            val status = connection.responseCode
            if (status !in 200..299) throw IOException("Media Library returned HTTP $status.")
            return connection.inputStream.use(read)
        } finally {
            connection.disconnect()
        }
    }
}
