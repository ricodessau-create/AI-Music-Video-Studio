package com.example.aivideostudio.render

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import java.io.ByteArrayOutputStream
import java.io.File

/** Bereitet die Figurenbilder für die Videomodelle auf, nie auf weißem Grund. */
object ReferenceImages {

    fun isCutOut(bitmap: Bitmap): Boolean =
        CutOut.isPlain(pixels(bitmap), bitmap.width, bitmap.height)

    /** Ganzes Bild im Videoformat, freie Flächen dunkel. */
    fun whole(path: String, width: Int, height: Int, parts: List<Int>? = null): Pair<String, ByteArray>? {
        val decoded = BitmapFactory.decodeFile(path)?.let { only(it, parts) } ?: return null
        val source = withoutBackground(decoded) ?: decoded
        val scale = minOf(width.toFloat() / source.width, height.toFloat() / source.height)
        val left = (width - source.width * scale) / 2f
        val top = (height - source.height * scale) / 2f
        return render("ref" + parts.orEmpty().joinToString("") { "p$it" } + "_", path, source, width, height, scale, left, top)
    }

    /** Nur die gewünschten Figurenbilder des Blatts, damit das Modell niemanden verwechselt. */
    private fun only(sheet: Bitmap, parts: List<Int>?): Bitmap {
        if (parts.isNullOrEmpty()) return sheet
        val columns = CutOut.sheetParts(pixels(sheet), sheet.width, sheet.height)
        val wanted = parts.mapNotNull { columns.getOrNull(it) }
        if (columns.size < 2 || wanted.size < parts.size) return sheet
        val gap = 16
        val result = Bitmap.createBitmap(wanted.sumOf { it.last - it.first + 1 } + gap * (wanted.size - 1), sheet.height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(result)
        canvas.drawColor(Color.rgb(16, 20, 27))
        var left = 0
        for (column in wanted) {
            val width = column.last - column.first + 1
            canvas.drawBitmap(sheet, Rect(column.first, 0, column.last + 1, sheet.height), Rect(left, 0, left + width, sheet.height), null)
            left += width + gap
        }
        sheet.recycle()
        return result
    }

    /** Für Gesang: Kopf und Oberkörper, damit die Lippen zu sehen sind. */
    fun singer(path: String, width: Int, height: Int): Pair<String, ByteArray>? {
        val decoded = BitmapFactory.decodeFile(path) ?: return null
        val cutOut = withoutBackground(decoded)
        val crop = cutOut?.let {
            CutOut.portrait(pixels(it), it.width, it.height, width.toFloat() / height)
        }
        if (cutOut != null && crop != null) {
            val scale = height / crop.height
            return render("face", path, cutOut, width, height, scale, -crop.left * scale, -crop.top * scale)
        }
        // Echte Umgebung: Format füllen, beschnitten wird vor allem unten, damit das Gesicht bleibt.
        val source = cutOut ?: decoded
        val scale = maxOf(width.toFloat() / source.width, height.toFloat() / source.height)
        val left = (width - source.width * scale) / 2f
        val top = (height - source.height * scale) * 0.15f
        return render("face", path, source, width, height, scale, left, top)
    }

    private fun withoutBackground(source: Bitmap): Bitmap? {
        val pixels = pixels(source)
        if (!CutOut.isPlain(pixels, source.width, source.height)) return null
        CutOut.removeBackground(pixels, source.width, source.height)
        val result = Bitmap.createBitmap(pixels, source.width, source.height, Bitmap.Config.ARGB_8888)
        source.recycle()
        return result
    }

    private fun pixels(bitmap: Bitmap): IntArray {
        val pixels = IntArray(bitmap.width * bitmap.height)
        bitmap.getPixels(pixels, 0, bitmap.width, 0, 0, bitmap.width, bitmap.height)
        return pixels
    }

    private fun render(
        prefix: String, path: String, source: Bitmap, width: Int, height: Int, scale: Float, left: Float, top: Float
    ): Pair<String, ByteArray> {
        val target = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(target)
        val night = Paint()
        night.shader = LinearGradient(
            0f, 0f, 0f, height.toFloat(),
            intArrayOf(Color.rgb(12, 18, 28), Color.rgb(44, 58, 74), Color.rgb(16, 20, 27)),
            floatArrayOf(0f, 0.6f, 1f),
            Shader.TileMode.CLAMP
        )
        canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), night)
        canvas.drawBitmap(
            source,
            null,
            RectF(left, top, left + source.width * scale, top + source.height * scale),
            Paint(Paint.FILTER_BITMAP_FLAG)
        )
        val output = ByteArrayOutputStream()
        target.compress(Bitmap.CompressFormat.PNG, 100, output)
        source.recycle()
        target.recycle()
        // Eigener Name je Fassung, sonst nimmt der Server womöglich das alte Bild.
        return "${prefix}2_${File(path).nameWithoutExtension}_${width}x$height.png" to output.toByteArray()
    }
}
