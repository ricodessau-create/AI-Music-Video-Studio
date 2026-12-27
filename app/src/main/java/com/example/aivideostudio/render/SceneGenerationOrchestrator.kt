package com.example.aivideostudio.render

import com.example.aivideostudio.comfyui.ComfyUiSettings
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.util.Base64
import com.example.aivideostudio.comfyui.ComfyUiClient
import com.example.aivideostudio.comfyui.ComfyUiConnectionConfig
import com.example.aivideostudio.comfyui.ComfyUiDownloadResult
import com.example.aivideostudio.comfyui.ComfyUiPollResult
import com.example.aivideostudio.comfyui.ComfyUiSubmitResult
import com.example.aivideostudio.comfyui.ComfyUiUploadResult
import com.example.aivideostudio.comfyui.LipSync
import com.example.aivideostudio.comfyui.VideoSize
import com.example.aivideostudio.comfyui.StoredWorkflow
import com.example.aivideostudio.comfyui.WorkflowMediaType
import com.example.aivideostudio.comfyui.WorkflowParameterFiller
import com.example.aivideostudio.comfyui.WorkflowParameters
import com.example.aivideostudio.comfyui.WorkflowPlaceholders
import com.example.aivideostudio.comfyui.WorkflowRepository
import com.example.aivideostudio.data.GeneratedMediaType
import com.example.aivideostudio.data.SceneEntity
import java.io.File

/** Tonspur für eine Gesangsszene. */
data class SingingInput(val songPath: String, val startSeconds: Double)

sealed class SceneGenerationResult {
    data class Success(val filePath: String, val mediaType: GeneratedMediaType) : SceneGenerationResult()
    data class Failure(val message: String) : SceneGenerationResult()
}

class SceneGenerationOrchestrator(
    private val context: Context,
    private val comfyUiBaseUrl: String
) {

    private companion object {
        const val BASE_NEGATIVE =
            "blurry, distorted face, deformed hands, static image, floating particles, text, watermark"
    }

    private val workflowRepository = WorkflowRepository()
    private val parameterFiller = WorkflowParameterFiller()
    private val client = ComfyUiClient(ComfyUiConnectionConfig(
            baseUrl = comfyUiBaseUrl,
            secret = ComfyUiSettings.loadSecret(context, comfyUiBaseUrl)
        ))

    suspend fun connectionError(): String? {
        return client.connectionError()
    }

    /** Lippensync ist je Projekt abschaltbar. */
    fun singingFor(songPath: String, scene: SceneEntity): SingingInput? {
        val enabled = context.getSharedPreferences("director", Context.MODE_PRIVATE)
            .getBoolean("lipsync_${scene.projectId}", true)
        return if (enabled && LipSync.isSinging(scene.prompt)) SingingInput(songPath, scene.startTimeSeconds) else null
    }

    /** Vor dem langen Lauf prüfen, damit er nicht mittendrin an fehlenden Teilen scheitert. */
    suspend fun singingProblem(songPath: String, scenes: List<SceneEntity>, referenceImagePath: String?): String? {
        val singing = scenes.filter { singingFor(songPath, it) != null }
        if (singing.isEmpty()) return null
        if (singing.any { (it.referenceImagePath ?: referenceImagePath) == null }) {
            return "Für den Lippensync braucht die App ein Bild der Sängerin. Wähle eins im Projekt oder schalte den Lippensync im Drehbuch aus."
        }
        return LipSync.missingModels(client)
    }

    suspend fun generateScene(
        scene: SceneEntity,
        workflow: StoredWorkflow,
        negativePrompt: String,
        width: Int,
        height: Int,
        characterReferenceImagePath: String?,
        onStatusUpdate: (String) -> Unit,
        prompt: String = scene.prompt,
        singing: SingingInput? = null
    ): SceneGenerationResult {
        val isVideo = workflow.mediaType == WorkflowMediaType.VIDEO
        val (targetWidth, targetHeight) =
            if (isVideo) VideoSize.forOutput(width, height) else width to height
        onStatusUpdate("Verbindung wird geprüft")
        client.connectionError()?.let {
            return SceneGenerationResult.Failure(it)
        }

        if (singing != null) {
            return generateSingingScene(scene, singing, characterReferenceImagePath, targetWidth, targetHeight, prompt, onStatusUpdate)
        }

        val rawWorkflowJson = workflowRepository.loadWorkflowRawJson(context, workflow)
        if (rawWorkflowJson.isBlank()) {
            return SceneGenerationResult.Failure("Erzeugung fehlgeschlagen: Workflow-Datei leer oder nicht gefunden.")
        }

        val usesBase64Placeholder = rawWorkflowJson.contains(WorkflowPlaceholders.REFERENCE_IMAGE)
        val usesNamePlaceholder = rawWorkflowJson.contains(WorkflowPlaceholders.REFERENCE_IMAGE_NAME)
        val workflowUsesReference = usesBase64Placeholder || usesNamePlaceholder

        if (workflowUsesReference && characterReferenceImagePath == null) {
            return SceneGenerationResult.Failure("Dieser Workflow braucht ein Bild der Band oder des Interpreten. Bitte im Projekt oder in der Szene ein Bild auswählen.")
        }

        if (!workflowUsesReference && characterReferenceImagePath != null) {
            onStatusUpdate("Bild vorhanden, aber der Workflow enthält keinen Bild-Platzhalter – es wird ignoriert")
        }

        var referenceImageBase64: String? = null
        var referenceImageName: String? = null

        if (workflowUsesReference && characterReferenceImagePath != null) {
            if (usesBase64Placeholder) {
                referenceImageBase64 = encodeImageToBase64(characterReferenceImagePath)
                    ?: return SceneGenerationResult.Failure("Referenzbild konnte nicht gelesen/kodiert werden: $characterReferenceImagePath")
            }

            if (usesNamePlaceholder) {
                onStatusUpdate("Bild wird zu ComfyUI hochgeladen")
                val payload = (
                    if (isVideo) paddedReference(characterReferenceImagePath, targetWidth, targetHeight)
                    else readUploadPayload(characterReferenceImagePath)
                    )
                    ?: return SceneGenerationResult.Failure("Referenzbild konnte nicht gelesen werden: $characterReferenceImagePath")
                val uploadResult = client.uploadImage(payload.first, payload.second)
                referenceImageName = when (uploadResult) {
                    is ComfyUiUploadResult.Success -> uploadResult.imageName
                    is ComfyUiUploadResult.Failure -> return SceneGenerationResult.Failure(uploadResult.message)
                }
            }
        }

        val parameters = WorkflowParameters(
            prompt = prompt,
            negativePrompt = listOf(negativePrompt.trim(), BASE_NEGATIVE).filter { it.isNotEmpty() }.joinToString(", "),
            seed = scene.seed,
            width = targetWidth,
            height = targetHeight,
            steps = 20,
            cfg = 7.0f,
            frames = if (isVideo) VideoSize.framesFor(scene.endTimeSeconds - scene.startTimeSeconds) else estimateFrameCount(scene),
            fps = if (isVideo) VideoSize.FPS else 24,
            referenceImageBase64 = referenceImageBase64,
            referenceImageName = referenceImageName
        )

        val filledWorkflowJson = parameterFiller.fill(rawWorkflowJson, parameters)

        return runAndDownload(filledWorkflowJson, workflow.mediaType == WorkflowMediaType.VIDEO, onStatusUpdate)
    }

    private suspend fun generateSingingScene(
        scene: SceneEntity,
        singing: SingingInput,
        imagePath: String?,
        width: Int,
        height: Int,
        prompt: String,
        onStatusUpdate: (String) -> Unit
    ): SceneGenerationResult {
        val image = imagePath?.let { croppedReference(it, width, height) }
            ?: return SceneGenerationResult.Failure("Für den Lippensync braucht die App ein Bild der Sängerin.")
        val song = File(singing.songPath)
        if (!song.exists()) return SceneGenerationResult.Failure("Die Liedatei fehlt.")

        onStatusUpdate("Bild und Lied werden hochgeladen")
        val imageName = when (val upload = client.uploadImage(image.first, image.second)) {
            is ComfyUiUploadResult.Success -> upload.imageName
            is ComfyUiUploadResult.Failure -> return SceneGenerationResult.Failure(upload.message)
        }
        val songName = "song_${scene.projectId}.${song.extension.ifBlank { "mp3" }}"
        val audioName = when (val upload = client.uploadImage(songName, song.readBytes())) {
            is ComfyUiUploadResult.Success -> upload.imageName
            is ComfyUiUploadResult.Failure -> return SceneGenerationResult.Failure("Das Lied konnte nicht hochgeladen werden.")
        }
        val json = LipSync.workflow(
            prompt, imageName, audioName, singing.startSeconds, width, height,
            VideoSize.framesFor(scene.endTimeSeconds - scene.startTimeSeconds), scene.seed
        )
        return runAndDownload(json, true, onStatusUpdate)
    }

    /** Füllt das Videoformat; beschnitten wird vor allem unten, damit das Gesicht bleibt. */
    private fun croppedReference(path: String, width: Int, height: Int): Pair<String, ByteArray>? {
        val source = BitmapFactory.decodeFile(path) ?: return null
        val target = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val scale = maxOf(width.toFloat() / source.width, height.toFloat() / source.height)
        val left = (width - source.width * scale) / 2f
        val top = (height - source.height * scale) * 0.15f
        Canvas(target).drawBitmap(
            source,
            null,
            RectF(left, top, left + source.width * scale, top + source.height * scale),
            Paint(Paint.FILTER_BITMAP_FLAG)
        )
        val output = java.io.ByteArrayOutputStream()
        target.compress(Bitmap.CompressFormat.PNG, 100, output)
        source.recycle()
        target.recycle()
        return "face_${File(path).nameWithoutExtension}_${width}x$height.png" to output.toByteArray()
    }

    private suspend fun runAndDownload(
        workflowJson: String,
        isVideo: Boolean,
        onStatusUpdate: (String) -> Unit
    ): SceneGenerationResult {
        onStatusUpdate("Wird an ComfyUI gesendet")
        val submitResult = client.submitWorkflow(workflowJson)
        val promptId = when (submitResult) {
            is ComfyUiSubmitResult.Success -> submitResult.promptId
            is ComfyUiSubmitResult.Failure -> return SceneGenerationResult.Failure(submitResult.message)
        }

        onStatusUpdate("Warten auf ComfyUI")
        val pollResult = client.waitForCompletion(promptId)
        val outputInfo = when (pollResult) {
            is ComfyUiPollResult.Success -> pollResult
            is ComfyUiPollResult.Failure -> return SceneGenerationResult.Failure(pollResult.message)
            is ComfyUiPollResult.Pending -> return SceneGenerationResult.Failure("Erzeugung fehlgeschlagen: Zeitüberschreitung beim Warten auf ComfyUI.")
        }

        onStatusUpdate("Ausgabedatei wird heruntergeladen")
        val outputFileName = outputInfo.outputFileNames.first()
        val targetDirectory = File(context.filesDir, "generated_media")
        val downloadResult = client.downloadOutput(
            fileName = outputFileName,
            subfolder = outputInfo.outputSubfolder,
            type = outputInfo.outputType,
            targetDirectory = targetDirectory
        )

        return when (downloadResult) {
            is ComfyUiDownloadResult.Success -> {
                val mediaType = if (isVideo) {
                    GeneratedMediaType.VIDEO
                } else {
                    GeneratedMediaType.IMAGE
                }
                SceneGenerationResult.Success(downloadResult.localFilePath, mediaType)
            }
            is ComfyUiDownloadResult.Failure -> SceneGenerationResult.Failure(downloadResult.message)
        }
    }

    /** Setzt das Referenzbild unbeschnitten auf weißen Grund im Videoformat. */
    private fun paddedReference(path: String, width: Int, height: Int): Pair<String, ByteArray>? {
        val source = BitmapFactory.decodeFile(path) ?: return null
        val canvasBitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(canvasBitmap)
        canvas.drawColor(Color.WHITE)
        val scale = minOf(width.toFloat() / source.width, height.toFloat() / source.height)
        val left = (width - source.width * scale) / 2f
        val top = (height - source.height * scale) / 2f
        canvas.drawBitmap(
            source,
            null,
            RectF(left, top, left + source.width * scale, top + source.height * scale),
            Paint(Paint.FILTER_BITMAP_FLAG)
        )
        val output = java.io.ByteArrayOutputStream()
        canvasBitmap.compress(Bitmap.CompressFormat.PNG, 100, output)
        source.recycle()
        canvasBitmap.recycle()
        return "ref_${File(path).nameWithoutExtension}_${width}x$height.png" to output.toByteArray()
    }

    private fun estimateFrameCount(scene: SceneEntity): Int {
        val durationSeconds = scene.endTimeSeconds - scene.startTimeSeconds
        return (durationSeconds * 24.0).toInt().coerceAtLeast(24)
    }

    private fun readUploadPayload(path: String): Pair<String, ByteArray>? {
        return try {
            val file = File(path)
            if (!file.exists() || file.length() <= 0L) {
                return null
            }
            val bytes = file.readBytes()
            val isPng = bytes.size > 4 &&
                bytes[0] == 0x89.toByte() &&
                bytes[1] == 0x50.toByte() &&
                bytes[2] == 0x4E.toByte() &&
                bytes[3] == 0x47.toByte()
            val isJpeg = bytes.size > 3 &&
                bytes[0] == 0xFF.toByte() &&
                bytes[1] == 0xD8.toByte()
            val baseName = file.nameWithoutExtension
            when {
                isPng -> Pair("band_$baseName.png", bytes)
                isJpeg -> Pair("band_$baseName.jpg", bytes)
                else -> {
                    val pngBytes = encodeImageToPngBytes(path) ?: return null
                    Pair("band_$baseName.png", pngBytes)
                }
            }
        } catch (exception: Exception) {
            null
        }
    }

    private fun encodeImageToPngBytes(path: String): ByteArray? {
        return try {
            val bitmap = BitmapFactory.decodeFile(path) ?: return null
            val outputStream = java.io.ByteArrayOutputStream()
            bitmap.compress(Bitmap.CompressFormat.PNG, 100, outputStream)
            outputStream.toByteArray()
        } catch (exception: Exception) {
            null
        }
    }

    private fun encodeImageToBase64(path: String): String? {
        val pngBytes = encodeImageToPngBytes(path) ?: return null
        return Base64.encodeToString(pngBytes, Base64.NO_WRAP)
    }
}
