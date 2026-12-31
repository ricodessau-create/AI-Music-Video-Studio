package com.example.aivideostudio.comfyui

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.File
import java.io.FileOutputStream
import java.util.concurrent.TimeUnit

class ComfyUiClient(private val config: ComfyUiConnectionConfig) {

    private val httpClient = OkHttpClient.Builder()
        .connectTimeout(config.timeoutSeconds, TimeUnit.SECONDS)
        .readTimeout(config.timeoutSeconds, TimeUnit.SECONDS)
        .writeTimeout(config.timeoutSeconds, TimeUnit.SECONDS)
        .addInterceptor { chain ->
            val header = ComfyUiAuth.header(config.secret)
            val request = chain.request()
            chain.proceed(
                if (header == null) request
                else request.newBuilder().header("Authorization", header).build()
            )
        }
        .build()

    private val quickClient = httpClient.newBuilder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(15, TimeUnit.SECONDS)
        .build()

    /** null = Server antwortet, sonst eine Meldung mit Adresse und echtem Grund. */
    suspend fun connectionError(): String? = withContext(Dispatchers.IO) {
        val address = ComfyUiAddress.normalize(config.baseUrl)
        if (address.isBlank()) return@withContext "Keine ComfyUI-Server-Adresse eingetragen."
        try {
            val request = Request.Builder().url(buildUrl("/system_stats")).get().build()
            quickClient.newCall(request).execute().use { response ->
                if (response.isSuccessful) {
                    null
                } else if (response.code == 401) {
                    if (config.secret.isBlank()) {
                        "Der Server unter $address verlangt eine Anmeldung. Bitte Token oder benutzer:passwort eintragen."
                    } else {
                        "Der Server unter $address lehnt Token oder Passwort ab (401)."
                    }
                } else if (response.code == 502 || response.code == 503) {
                    "Der Server ist an, aber ComfyUI läuft darauf nicht (${response.code}).\n" +
                        "Im Server-Terminal eingeben:\nsupervisorctl start comfyui\n" +
                        "Dann 2 bis 3 Minuten warten und erneut versuchen. Fertige Szenen bleiben erhalten."
                } else {
                    "ComfyUI unter $address antwortet mit Fehler ${response.code}."
                }
            }
        } catch (exception: Exception) {
            "ComfyUI-Server nicht erreichbar: $address (${exception.message ?: exception.javaClass.simpleName})"
        }
    }

    suspend fun uploadImage(fileName: String, imageBytes: ByteArray): ComfyUiUploadResult = withContext(Dispatchers.IO) {
        try {
            val url = buildUrl("/upload/image")
            val mimeType = if (fileName.endsWith(".png", ignoreCase = true)) "image/png" else "image/jpeg"
            val body = MultipartBody.Builder()
                .setType(MultipartBody.FORM)
                .addFormDataPart("image", fileName, imageBytes.toRequestBody(mimeType.toMediaType()))
                .addFormDataPart("type", "input")
                .addFormDataPart("overwrite", "true")
                .build()
            val request = Request.Builder().url(url).post(body).build()
            httpClient.newCall(request).execute().use { response ->
                if (!response.isSuccessful) {
                    return@withContext ComfyUiUploadResult.Failure("Bild-Upload zu ComfyUI fehlgeschlagen (${response.code}).")
                }
                val text = response.body?.string().orEmpty()
                val name = extractStringField(text, "name")
                val subfolder = extractStringField(text, "subfolder")
                if (name.isBlank()) {
                    ComfyUiUploadResult.Failure("Bild-Upload zu ComfyUI fehlgeschlagen: Keine Dateibezeichnung erhalten.")
                } else {
                    ComfyUiUploadResult.Success(if (subfolder.isBlank()) name else "$subfolder/$name")
                }
            }
        } catch (exception: Exception) {
            ComfyUiUploadResult.Failure("Bild-Upload zu ComfyUI fehlgeschlagen: Server nicht erreichbar.")
        }
    }

    /** Ist diese Modelldatei auf dem Server vorhanden? */
    suspend fun hasModel(nodeClass: String, name: String): Boolean = withContext(Dispatchers.IO) {
        val request = Request.Builder().url(buildUrl("/object_info/$nodeClass")).get().build()
        quickClient.newCall(request).execute().use { response ->
            check(response.isSuccessful) { "ComfyUI antwortet mit Fehler ${response.code}." }
            response.body?.string().orEmpty().contains("\"$name\"")
        }
    }

    /** Nimmt einen Auftrag aus der Warteschlange und bricht ihn ab, falls er schon läuft. */
    suspend fun cancel(promptId: String) = withContext(Dispatchers.IO) {
        for ((path, body) in listOf("/queue" to """{"delete":["$promptId"]}""", "/interrupt" to """{"prompt_id":"$promptId"}""")) {
            try {
                val request = Request.Builder().url(buildUrl(path))
                    .post(body.toRequestBody("application/json".toMediaType())).build()
                quickClient.newCall(request).execute().close()
            } catch (_: Exception) {
                // Server nicht erreichbar, dann rechnet dort auch nichts Wichtiges mehr.
            }
        }
    }

    /** Kennt der Server diesen Knoten? Unbekannte Knoten beantwortet ComfyUI mit einer leeren Liste. */
    suspend fun hasNode(nodeClass: String): Boolean = withContext(Dispatchers.IO) {
        val request = Request.Builder().url(buildUrl("/object_info/$nodeClass")).get().build()
        quickClient.newCall(request).execute().use { response ->
            response.isSuccessful && response.body?.string().orEmpty().contains("\"$nodeClass\"")
        }
    }

    /** Schickt einen Text-Workflow ab und wartet auf die Antwort. */
    suspend fun runForText(workflowJson: String): String {
        val id = when (val submitted = submitWorkflow(workflowJson)) {
            is ComfyUiSubmitResult.Success -> submitted.promptId
            is ComfyUiSubmitResult.Failure -> error(submitted.message)
        }
        repeat(450) {
            val text = withContext(Dispatchers.IO) {
                try {
                    val request = Request.Builder().url(buildUrl("/history/$id")).get().build()
                    httpClient.newCall(request).execute().use { response ->
                        if (response.isSuccessful) response.body?.string() else null
                    }
                } catch (_: java.io.IOException) {
                    null
                }
            }?.let { ComfyUiHistory.parseText(it, id) }
            if (text != null) return text
            kotlinx.coroutines.delay(2000)
        }
        error("ComfyUI hat nicht geantwortet.")
    }

    suspend fun submitWorkflow(workflowJson: String): ComfyUiSubmitResult = withContext(Dispatchers.IO) {
        try {
            val url = buildUrl("/prompt")
            val payload = "{\"prompt\":$workflowJson}"
            val body = payload.toRequestBody("application/json".toMediaType())
            val request = Request.Builder().url(url).post(body).build()
            httpClient.newCall(request).execute().use { response ->
                if (!response.isSuccessful) {
                    return@withContext ComfyUiSubmitResult.Failure(
                        "ComfyUI lehnt den Workflow ab (${response.code}): " +
                            response.body?.string().orEmpty().take(400)
                    )
                }
                val text = response.body?.string().orEmpty()
                val promptId = extractStringField(text, "prompt_id")
                if (promptId.isBlank()) {
                    ComfyUiSubmitResult.Failure("Erzeugung fehlgeschlagen.")
                } else {
                    ComfyUiSubmitResult.Success(promptId)
                }
            }
        } catch (exception: Exception) {
            ComfyUiSubmitResult.Failure(
                "ComfyUI-Server nicht erreichbar: ${exception.message ?: exception.javaClass.simpleName}"
            )
        }
    }

    suspend fun pollHistory(promptId: String): ComfyUiPollResult = withContext(Dispatchers.IO) {
        try {
            val url = buildUrl("/history/$promptId")
            val request = Request.Builder().url(url).get().build()
            httpClient.newCall(request).execute().use { response ->
                if (!response.isSuccessful) {
                    return@withContext ComfyUiPollResult.Pending
                }
                ComfyUiHistory.parse(response.body?.string().orEmpty(), promptId)
            }
        } catch (exception: Exception) {
            ComfyUiPollResult.Pending
        }
    }

    suspend fun downloadOutput(
        fileName: String,
        subfolder: String,
        type: String,
        targetDirectory: File
    ): ComfyUiDownloadResult = withContext(Dispatchers.IO) {
        try {
            val encodedFileName = java.net.URLEncoder.encode(fileName, "UTF-8")
            val encodedSubfolder = java.net.URLEncoder.encode(subfolder, "UTF-8")
            val encodedType = java.net.URLEncoder.encode(type, "UTF-8")
            val url = buildUrl("/view?filename=$encodedFileName&subfolder=$encodedSubfolder&type=$encodedType")
            val request = Request.Builder().url(url).get().build()
            httpClient.newCall(request).execute().use { response ->
                if (!response.isSuccessful) {
                    return@withContext ComfyUiDownloadResult.Failure("ComfyUI hat keine Ausgabedatei geliefert.")
                }
                val body = response.body ?: return@withContext ComfyUiDownloadResult.Failure("ComfyUI hat keine Ausgabedatei geliefert.")
                if (!targetDirectory.exists()) {
                    targetDirectory.mkdirs()
                }
                // Eindeutiger Name, sonst überschreiben sich Projekte gegenseitig.
                val targetFile = File(targetDirectory, "${java.util.UUID.randomUUID()}_$fileName")
                FileOutputStream(targetFile).use { output ->
                    body.byteStream().copyTo(output)
                }
                ComfyUiDownloadResult.Success(targetFile.absolutePath)
            }
        } catch (exception: Exception) {
            ComfyUiDownloadResult.Failure("ComfyUI hat keine Ausgabedatei geliefert.")
        }
    }

    suspend fun waitForCompletion(
        promptId: String,
        maxAttempts: Int = 1440,
        delayMillisBetweenAttempts: Long = 5000
    ): ComfyUiPollResult {
        repeat(maxAttempts) {
            val result = pollHistory(promptId)
            if (result !is ComfyUiPollResult.Pending) {
                return result
            }
            kotlinx.coroutines.delay(delayMillisBetweenAttempts)
        }
        return ComfyUiPollResult.Failure("ComfyUI hat nach zwei Stunden noch kein Ergebnis geliefert.")
    }

    private fun buildUrl(path: String): String {
        return ComfyUiAddress.normalize(config.baseUrl) + path
    }

    private fun extractStringField(rawJson: String, fieldName: String): String {
        val marker = "\"$fieldName\""
        val markerIndex = rawJson.indexOf(marker)
        if (markerIndex < 0) return ""
        val colonIndex = rawJson.indexOf(':', markerIndex)
        if (colonIndex < 0) return ""
        val quoteStart = rawJson.indexOf('"', colonIndex + 1)
        val quoteEnd = rawJson.indexOf('"', quoteStart + 1)
        if (quoteStart < 0 || quoteEnd < 0) return ""
        return rawJson.substring(quoteStart + 1, quoteEnd)
    }

    private fun extractAllStringFields(rawJson: String, fieldName: String): List<String> {
        val marker = "\"$fieldName\""
        val results = ArrayList<String>()
        var searchIndex = 0
        while (true) {
            val markerIndex = rawJson.indexOf(marker, searchIndex)
            if (markerIndex < 0) break
            val colonIndex = rawJson.indexOf(':', markerIndex)
            if (colonIndex < 0) break
            val quoteStart = rawJson.indexOf('"', colonIndex + 1)
            val quoteEnd = rawJson.indexOf('"', quoteStart + 1)
            if (quoteStart < 0 || quoteEnd < 0) break
            val value = rawJson.substring(quoteStart + 1, quoteEnd)
            if (value.isNotBlank()) {
                results.add(value)
            }
            searchIndex = quoteEnd + 1
        }
        return results
    }
}
