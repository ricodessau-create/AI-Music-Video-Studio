package com.example.aivideostudio.rico

import android.annotation.SuppressLint
import android.content.Context
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.coroutines.coroutineContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext

/** Einfache WAV-Dateien: 16 Bit, ein Kanal. */
object Wav {
    private const val MARK = "KI-generiert / AI-generated (RicoDessau Music Video Studio)"

    fun of(pcm: ByteArray, rate: Int): ByteArray = ByteBuffer.allocate(44 + pcm.size).order(ByteOrder.LITTLE_ENDIAN).apply {
        put("RIFF".toByteArray()); putInt(36 + pcm.size); put("WAVEfmt ".toByteArray()); putInt(16)
        putShort(1); putShort(1); putInt(rate); putInt(rate * 2); putShort(2); putShort(16)
        put("data".toByteArray()); putInt(pcm.size); put(pcm)
    }.array()

    /** Erzeugte Sprache trägt eine maschinenlesbare Kennzeichnung (Art. 50 KI-Verordnung). */
    fun marked(wav: ByteArray): ByteArray {
        val text = MARK.toByteArray().let { it + ByteArray(2 - it.size % 2) }
        val list = ByteBuffer.allocate(20 + text.size).order(ByteOrder.LITTLE_ENDIAN).apply {
            put("LIST".toByteArray()); putInt(12 + text.size); put("INFOICMT".toByteArray()); putInt(text.size); put(text)
        }.array()
        val body = if (wav.size % 2 == 0) wav else wav + 0
        return (body + list).also { ByteBuffer.wrap(it).order(ByteOrder.LITTLE_ENDIAN).putInt(4, it.size - 8) }
    }
}

/** Die eigene Stimme: nur mit vorgelesener Einwilligung, nur auf diesem Handy. */
class RicoVoice(private val context: Context) {
    private val folder get() = File(context.noBackupFilesDir, "rico_stimme")
    private val sample get() = File(folder, "stimme.wav")
    private val script get() = File(folder, "stimme.txt")

    fun exists() = sample.exists() && script.exists()

    fun forget() {
        folder.deleteRecursively()
    }

    /** Nimmt auf, bis der Auftrag abgebrochen wird, höchstens eine Minute. */
    @SuppressLint("MissingPermission")
    suspend fun record(stopped: () -> Boolean): ByteArray = withContext(Dispatchers.IO) {
        val size = maxOf(AudioRecord.getMinBufferSize(RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT), RATE)
        val recorder = AudioRecord(MediaRecorder.AudioSource.VOICE_RECOGNITION, RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, size)
        check(recorder.state == AudioRecord.STATE_INITIALIZED) { "Das Mikrofon ist gerade nicht verfügbar." }
        val out = ByteArrayOutputStream()
        val buffer = ByteArray(4800)
        try {
            recorder.startRecording()
            while (coroutineContext.isActive && !stopped() && out.size() < RATE * 2 * 60) {
                val read = recorder.read(buffer, 0, buffer.size)
                if (read < 0) error("Die Aufnahme ist abgebrochen.")
                out.write(buffer, 0, read)
            }
        } finally {
            runCatching { recorder.stop() }
            recorder.release()
        }
        out.toByteArray()
    }

    /** Speichert die Aufnahme nur, wenn darin der vorgegebene Text gesprochen wird. */
    suspend fun enroll(brain: RicoBrain, pcm: ByteArray, reading: Reading) {
        require(pcm.size >= RATE * 2 * 5) { "Die Aufnahme ist zu kurz. Lies den ganzen Text vor." }
        val piece = RATE * 2 * 28
        val heard = (0 until pcm.size step piece).map { at ->
            pcm.copyOfRange(at, minOf(pcm.size, at + piece))
        }.filter { it.size > RATE }.map { brain.listen(Wav.of(it, RATE)) }.joinToString(" ")
        require(VoiceText.matches(heard, reading)) { "In der Aufnahme habe ich nicht den angezeigten Text erkannt. Bitte lies ihn noch einmal deutlich vor." }
        withContext(Dispatchers.IO) {
            folder.mkdirs()
            sample.writeBytes(Wav.of(pcm, RATE))
            script.writeText(reading.text)
        }
    }

    suspend fun speak(brain: RicoBrain, text: String): File {
        require(exists()) { "Nimm zuerst deine Stimme auf." }
        val folder = File(context.getExternalFilesDir(null), "rendered_videos").apply { mkdirs() }
        val raw = File(context.cacheDir, "sprache.wav")
        try {
            brain.speak(text.take(1500), sample, script.readText(), raw)
            return withContext(Dispatchers.IO) {
                File(folder, "rico_Stimme_${System.currentTimeMillis()}.wav").apply { writeBytes(Wav.marked(raw.readBytes())) }
            }
        } finally {
            raw.delete()
        }
    }

    companion object {
        const val RATE = 24_000
    }
}
