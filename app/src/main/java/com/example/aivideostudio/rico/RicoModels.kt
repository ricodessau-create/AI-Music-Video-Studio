package com.example.aivideostudio.rico

import android.app.ActivityManager
import android.content.Context
import android.os.Build
import android.os.StatFs
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.example.aivideostudio.render.RenderNotifications
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.security.MessageDigest
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlin.coroutines.coroutineContext
import okhttp3.OkHttpClient
import okhttp3.Request

data class ModelFile(val url: String, val name: String, val size: Long, val sha256: String)

enum class Pack { TALK, VOICE }

/** Ricos Modelle. Sie werden einmal geladen und liegen nur in der App. */
object RicoModels {
    private const val HF = "https://huggingface.co"
    private const val GB = 1_000_000_000L

    private val SMALL = ModelFile(
        "$HF/unsloth/gemma-4-E2B-it-GGUF/resolve/main/gemma-4-E2B-it-Q4_K_M.gguf", "gemma-4-E2B-it-Q4_K_M.gguf",
        3_106_738_272, "740185b21d22ceb83a11c3aa62ad5842ef32c70f6096d756bbee85a1e4ec34b8"
    )
    private val SMALL_EARS = ModelFile(
        "$HF/unsloth/gemma-4-E2B-it-GGUF/resolve/main/mmproj-F16.gguf", "gemma-4-E2B-mmproj-F16.gguf",
        985_654_080, "140be8d7849741f88c50757d529b84373ee8e27052cc2236855b537f4a8215fa"
    )
    private val LARGE = ModelFile(
        "$HF/unsloth/gemma-4-E4B-it-GGUF/resolve/main/gemma-4-E4B-it-Q4_K_M.gguf", "gemma-4-E4B-it-Q4_K_M.gguf",
        4_977_171_584, "85a896a047553e842f25297ee5b031d64ff30147d9c4af17b1e4b394cd1fab87"
    )
    private val LARGE_EARS = ModelFile(
        "$HF/unsloth/gemma-4-E4B-it-GGUF/resolve/main/mmproj-F16.gguf", "gemma-4-E4B-mmproj-F16.gguf",
        990_372_672, "ddf46c21d7078e95338cfc22306b19b276a29a5ad089023449dd54d4b6170a51"
    )
    val SPEAKER = ModelFile(
        "$HF/ggml-org/Qwen3-TTS-12Hz-1.7B-Base-GGUF/resolve/main/Qwen3-TTS-12Hz-1.7B-Base-Q8_0.gguf", "Qwen3-TTS-Q8_0.gguf",
        1_847_874_400, "ac7931aeb2e7aad1a6ed6602d353a5679c9d096b18ce8204ac730a8408d572e1"
    )
    val SPEAKER_VOICE = ModelFile(
        "$HF/ggml-org/Qwen3-TTS-12Hz-1.7B-Base-GGUF/resolve/main/mmproj-Qwen3-TTS-12Hz-1.7B-Base-Q8_0.gguf", "Qwen3-TTS-mmproj-Q8_0.gguf",
        446_422_912, "6fd65188839bcd6ecc91b277ad471e22a0edfada4699a0fe82f1165c18cfcce2"
    )

    private fun memory(context: Context): Long = ActivityManager.MemoryInfo().also {
        (context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager).getMemoryInfo(it)
    }.totalMem

    /** Ab etwa 12 GB Arbeitsspeicher passt das größere Modell. */
    private fun large(context: Context) = memory(context) >= 11 * GB

    /** Grund, warum Rico auf diesem Handy nicht laufen kann. */
    fun problem(context: Context): String? = when {
        Build.VERSION.SDK_INT < 28 -> "Rico braucht Android 9 oder neuer."
        "arm64-v8a" !in Build.SUPPORTED_64_BIT_ABIS -> "Rico braucht ein 64-Bit-Handy."
        memory(context) < 5_300_000_000 -> "Rico braucht mindestens 6 GB Arbeitsspeicher."
        else -> null
    }

    fun mind(context: Context) = if (large(context)) LARGE else SMALL
    fun ears(context: Context) = if (large(context)) LARGE_EARS else SMALL_EARS

    fun files(context: Context, pack: Pack) = when (pack) {
        Pack.TALK -> listOf(mind(context))
        Pack.VOICE -> listOf(mind(context), ears(context), SPEAKER, SPEAKER_VOICE)
    }

    fun directory(context: Context) = File(context.noBackupFilesDir, "rico_modelle")
    fun file(context: Context, model: ModelFile) = File(directory(context), model.name)
    fun present(context: Context, model: ModelFile) = file(context, model).length() == model.size
    fun ready(context: Context, pack: Pack) = problem(context) == null && files(context, pack).all { present(context, it) }

    fun missingBytes(context: Context, pack: Pack): Long =
        files(context, pack).filterNot { present(context, it) }.sumOf { it.size - part(context, it).length() }

    fun part(context: Context, model: ModelFile) = File(directory(context), model.name + ".teil")
    fun gigabytes(bytes: Long) = "%.1f GB".format(java.util.Locale.GERMANY, bytes / 1e9)

    /** Setzt einen abgebrochenen Download fort und prüft die Datei, bevor sie benutzt wird. */
    suspend fun download(context: Context, model: ModelFile, onBytes: suspend (Long) -> Unit) = withContext(Dispatchers.IO) {
        if (present(context, model)) return@withContext
        directory(context).mkdirs()
        val part = part(context, model)
        if (part.length() > model.size) part.delete()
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
        if (done < model.size) {
            val request = Request.Builder().url(model.url).apply { if (done > 0) header("Range", "bytes=$done-") }.build()
            CLIENT.newCall(request).execute().use { response ->
                if (!response.isSuccessful) throw IOException("Der Download antwortet mit ${response.code}.")
                if (done > 0 && response.code != 206) {
                    part.delete(); digest.reset(); done = 0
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
        if (done < model.size) throw IOException("Die Verbindung ist abgebrochen. Tippe noch einmal auf Laden, es geht dort weiter.")
        val hash = digest.digest().joinToString("") { "%02x".format(it) }
        if (done != model.size || hash != model.sha256) {
            part.delete()
            throw IOException("Die Datei kam beschädigt an. Bitte lade sie noch einmal.")
        }
        if (!part.renameTo(file(context, model))) throw IOException("Die Datei konnte nicht gespeichert werden.")
    }

    fun freeBytes(context: Context): Long = directory(context).let { it.mkdirs(); StatFs(it.path).availableBytes }

    private val CLIENT = OkHttpClient.Builder().connectTimeout(30, TimeUnit.SECONDS).readTimeout(60, TimeUnit.SECONDS).build()
}

/** Lädt im Hintergrund weiter, auch wenn die App zu ist. */
class RicoDownloadWorker(context: Context, parameters: WorkerParameters) : CoroutineWorker(context, parameters) {
    override suspend fun doWork(): Result = try {
        val pack = Pack.valueOf(inputData.getString(KEY_PACK)!!)
        val context = applicationContext
        val need = RicoModels.missingBytes(context, pack)
        if (RicoModels.freeBytes(context) < need + 1_000_000_000) {
            throw IOException("Zu wenig Speicherplatz. Gebraucht werden ${RicoModels.gigabytes(need + 1_000_000_000)}, frei sind ${RicoModels.gigabytes(RicoModels.freeBytes(context))}.")
        }
        val files = RicoModels.files(context, pack)
        val total = files.sumOf { it.size }
        var before = 0L
        var shown = 0L
        show(0)
        for (model in files) {
            RicoModels.download(context, model) { done ->
                val now = System.currentTimeMillis()
                if (now - shown > 1000) { shown = now; show(((before + done) * 100 / total).toInt()) }
            }
            before += model.size
        }
        Result.success()
    } catch (exception: CancellationException) {
        throw exception
    } catch (exception: Exception) {
        Result.failure(workDataOf(KEY_ERROR to (exception.message ?: "Der Download ist fehlgeschlagen.")))
    }

    private suspend fun show(percent: Int) {
        setProgress(workDataOf(KEY_PERCENT to percent))
        // Ist die App gerade zu, darf Android den Vordergrunddienst ablehnen; geladen wird trotzdem.
        runCatching { setForeground(RenderNotifications.buildForegroundInfo(applicationContext, "$percent %", percent, "Rico wird geladen", 4202)) }
    }

    companion object {
        const val WORK = "rico_download"
        const val KEY_PACK = "pack"
        const val KEY_PERCENT = "percent"
        const val KEY_ERROR = "error"

        fun start(context: Context, pack: Pack) {
            WorkManager.getInstance(context).enqueueUniqueWork(
                WORK, ExistingWorkPolicy.REPLACE,
                OneTimeWorkRequestBuilder<RicoDownloadWorker>().setInputData(workDataOf(KEY_PACK to pack.name)).build()
            )
        }
    }
}
