package com.example.aivideostudio.rico

import android.content.Context
import android.util.Base64
import java.io.File
import java.io.IOException
import java.net.InetAddress
import java.net.ServerSocket
import java.security.SecureRandom
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlin.concurrent.thread
import kotlin.coroutines.coroutineContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonObjectBuilder
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody

data class Turn(val mine: Boolean, val text: String)

/** Rico auf dem Handy: Das beiliegende Programm läuft nur lokal und nur, solange er gebraucht wird. */
class RicoBrain(private val context: Context) {
    private class Mind(val process: Process, val url: String, val key: String, val ears: Boolean)

    private val libraries = context.applicationInfo.nativeLibraryDir
    private val lock = Mutex()
    @Volatile private var mind: Mind? = null

    fun sleep() {
        mind?.process?.destroy()
        mind = null
    }

    /** Fertige Antwort als Text; [onText] bekommt den Zwischenstand. */
    /** Liest Anleitung und Gespräch schon vor der ersten Nachricht, damit Rico dann gleich antwortet. */
    suspend fun warm(system: String, history: List<Turn>) {
        ask(ears = mind?.takeIf { alive(it.process) }?.ears == true, maxTokens = 1, onText = {}) {
            putJsonArray("messages") {
                addJsonObject { put("role", "system"); put("content", system) }
                (history + Turn(true, ".")).forEach { turn ->
                    addJsonObject { put("role", if (turn.mine) "user" else "assistant"); put("content", turn.text.take(6000)) }
                }
            }
        }
    }

    suspend fun talk(system: String, history: List<Turn>, state: String, onText: (String) -> Unit): String = ask(ears = false, maxTokens = 900, onText = onText) {
        putJsonArray("messages") {
            addJsonObject { put("role", "system"); put("content", system) }
            history.forEachIndexed { i, turn ->
                addJsonObject {
                    put("role", if (turn.mine) "user" else "assistant")
                    put("content", turn.text.take(6000) + if (i == history.lastIndex) state else "")
                }
            }
        }
        putJsonObject("response_format") {
            put("type", "json_object")
            put("schema", RicoTalk.SCHEMA)
        }
    }

    suspend fun listen(wav: ByteArray): String = sense(VoiceText.TRANSCRIBE, 300) {
        put("type", "input_audio")
        putJsonObject("input_audio") { put("data", Base64.encodeToString(wav, Base64.NO_WRAP)); put("format", "wav") }
    }

    suspend fun look(jpeg: ByteArray, question: String): String = sense(question, 20) {
        put("type", "image_url")
        putJsonObject("image_url") { put("url", "data:image/jpeg;base64," + Base64.encodeToString(jpeg, Base64.NO_WRAP)) }
    }

    suspend fun answer(question: String, maxTokens: Int): String = ask(ears = mind?.ears == true, maxTokens = maxTokens, onText = {}) {
        putJsonArray("messages") { addJsonObject { put("role", "user"); put("content", question) } }
    }

    private suspend fun sense(question: String, maxTokens: Int, part: JsonObjectBuilder.() -> Unit): String = ask(ears = true, maxTokens = maxTokens, onText = {}) {
        putJsonArray("messages") {
            addJsonObject {
                put("role", "user")
                putJsonArray("content") {
                    addJsonObject(part)
                    addJsonObject { put("type", "text"); put("text", question) }
                }
            }
        }
    }

    private suspend fun ask(ears: Boolean, maxTokens: Int, onText: (String) -> Unit, body: JsonObjectBuilder.() -> Unit): String = lock.withLock {
        val mind = wake(ears)
        withContext(Dispatchers.IO) {
            val json = buildJsonObject {
                body()
                put("max_tokens", maxTokens)
                put("temperature", 0.3)
                put("stream", true)
                putJsonObject("chat_template_kwargs") { put("enable_thinking", false) }
            }.toString()
            val call = CLIENT.newCall(
                Request.Builder().url("${mind.url}/v1/chat/completions").header("Authorization", "Bearer ${mind.key}")
                    .post(json.toRequestBody("application/json".toMediaType())).build()
            )
            // Ein Stopp soll auch wirken, während gerade auf Text gewartet wird.
            val stop = launch { try { awaitCancellation() } finally { call.cancel() } }
            try {
                call.execute().use { response ->
                    val source = response.body?.source() ?: throw IOException("Rico hat nichts geantwortet.")
                    if (!response.isSuccessful) throw IOException("Rico kam nicht weiter (${response.code}).")
                    val answer = StringBuilder()
                    while (true) {
                        coroutineContext.ensureActive()
                        val line = source.readUtf8Line() ?: break
                        if (!line.startsWith("data: ") || line == "data: [DONE]") continue
                        val piece = runCatching {
                            val delta = Json.parseToJsonElement(line.substring(6)).jsonObject["choices"]!!.jsonArray[0].jsonObject["delta"] as JsonObject
                            (delta["content"] as? JsonPrimitive)?.contentOrNull
                        }.getOrNull() ?: continue
                        answer.append(piece)
                        onText(answer.toString())
                    }
                    answer.toString().trim().ifEmpty { throw IOException("Rico hat nichts geantwortet. Versuch es noch einmal.") }
                }
            } finally {
                stop.cancel()
            }
        }
    }

    private suspend fun wake(ears: Boolean): Mind {
        mind?.let { if (alive(it.process) && it.ears == ears) return it }
        sleep()
        return withContext(Dispatchers.IO) {
            val port = ServerSocket(0, 1, InetAddress.getByName("127.0.0.1")).use { it.localPort }
            val key = ByteArray(24).also { SecureRandom().nextBytes(it) }.joinToString("") { "%02x".format(it) }
            val arguments = listOf(
                "$libraries/librico_denken.so", "-m", RicoModels.file(context, RicoModels.mind(context)).path,
                "--host", "127.0.0.1", "--port", "$port", "-c", "6144", "-np", "1", "-t", threads(), "-tb", readers(),
                // Ohne --swa-full vergisst das Modell die Anleitung und liest sie vor jeder Antwort neu.
                "--swa-full", "--cache-ram", "0", "--ctx-checkpoints", "0", "--offline"
            ) + if (ears) listOf("--mmproj", RicoModels.file(context, RicoModels.ears(context)).path) else emptyList()
            val process = start(arguments, mapOf("LLAMA_API_KEY" to key))
            val log = Log(process)
            try {
                val deadline = System.currentTimeMillis() + 4 * 60_000
                while (System.currentTimeMillis() < deadline && alive(process)) {
                    coroutineContext.ensureActive()
                    val ok = runCatching {
                        PROBE.newCall(Request.Builder().url("http://127.0.0.1:$port/health").build()).execute().use { it.isSuccessful }
                    }.getOrDefault(false)
                    if (ok) return@withContext Mind(process, "http://127.0.0.1:$port", key, ears).also { mind = it }
                    delay(300)
                }
            } catch (exception: Throwable) {
                process.destroy()
                throw exception
            }
            process.destroy()
            throw IOException("Rico konnte auf diesem Handy nicht starten. Schließ andere Apps und versuch es noch einmal.\n${log.last()}")
        }
    }

    /** Spricht [text] mit der aufgenommenen eigenen Stimme. */
    suspend fun speak(text: String, reference: File, referenceText: String, target: File) = lock.withLock {
        sleep()
        withContext(Dispatchers.IO) {
            val process = start(
                listOf(
                    "$libraries/librico_sprechen.so", "-m", RicoModels.file(context, RicoModels.SPEAKER).path,
                    "-mm", RicoModels.file(context, RicoModels.SPEAKER_VOICE).path, "-p", text, "--tts-lang", "de",
                    "--tts-speaker-file", reference.path, "--tts-speaker-text", referenceText, "-n", "2048", "-t", threads(), "--output", target.path
                ),
                emptyMap()
            )
            val log = Log(process)
            try {
                while (alive(process)) { coroutineContext.ensureActive(); delay(300) }
            } catch (exception: Throwable) {
                process.destroy()
                throw exception
            }
            if (process.exitValue() != 0 || target.length() < 1000) throw IOException("Das Sprechen hat nicht geklappt.\n${log.last()}")
        }
    }

    private fun start(arguments: List<String>, environment: Map<String, String>): Process =
        ProcessBuilder(arguments).directory(context.filesDir).redirectErrorStream(true).apply {
            environment().putAll(mapOf("LD_LIBRARY_PATH" to libraries, "HOME" to context.filesDir.path, "TMPDIR" to context.cacheDir.path) + environment)
        }.start()

    /** Die Ausgabe muss gelesen werden, sonst bleibt das Programm stehen. */
    private class Log(process: Process) {
        private val lines = ArrayDeque<String>()
        init {
            thread(isDaemon = true) {
                runCatching { process.inputStream.bufferedReader().forEachLine { synchronized(lines) { lines.addLast(it); if (lines.size > 40) lines.removeFirst() } } }
            }
        }
        fun last(): String = synchronized(lines) { lines.lastOrNull { Regex("error|fail|memory", RegexOption.IGNORE_CASE).containsMatchIn(it) } ?: lines.lastOrNull().orEmpty() }.take(300)
    }

    private companion object {
        fun alive(process: Process) = runCatching { process.exitValue() }.isFailure
        /** Die langsamen Sparkerne würden nur bremsen. */
        /** Beim Lesen hilft jeder schnelle Kern, beim Schreiben bremst der Arbeitsspeicher. */
        fun readers(): String {
            val speeds = (0 until Runtime.getRuntime().availableProcessors()).mapNotNull {
                runCatching { File("/sys/devices/system/cpu/cpu$it/cpufreq/cpuinfo_max_freq").readText().trim().toInt() }.getOrNull()
            }
            val slowest = speeds.minOrNull() ?: return threads()
            return maxOf(speeds.count { it > slowest }.coerceAtMost(6), threads().toInt()).toString()
        }
        fun threads() = (Runtime.getRuntime().availableProcessors() / 2).coerceIn(2, 4).toString()

        val CLIENT = OkHttpClient.Builder().readTimeout(10, TimeUnit.MINUTES).build()
        val PROBE = OkHttpClient.Builder().callTimeout(2, TimeUnit.SECONDS).build()
    }
}
