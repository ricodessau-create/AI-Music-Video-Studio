package com.example.aivideostudio.horde

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.JsonPrimitive
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException
import java.util.Base64
import java.util.concurrent.TimeUnit

class AiHordeException(message: String) : Exception(message)

data class AiHordeImageRequest(
    val prompt: String,
    val width: Int,
    val height: Int,
    val seed: Long,
    val models: List<String>
)

/**
 * Kostenlose Bilderzeugung über AI Horde (https://aihorde.net).
 * Freiwillige Rechner erzeugen die Bilder, ohne Konto gilt der anonyme Schlüssel.
 */
class AiHordeClient(
    private val apiKey: String = ANONYMOUS_KEY,
    private val baseUrl: String = "https://aihorde.net/api/v2",
    private val pollIntervalMillis: Long = 6_000L,
    private val timeoutMillis: Long = 20 * 60_000L
) {

    private val http = OkHttpClient.Builder()
        .connectTimeout(30, TimeUnit.SECONDS)
        .readTimeout(90, TimeUnit.SECONDS)
        .build()

    private class Response(val code: Int, val body: ByteArray) {
        fun json(): JsonObject = try {
            Json.parseToJsonElement(body.decodeToString()).jsonObject
        } catch (_: Exception) {
            JsonObject(emptyMap())
        }
    }

    private fun execute(request: Request): Response =
        http.newCall(request).execute().use { response ->
            Response(response.code, response.body?.bytes() ?: ByteArray(0))
        }

    private fun apiRequest(path: String): Request.Builder =
        Request.Builder()
            .url(baseUrl + path)
            .header("apikey", apiKey)
            .header("Client-Agent", CLIENT_AGENT)

    /** Bevorzugte fotorealistische Modelle, die gerade online sind. Leer = beliebiges Modell. */
    suspend fun preferredModels(): List<String> = withContext(Dispatchers.IO) {
        try {
            val response = execute(apiRequest("/status/models?type=image").build())
            if (response.code != 200) return@withContext emptyList()
            val online = Json.parseToJsonElement(response.body.decodeToString()).jsonArray
                .map { it.jsonObject }
                .filter { (it["count"]?.jsonPrimitive?.intOrNull ?: 0) > 0 }
                .mapNotNull { it["name"]?.jsonPrimitive?.contentOrNull }
            PREFERRED_MODELS.filter { it in online }.take(3)
        } catch (_: Exception) {
            emptyList()
        }
    }

    suspend fun generateImage(
        request: AiHordeImageRequest,
        onStatus: (String) -> Unit = {}
    ): ByteArray = withContext(Dispatchers.IO) {
        val deadline = System.currentTimeMillis() + timeoutMillis
        val id = submit(request, deadline, onStatus)
        var finished = false
        try {
            var networkErrors = 0
            while (System.currentTimeMillis() < deadline) {
                delay(pollIntervalMillis)
                val response = try {
                    execute(apiRequest("/generate/check/$id").build())
                } catch (exception: IOException) {
                    if (++networkErrors > 20) throw AiHordeException("Keine Verbindung zu AI Horde.")
                    continue
                }
                if (response.code == 429 || response.code >= 500) continue
                if (response.code != 200) throw AiHordeException(errorText(response))
                networkErrors = 0
                val state = response.json()
                if (state.flag("faulted") == true) throw AiHordeException("Der Auftrag ist bei AI Horde fehlgeschlagen.")
                if (state.flag("is_possible") == false) throw AiHordeException("Zurzeit kann kein Rechner diesen Auftrag annehmen.")
                if (state.flag("done") == true) {
                    val image = fetchImage(id)
                    finished = true
                    return@withContext image
                }
                val position = state["queue_position"]?.jsonPrimitive?.intOrNull ?: 0
                val wait = state["wait_time"]?.jsonPrimitive?.intOrNull ?: 0
                onStatus(if (position > 0) "Warteschlange Platz $position, ca. $wait s" else "Bild wird erzeugt")
            }
            throw AiHordeException("Zeitüberschreitung beim Warten auf AI Horde.")
        } finally {
            if (!finished) cancel(id)
        }
    }

    private suspend fun submit(
        request: AiHordeImageRequest,
        deadline: Long,
        onStatus: (String) -> Unit
    ): String {
        val body = buildJsonObject {
            put("prompt", request.prompt)
            put("params", buildJsonObject {
                put("width", request.width)
                put("height", request.height)
                put("steps", 28)
                put("cfg_scale", 6.5)
                put("sampler_name", "k_euler_a")
                put("seed", request.seed.toString())
                put("n", 1)
            })
            if (request.models.isNotEmpty()) {
                put("models", buildJsonArray { request.models.forEach { add(JsonPrimitive(it)) } })
            }
            put("nsfw", false)
            put("censor_nsfw", true)
            put("r2", true)
            put("allow_downgrade", true)
        }.toString()

        while (true) {
            val response = try {
                execute(
                    apiRequest("/generate/async")
                        .post(body.toRequestBody("application/json".toMediaType()))
                        .build()
                )
            } catch (exception: IOException) {
                null
            }
            if (response != null && response.code == 202) {
                return response.json()["id"]?.jsonPrimitive?.contentOrNull
                    ?: throw AiHordeException("AI Horde hat keine Auftragsnummer geliefert.")
            }
            val temporary = response == null || response.code == 429 || response.code >= 500
            if (!temporary) throw AiHordeException(errorText(response!!))
            if (System.currentTimeMillis() >= deadline) {
                throw AiHordeException(response?.let { errorText(it) } ?: "Keine Verbindung zu AI Horde.")
            }
            onStatus("AI Horde ist ausgelastet, neuer Versuch")
            delay(pollIntervalMillis * 2)
        }
    }

    private fun fetchImage(id: String): ByteArray {
        val response = execute(apiRequest("/generate/status/$id").build())
        if (response.code != 200) throw AiHordeException(errorText(response))
        val generation = response.json()["generations"]?.jsonArray?.firstOrNull()?.jsonObject
            ?: throw AiHordeException("AI Horde hat kein Bild geliefert.")
        if (generation.flag("censored") == true) {
            throw AiHordeException("Das Bild wurde vom Inhaltsfilter gesperrt.")
        }
        val image = generation["img"]?.jsonPrimitive?.contentOrNull
            ?: throw AiHordeException("AI Horde hat kein Bild geliefert.")
        if (!image.startsWith("http")) return Base64.getMimeDecoder().decode(image)

        val download = execute(Request.Builder().url(image).build())
        if (download.code != 200 || download.body.isEmpty()) {
            throw AiHordeException("Das Bild konnte nicht heruntergeladen werden.")
        }
        return download.body
    }

    private suspend fun cancel(id: String) = withContext(NonCancellable + Dispatchers.IO) {
        try {
            execute(apiRequest("/generate/status/$id").delete().build())
        } catch (_: Exception) {
        }
        Unit
    }

    private fun JsonObject.flag(name: String): Boolean? = this[name]?.jsonPrimitive?.booleanOrNull

    private fun errorText(response: Response): String {
        val message = response.json()["message"]?.jsonPrimitive?.contentOrNull
        return "AI Horde (${response.code}): ${message ?: "unbekannter Fehler"}"
    }

    companion object {
        const val ANONYMOUS_KEY = "0000000000"
        private const val CLIENT_AGENT = "AiVideoStudio:1.0:github.com/ricodessau-create"
        private val PREFERRED_MODELS = listOf(
            "AlbedoBase XL (SDXL)",
            "ICBINP XL",
            "Juggernaut XL",
            "SDXL 1.0"
        )
    }
}
