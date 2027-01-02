package com.example.aivideostudio.rico

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.ConnectivityManager
import android.widget.Toast
import androidx.core.content.FileProvider
import java.io.File
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.Request

class ReadyUpdate(val version: String, val file: File)

/** Lädt neue Fassungen im WLAN von selbst; das Installieren bestätigt Android immer mit dem Nutzer. */
object Updater {
    private const val BASE = "https://ricodessau.de/downloads/"

    suspend fun check(context: Context): ReadyUpdate? = try {
        val folder = File(context.cacheDir, "update")
        val current = context.packageManager.getPackageInfo(context.packageName, 0).versionName.orEmpty()
        val list = withContext(Dispatchers.IO) {
            Fetch.CLIENT.newCall(Request.Builder().url(BASE + "liste.json").build()).execute().use { if (it.isSuccessful) it.body?.string() else null }
        }
        val update = list?.let { UpdateList.find(it, current) }
        if (update == null) {
            if (list != null) folder.deleteRecursively()
            null
        } else {
            val target = File(folder, "${update.version}-${update.sha256.take(8)}.apk")
            val metered = (context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager).isActiveNetworkMetered
            if (!target.exists() && metered) null
            else {
                folder.listFiles()?.filterNot { it.name.startsWith(target.name) }?.forEach { it.delete() }
                Fetch.file(BASE + update.file, target, update.size, update.sha256)
                ReadyUpdate(update.version, target)
            }
        }
    } catch (exception: CancellationException) {
        throw exception
    } catch (_: Exception) {
        // Ohne Netz läuft die App einfach weiter.
        null
    }

    fun install(context: Context, update: ReadyUpdate) {
        val uri = FileProvider.getUriForFile(context, context.packageName + ".fileprovider", update.file)
        try {
            context.startActivity(
                Intent(Intent.ACTION_VIEW).setDataAndType(uri, "application/vnd.android.package-archive")
                    .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            )
        } catch (_: ActivityNotFoundException) {
            Toast.makeText(context, "Das Update ließ sich nicht öffnen.", Toast.LENGTH_LONG).show()
        }
    }
}
