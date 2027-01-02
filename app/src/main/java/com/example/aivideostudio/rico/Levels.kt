package com.example.aivideostudio.rico

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.media.AudioFormat
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import android.webkit.MimeTypeMap
import java.io.ByteArrayOutputStream
import java.nio.ByteOrder
import kotlin.coroutines.coroutineContext
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

/** Liest Lautstärke und Bildeindruck, ohne ganze Dateien in den Speicher zu laden. */
object Levels {
    private const val STEP = 0.01

    /** Lautstärke in 10-ms-Schritten, 0 bis 1; null ohne Tonspur. */
    suspend fun sound(context: Context, uri: Uri): Track? {
        val values = ArrayList<Float>()
        var window = 1
        var used = 0
        var sum = 0.0
        val rate = decode(context, uri, 0.0, Double.MAX_VALUE) { sample, rate ->
            window = max(1, (rate * STEP).toInt())
            sum += sample * sample
            if (++used >= window) {
                values.add(sqrt(sum / used).toFloat())
                sum = 0.0
                used = 0
            }
        } ?: return null
        // 11.025 und 22.05 kHz gehen nicht glatt auf, deshalb die echte Schrittweite.
        return Track(window.toDouble() / rate, values.toFloatArray())
    }

    /** Ein Stück Ton als WAV, so wie Rico es hören kann. */
    suspend fun wav(context: Context, uri: Uri, start: Double, duration: Double): ByteArray? {
        var samples = FloatArray(0)
        var size = 0
        val rate = decode(context, uri, start, start + duration) { sample, rate ->
            if (samples.isEmpty()) samples = FloatArray((duration * rate).toInt() + rate)
            if (size < samples.size) samples[size++] = sample.toFloat()
        } ?: return null
        return if (size < rate / 2) null else Wav.of(Judge.to16k(samples.copyOf(size), rate), 16_000)
    }

    /** Gibt jeden Mono-Wert einzeln weiter und liefert die Abtastrate; null ohne Tonspur. */
    private suspend fun decode(context: Context, uri: Uri, from: Double, until: Double, onSample: (Double, Int) -> Unit): Int? = withContext(Dispatchers.Default) {
        val extractor = MediaExtractor()
        var codec: MediaCodec? = null
        try {
            extractor.setDataSource(context, uri, null)
            val index = (0 until extractor.trackCount).firstOrNull {
                extractor.getTrackFormat(it).getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true
            } ?: return@withContext null
            extractor.selectTrack(index)
            if (from > 0) extractor.seekTo((from * 1_000_000).toLong(), MediaExtractor.SEEK_TO_PREVIOUS_SYNC)
            val format = extractor.getTrackFormat(index)
            val decoder = MediaCodec.createDecoderByType(format.getString(MediaFormat.KEY_MIME)!!)
            codec = decoder
            decoder.configure(format, null, null, 0)
            decoder.start()
            var rate = format.getInteger(MediaFormat.KEY_SAMPLE_RATE)
            var channels = format.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
            var float = false
            val info = MediaCodec.BufferInfo()
            var fed = false
            while (true) {
                coroutineContext.ensureActive()
                if (!fed) {
                    val input = decoder.dequeueInputBuffer(5000)
                    if (input >= 0) {
                        val size = extractor.readSampleData(decoder.getInputBuffer(input)!!, 0)
                        if (size < 0 || extractor.sampleTime / 1e6 > until) {
                            decoder.queueInputBuffer(input, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            fed = true
                        } else {
                            decoder.queueInputBuffer(input, 0, size, extractor.sampleTime, 0)
                            extractor.advance()
                        }
                    }
                }
                val output = decoder.dequeueOutputBuffer(info, 5000)
                if (output == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                    val real = decoder.outputFormat
                    rate = real.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                    channels = real.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                    float = real.containsKey(MediaFormat.KEY_PCM_ENCODING) && real.getInteger(MediaFormat.KEY_PCM_ENCODING) == AudioFormat.ENCODING_PCM_FLOAT
                } else if (output >= 0) {
                    val buffer = decoder.getOutputBuffer(output)!!.order(ByteOrder.nativeOrder())
                    buffer.position(info.offset)
                    buffer.limit(info.offset + info.size)
                    repeat(info.size / (if (float) 4 else 2) / channels) {
                        var sum = 0.0
                        repeat(channels) { sum += if (float) buffer.float.toDouble() else buffer.short / 32768.0 }
                        onSample(sum / channels, rate)
                    }
                    decoder.releaseOutputBuffer(output, false)
                    if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) break
                }
            }
            rate
        } finally {
            runCatching { codec?.stop() }
            codec?.release()
            extractor.release()
        }
    }

    /** Vier Bilder eines Stücks auf einem Blatt. */
    suspend fun sheet(context: Context, uri: Uri, image: Boolean, start: Double, duration: Double): ByteArray? = withContext(Dispatchers.Default) {
        val sheet = Bitmap.createBitmap(768, 432, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(sheet)
        val paint = Paint(Paint.FILTER_BITMAP_FLAG)
        fun draw(bitmap: Bitmap, left: Int, top: Int, width: Int, height: Int) {
            val scale = min(width.toFloat() / bitmap.width, height.toFloat() / bitmap.height)
            val w = (bitmap.width * scale).toInt()
            val h = (bitmap.height * scale).toInt()
            val x = left + (width - w) / 2
            val y = top + (height - h) / 2
            canvas.drawBitmap(bitmap, null, Rect(x, y, x + w, y + h), paint)
        }
        if (image) {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
            val options = BitmapFactory.Options().apply { inSampleSize = max(1, max(bounds.outWidth, bounds.outHeight) / 1024) }
            val bitmap = context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, options) } ?: return@withContext null
            draw(bitmap, 0, 0, 768, 432)
        } else {
            val retriever = MediaMetadataRetriever()
            try {
                retriever.setDataSource(context, uri)
                val found = (0 until 4).count { i ->
                    val bitmap = frame(retriever, ((start + duration * (i + 0.5) / 4) * 1_000_000).toLong(), 384)
                    if (bitmap != null) draw(bitmap, i % 2 * 384, i / 2 * 216, 384, 216)
                    bitmap != null
                }
                if (found == 0) return@withContext null
            } finally {
                retriever.release()
            }
        }
        ByteArrayOutputStream().also { sheet.compress(Bitmap.CompressFormat.JPEG, 85, it) }.toByteArray()
    }

    /** Manche Dateien melden keinen Typ, dann zählt die Endung. */
    fun type(context: Context, uri: Uri): String? = context.contentResolver.getType(uri)
        ?: MimeTypeMap.getSingleton().getMimeTypeFromExtension(uri.lastPathSegment.orEmpty().substringAfterLast('.').lowercase())

    suspend fun footage(context: Context, uri: Uri, sound: Boolean, pictures: Boolean, onPart: (Float) -> Unit): Footage = withContext(Dispatchers.Default) {
        if (type(context, uri)?.startsWith("image/") == true) return@withContext Footage(0.0, true, null, null, null)
        val retriever = MediaMetadataRetriever()
        try {
            retriever.setDataSource(context, uri)
            require(retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_HAS_VIDEO) != null) { "Eine der Dateien ist kein Video." }
            val duration = (retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0) / 1000.0
            require(duration > 0) { "Eine der Dateien kann nicht gelesen werden." }
            var brightness: Track? = null
            var change: Track? = null
            if (pictures) {
                val step = max(1.0, duration / 120)
                val steps = max(1, (duration / step).toInt())
                val light = FloatArray(steps)
                val moved = FloatArray(steps)
                var before: IntArray? = null
                for (i in 0 until steps) {
                    coroutineContext.ensureActive()
                    val at = ((i + 0.5) * step * 1_000_000).toLong()
                    val now = frame(retriever, at, 64)?.let(::grey)
                    light[i] = now?.average()?.toFloat() ?: light.getOrElse(i - 1) { 128f }
                    val last = before
                    moved[i] = if (now != null && last != null) now.indices.sumOf { abs(now[it] - last[it]) } / now.size.toFloat() else 10f
                    before = now ?: before
                    onPart((i + 1f) / steps)
                }
                brightness = Track(step, light)
                change = Track(step, moved)
            }
            Footage(duration, false, brightness, change, if (sound) sound(context, uri) else null)
        } finally {
            retriever.release()
        }
    }

    private fun frame(retriever: MediaMetadataRetriever, at: Long, size: Int): Bitmap? = runCatching {
        if (Build.VERSION.SDK_INT >= 27) retriever.getScaledFrameAtTime(at, MediaMetadataRetriever.OPTION_CLOSEST, size, size)
        else retriever.getFrameAtTime(at, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
    }.getOrNull()

    private fun grey(bitmap: Bitmap): IntArray {
        val small = Bitmap.createScaledBitmap(bitmap, 32, 32, true).copy(Bitmap.Config.ARGB_8888, false)
        val pixels = IntArray(32 * 32)
        small.getPixels(pixels, 0, 32, 0, 0, 32, 32)
        return IntArray(pixels.size) { val p = pixels[it]; ((p shr 16 and 255) * 30 + (p shr 8 and 255) * 59 + (p and 255) * 11) / 100 }
    }
}
