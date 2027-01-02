package com.example.aivideostudio.rico

import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.security.MessageDigest
import java.util.concurrent.TimeUnit
import kotlin.coroutines.coroutineContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request

/** Lädt große Dateien fortsetzbar und gibt sie erst nach der Prüfung frei. */
object Fetch {
    val CLIENT: OkHttpClient = OkHttpClient.Builder().connectTimeout(30, TimeUnit.SECONDS).readTimeout(60, TimeUnit.SECONDS).build()

    fun part(target: File) = File(target.path + ".teil")

    suspend fun file(url: String, target: File, size: Long, sha256: String, onBytes: suspend (Long) -> Unit = {}) = withContext(Dispatchers.IO) {
        if (target.length() == size) return@withContext
        target.parentFile?.mkdirs()
        val part = part(target)
        if (part.length() > size) part.delete()
        val digest = MessageDigest.getInstance("SHA-256")
        val buffer = ByteArray(1 shl 18)
        if (part.exists()) part.inputStream().use { input ->
            while (true) {
                coroutineContext.ensureActive()
                val read = input.read(buffer)
                if (read < 0) break
                digest.update(buffer, 0, read)
            }
        }
        var done = part.length()
        if (done < size) {
            val request = Request.Builder().url(url).apply { if (done > 0) header("Range", "bytes=$done-") }.build()
            CLIENT.newCall(request).execute().use { response ->
                if (!response.isSuccessful) throw IOException("Der Download antwortet mit ${response.code}.")
                if (done > 0 && response.code != 206) {
                    part.delete()
                    digest.reset()
                    done = 0
                }
                val input = response.body?.byteStream() ?: throw IOException("Der Download ist leer.")
                FileOutputStream(part, true).use { output ->
                    while (true) {
                        coroutineContext.ensureActive()
                        val read = input.read(buffer)
                        if (read < 0) break
                        output.write(buffer, 0, read)
                        digest.update(buffer, 0, read)
                        done += read
                        onBytes(done)
                    }
                }
            }
        }
        if (done < size) throw IOException("Die Verbindung ist abgebrochen. Tippe noch einmal auf Laden, es geht dort weiter.")
        val hash = digest.digest().joinToString("") { "%02x".format(it) }
        if (done != size || !hash.equals(sha256, ignoreCase = true)) {
            part.delete()
            throw IOException("Die Datei kam beschädigt an. Bitte lade sie noch einmal.")
        }
        if (!part.renameTo(target)) throw IOException("Die Datei konnte nicht gespeichert werden.")
    }
}
