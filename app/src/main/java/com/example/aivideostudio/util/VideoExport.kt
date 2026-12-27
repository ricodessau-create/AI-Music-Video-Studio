package com.example.aivideostudio.util

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.core.content.FileProvider
import java.io.File

/** Videos abspielen, teilen und in die Galerie speichern. */
object VideoExport {

    fun fileName(projectName: String): String {
        val clean = projectName.replace(Regex("[^\\p{L}\\p{N} _-]"), "").trim()
        return (clean.ifEmpty { "Musikvideo" }) + ".mp4"
    }

    /** Ab Android 10 ohne Berechtigung direkt nach Filme/MusicVideoStudio. */
    fun saveToGallery(context: Context, file: File, name: String): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return false
        val resolver = context.contentResolver
        val values = ContentValues().apply {
            put(MediaStore.Video.Media.DISPLAY_NAME, name)
            put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
            put(MediaStore.Video.Media.RELATIVE_PATH, Environment.DIRECTORY_MOVIES + "/MusicVideoStudio")
            put(MediaStore.Video.Media.IS_PENDING, 1)
        }
        val target = resolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, values) ?: return false
        return try {
            check(copyTo(context, file, target))
            resolver.update(target, ContentValues().apply { put(MediaStore.Video.Media.IS_PENDING, 0) }, null, null)
            true
        } catch (_: Exception) {
            resolver.delete(target, null, null)
            false
        }
    }

    fun copyTo(context: Context, file: File, target: Uri): Boolean =
        try {
            context.contentResolver.openOutputStream(target)?.use { output ->
                file.inputStream().use { it.copyTo(output) }
                true
            } ?: false
        } catch (_: Exception) {
            false
        }

    fun play(context: Context, file: File) {
        val intent = Intent(Intent.ACTION_VIEW)
            .setDataAndType(uri(context, file), "video/mp4")
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        start(context, intent)
    }

    fun share(context: Context, file: File) {
        val intent = Intent(Intent.ACTION_SEND)
            .setType("video/mp4")
            .putExtra(Intent.EXTRA_STREAM, uri(context, file))
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        start(context, Intent.createChooser(intent, "Video teilen"))
    }

    private fun uri(context: Context, file: File): Uri =
        FileProvider.getUriForFile(context, context.packageName + ".fileprovider", file)

    private fun start(context: Context, intent: Intent) {
        try {
            context.startActivity(intent)
        } catch (_: Exception) {
            android.widget.Toast.makeText(context, "Keine passende App gefunden.", android.widget.Toast.LENGTH_LONG).show()
        }
    }
}
