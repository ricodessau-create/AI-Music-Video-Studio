package com.example.aivideostudio.horde

import android.graphics.BitmapFactory
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import java.io.File
import java.security.MessageDigest
import java.util.concurrent.atomic.AtomicInteger

/** Erzeugt die Szenenbilder und merkt sie sich, damit ein neuer Versuch dort weitermacht. */
class AiHordeSceneGenerator(
    private val client: AiHordeClient,
    private val cacheDirectory: File
) {

    /** @return Bildpfad je Szenen-ID */
    suspend fun generate(
        sceneIds: List<String>,
        prompts: List<String>,
        outputWidth: Int,
        outputHeight: Int,
        baseSeed: Long,
        onStatus: (done: Int, total: Int, status: String) -> Unit
    ): Map<String, String> = coroutineScope {
        require(sceneIds.size == prompts.size)
        cacheDirectory.mkdirs()

        val (width, height) = imageSize(outputWidth, outputHeight)
        val distinct = prompts.distinct()
        val models = client.preferredModels()
        val done = AtomicInteger(0)
        val slots = Semaphore(2)
        var lastError = "Kein Bild erzeugt."

        onStatus(0, distinct.size, "Aufträge werden gesendet")

        val files = distinct.map { prompt ->
            async {
                slots.withPermit {
                    val target = File(cacheDirectory, hash("$prompt|$width|$height|$baseSeed") + ".webp")
                    if (!isImage(target)) {
                        // Zweiter Versuch mit anderem Seed und ohne Modellwunsch
                        for (attempt in 0..1) {
                            try {
                                val bytes = client.generateImage(
                                    AiHordeImageRequest(
                                        prompt = prompt,
                                        width = width,
                                        height = height,
                                        seed = baseSeed + attempt,
                                        models = if (attempt == 0) models else emptyList()
                                    )
                                ) { status -> onStatus(done.get(), distinct.size, status) }
                                target.writeBytes(bytes)
                                break
                            } catch (cancellation: CancellationException) {
                                throw cancellation
                            } catch (exception: Exception) {
                                lastError = exception.message ?: lastError
                            }
                        }
                    }
                    onStatus(done.incrementAndGet(), distinct.size, "Bild fertig")
                    target.takeIf { isImage(it) }
                }
            }
        }.awaitAll()

        if (files.all { it == null }) {
            throw AiHordeException("KI-Bilder konnten nicht erzeugt werden. $lastError")
        }

        val byPrompt = distinct.indices.associate { index ->
            // Fehlt ein Bild, springt das nächstgelegene ein.
            val file = files[index] ?: files.indices
                .filter { files[it] != null }
                .minByOrNull { kotlin.math.abs(it - index) }
                ?.let { files[it] }
            distinct[index] to file!!.absolutePath
        }

        sceneIds.indices.associate { sceneIds[it] to byPrompt.getValue(prompts[it]) }
    }

    private fun isImage(file: File): Boolean {
        if (!file.isFile || file.length() <= 0L) return false
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.absolutePath, bounds)
        return bounds.outWidth > 0 && bounds.outHeight > 0
    }

    private fun hash(text: String): String =
        MessageDigest.getInstance("SHA-256")
            .digest(text.toByteArray())
            .take(16)
            .joinToString("") { "%02x".format(it) }

    companion object {
        fun imageSize(width: Int, height: Int): Pair<Int, Int> {
            val ratio = width.toFloat() / height.coerceAtLeast(1)
            return when {
                ratio > 1.2f -> 1024 to 576
                ratio < 0.8f -> 576 to 1024
                else -> 768 to 768
            }
        }
    }
}
