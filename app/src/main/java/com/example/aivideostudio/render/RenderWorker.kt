package com.example.aivideostudio.render

import android.content.Context
import android.os.PowerManager
import androidx.core.app.NotificationManagerCompat
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.example.aivideostudio.audio.BeatDetector
import com.example.aivideostudio.audio.PcmAudioDecoder
import com.example.aivideostudio.comfyui.Ltx
import com.example.aivideostudio.comfyui.WorkflowRepository
import com.example.aivideostudio.data.AppDatabase
import com.example.aivideostudio.data.GeneratedMediaType
import com.example.aivideostudio.data.GenerationStatus
import com.example.aivideostudio.data.ProjectRepository
import com.example.aivideostudio.data.RenderMode
import com.example.aivideostudio.data.RenderPresets
import com.example.aivideostudio.horde.AiHordeClient
import com.example.aivideostudio.horde.AiHordeSceneGenerator
import com.example.aivideostudio.horde.AiHordeSettings
import com.example.aivideostudio.horde.ScenePromptBuilder
import com.example.aivideostudio.storyboard.GeneratedScene
import com.example.aivideostudio.storyboard.Takes
import com.example.aivideostudio.storyboard.VisualPromptAnalyzer
import com.example.aivideostudio.util.RenderErrorLogger
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import java.io.File

class RenderWorker(
    context: android.content.Context,
    parameters: WorkerParameters
) : CoroutineWorker(
    context,
    parameters
) {

    override suspend fun doWork(): Result {
        // Hält die CPU wach, während eine andere App offen oder der Bildschirm aus ist.
        val wakeLock =
            (applicationContext.getSystemService(Context.POWER_SERVICE) as PowerManager)
                .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "AiVideoStudio:render")
        wakeLock.acquire(24 * 60 * 60 * 1000L)
        return try {
            runRender()
        } finally {
            if (wakeLock.isHeld) wakeLock.release()
        }
    }

    private suspend fun runRender(): Result {
        val projectId =
            inputData.getString(
                KEY_PROJECT_ID
            )
                ?: return Result.failure(
                    workDataOf(
                        KEY_ERROR_MESSAGE to
                            "Ungültige Projekt-ID."
                    )
                )

        try {
            setForeground(
                RenderNotifications.buildForegroundInfo(
                    applicationContext,
                    "Rendern wird vorbereitet",
                    0
                )
            )
        } catch (exception: Exception) {
            RenderErrorLogger.logRenderFailure(
                applicationContext,
                exception,
                "Vordergrunddienst konnte nicht gestartet werden"
            )
        }

        val database =
            AppDatabase.getInstance(
                applicationContext
            )

        val repository =
            ProjectRepository(
                database
            )

        val project =
            repository.getProject(
                projectId
            )
                ?: return Result.failure(
                    workDataOf(
                        KEY_ERROR_MESSAGE to
                            "Projekt wurde nicht gefunden."
                    )
                )

        var sceneEntities =
            repository.getScenes(
                projectId
            )

        if (sceneEntities.isEmpty()) {
            return Result.failure(
                workDataOf(
                    KEY_ERROR_MESSAGE to
                        "Keine Szenen für dieses Projekt vorhanden."
                )
            )
        }

        val renderMode =
            try {
                RenderMode.valueOf(
                    project.renderMode
                )
            } catch (_: Exception) {
                RenderMode.OFFLINE
            }

        return try {
            val decoded =
                PcmAudioDecoder(
                    project.songFilePath
                ).decode()

            val beatDetector =
                BeatDetector(
                    decoded.samples,
                    decoded.sampleRate,
                    decoded.channelCount
                )

            val audioFeatures =
                beatDetector.analyze()

            val visualParameters =
                VisualPromptAnalyzer()
                    .analyze(
                        project.visualPrompt
                    )

            val aiGeneratedMedia =
                HashMap<String, SceneMediaInfo>()

            if (
                renderMode ==
                RenderMode.COMFYUI
            ) {
                generateComfyUiScenes(
                    repository,
                    project,
                    sceneEntities,
                    aiGeneratedMedia
                )

                sceneEntities =
                    repository.getScenes(
                        projectId
                    )
            }

            // Offline wählt das Motiv nach dem Textabschnitt der Szene, nicht nach dem ganzen Prompt.
            val sectionTexts =
                if (renderMode == RenderMode.OFFLINE) {
                    val sorted = sceneEntities.sortedBy { it.orderIndex }
                    val actions =
                        ScenePromptBuilder(project.visualPrompt, "", "")
                            .actions(sorted.map { ScenePromptBuilder.SceneInput(it.label, it.prompt) })
                    sorted.map { it.id }.zip(actions).toMap()
                } else {
                    emptyMap()
                }

            val generatedScenes =
                sceneEntities
                    .map { entity ->
                        GeneratedScene(
                            id = entity.id,
                            orderIndex =
                                entity.orderIndex,
                            label =
                                entity.label,
                            startTimeSeconds =
                                entity.startTimeSeconds,
                            endTimeSeconds =
                                entity.endTimeSeconds,
                            prompt =
                                sectionTexts[entity.id] ?: entity.prompt,
                            cameraMovement =
                                entity.cameraMovement,
                            transitionType =
                                entity.transitionType,
                            effects =
                                entity.effectsJson
                                    .split(",")
                                    .filter {
                                        it.isNotBlank()
                                    },
                            intensity =
                                entity.intensity,
                            seed =
                                entity.seed
                        )
                    }

            val hordeImages =
                if (renderMode == RenderMode.AIHORDE) {
                    generateHordeImages(project, sceneEntities)
                } else {
                    emptyMap()
                }

            // Ohne eigenes Szenenbild dient im Offline-Modus das Referenzbild als Hauptmotiv.
            val mainImage =
                project.characterReferenceImagePath
                    ?.takeIf { renderMode == RenderMode.OFFLINE && File(it).exists() }

            val backgroundPaths =
                sceneEntities
                    .mapNotNull { entity ->
                        (entity.backgroundImagePath ?: hordeImages[entity.id] ?: mainImage)
                            ?.let { entity.id to it }
                    }
                    .toMap()

            val renderSettings =
                RenderPresets.forResolutionLabel(
                    label =
                        resolutionLabelFromHeight(
                            minOf(project.resolutionWidth, project.resolutionHeight)
                        ),
                    aspectRatio =
                        project.aspectRatio
                )

            val outputDirectory =
                File(
                    applicationContext
                        .getExternalFilesDir(null),
                    "rendered_videos"
                )

            if (!outputDirectory.exists()) {
                outputDirectory.mkdirs()
            }

            var lastProgressPercent = -1
            var failureMessage: String? = null
            var outputPath: String? = null

            // Android kann den Video-Encoder entziehen, wenn eine andere App ihn braucht.
            // Dann wird das Rendern neu begonnen; Bilder bleiben erhalten.
            var attempt = 0
            while (true) {
                failureMessage = null
                outputPath = null
                lastProgressPercent = -1

                val pipeline =
                    VideoRenderPipeline(
                        outputDirectory,
                        renderSettings
                    )

                pipeline.render(
                    projectId =
                        projectId,
                    songFilePath =
                        project.songFilePath,
                    scenes =
                        generatedScenes,
                    visualParameters =
                        visualParameters,
                    audioFeatures =
                        audioFeatures,
                    backgroundImagePaths =
                        backgroundPaths,
                    aiGeneratedMedia =
                        aiGeneratedMedia
                ) { progress ->
                    when (progress) {
                        is RenderProgress.InProgress -> {
                            val percent =
                                (
                                    progress.currentFrame
                                        .toFloat() /
                                        progress.totalFrames
                                )
                                    .coerceIn(
                                        0f,
                                        1f
                                    )
                                    .times(100f)
                                    .toInt()

                            if (
                                percent !=
                                lastProgressPercent
                            ) {
                                lastProgressPercent =
                                    percent

                                val label =
                                    "Rendering: ${progress.currentSceneLabel}"

                                setProgressAsync(
                                    workDataOf(
                                        KEY_PROGRESS_PERCENT to
                                            percent,
                                        KEY_CURRENT_SCENE to
                                            label
                                    )
                                )

                                updateNotification(
                                    label,
                                    percent
                                )
                            }
                        }

                        is RenderProgress.Failed -> {
                            failureMessage =
                                progress.message.ifBlank {
                                    "Rendern wurde abgebrochen."
                                }

                            progress.throwable?.let {
                                RenderErrorLogger.logRenderFailure(
                                    applicationContext,
                                    it,
                                    "VideoRenderPipeline"
                                )
                            }
                        }

                        is RenderProgress.Completed -> {
                            outputPath =
                                progress.outputFilePath
                        }
                    }
                }

                attempt++
                if (failureMessage == null || attempt >= 3) break
                updateNotification("Unterbrochen, neuer Versuch", 0)
                delay(10_000L)
            }

            when {
                failureMessage != null ->
                    Result.failure(
                        workDataOf(
                            KEY_ERROR_MESSAGE to
                                failureMessage
                        )
                    )

                outputPath != null ->
                    Result.success(
                        workDataOf(
                            KEY_OUTPUT_PATH to
                                outputPath
                        )
                    )

                else ->
                    Result.failure(
                        workDataOf(
                            KEY_ERROR_MESSAGE to
                                "Rendern wurde ohne Ausgabedatei beendet."
                        )
                    )
            }
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (throwable: Throwable) {
            RenderErrorLogger.logRenderFailure(
                applicationContext,
                throwable,
                "RenderWorker.doWork"
            )

            val message =
                throwable.message?.ifBlank {
                    null
                } ?: "Rendern ist fehlgeschlagen."

            Result.failure(
                workDataOf(
                    KEY_ERROR_MESSAGE to
                        message
                )
            )
        }
    }

    private suspend fun generateHordeImages(
        project: com.example.aivideostudio.data.ProjectEntity,
        scenes: List<com.example.aivideostudio.data.SceneEntity>
    ): Map<String, String> {
        val missing =
            scenes
                .sortedBy { it.orderIndex }
                .filter { scene ->
                    scene.backgroundImagePath?.let { File(it).exists() } != true
                }
        if (missing.isEmpty()) return emptyMap()

        val prompts =
            ScenePromptBuilder(
                project.visualPrompt,
                project.globalVisualStyle,
                project.negativePrompt
            ).build(
                missing.map { ScenePromptBuilder.SceneInput(it.label, it.prompt) }
            )

        val generator =
            AiHordeSceneGenerator(
                AiHordeClient(AiHordeSettings.apiKey(applicationContext)),
                File(applicationContext.filesDir, "ai_horde/${project.id}")
            )

        return generator.generate(
            sceneIds = missing.map { it.id },
            prompts = prompts,
            outputWidth = project.resolutionWidth,
            outputHeight = project.resolutionHeight,
            baseSeed = (project.id.hashCode().toLong() and 0xffffffL) + 1L
        ) { done, total, status ->
            val label = "Bilder $done von $total – $status"
            val percent = done * 100 / total.coerceAtLeast(1)
            setProgressAsync(
                workDataOf(
                    KEY_PROGRESS_PERCENT to percent,
                    KEY_CURRENT_SCENE to label
                )
            )
            updateNotification(label, percent)
        }
    }

    private suspend fun generateComfyUiScenes(
        repository: ProjectRepository,
        project: com.example.aivideostudio.data.ProjectEntity,
        scenes: List<com.example.aivideostudio.data.SceneEntity>,
        aiGeneratedMedia: MutableMap<String, SceneMediaInfo>
    ) {
        val comfyUiBaseUrl =
            project.comfyUiBaseUrl

        val workflowId =
            project.selectedWorkflowId

        if (
            comfyUiBaseUrl.isNullOrBlank() ||
            workflowId.isNullOrBlank()
        ) {
            throw IllegalStateException(
                "ComfyUI-Server und Workflow müssen eingerichtet sein."
            )
        }

        val storedWorkflow =
            WorkflowRepository()
                .listWorkflows(
                    applicationContext
                )
                .firstOrNull {
                    it.id == workflowId
                }
                ?: throw IllegalStateException(
                    "Workflow wurde nicht gefunden."
                )

        val orchestrator =
            SceneGenerationOrchestrator(
                applicationContext,
                comfyUiBaseUrl
            )

        // Sind alle Szenen fertig, wird ohne Server neu zusammengesetzt.
        val needsServer =
            scenes.any { scene ->
                scene.generationStatus != GenerationStatus.GENERATED.name ||
                    scene.generatedMediaPath?.let { File(it).exists() } != true
            }

        if (needsServer) {
            orchestrator.connectionError()?.let {
                throw IllegalStateException(it)
            }
        }

        if (Ltx.isLtx(workflowId)) {
            generateTakes(repository, project, scenes.sortedBy { it.orderIndex }, orchestrator, workflowId, aiGeneratedMedia)
            return
        }

        if (needsServer) {
            orchestrator.singingProblem(
                project.songFilePath,
                scenes.filter { it.generationStatus != GenerationStatus.GENERATED.name },
                project.characterReferenceImagePath
            )?.let { throw IllegalStateException(it) }
        }

        val sortedScenes =
            scenes.sortedBy {
                it.orderIndex
            }

        val prompts =
            ScenePromptBuilder(project.visualPrompt, project.globalVisualStyle, project.negativePrompt)
                .videoPrompts(sortedScenes.map { ScenePromptBuilder.SceneInput(it.label, it.prompt) })

        for (
            (index, scene)
            in sortedScenes.withIndex()
        ) {
            val progressPercent =
                (
                    index * 100
                ) /
                    sortedScenes.size
                        .coerceAtLeast(1)

            val statusLabel =
                "ComfyUI – Szene ${index + 1} von ${sortedScenes.size}: ${scene.label}"

            setProgressAsync(
                workDataOf(
                    KEY_PROGRESS_PERCENT to
                        progressPercent,
                    KEY_CURRENT_SCENE to
                        statusLabel
                )
            )

            updateNotification(
                statusLabel,
                progressPercent
            )

            val alreadyGenerated =
                scene.generationStatus ==
                    GenerationStatus.GENERATED.name &&
                    scene.generatedMediaPath != null &&
                    File(
                        scene.generatedMediaPath
                    ).exists()

            if (alreadyGenerated) {
                aiGeneratedMedia[scene.id] =
                    SceneMediaInfo(
                        scene.generatedMediaPath!!,
                        GeneratedMediaType.valueOf(
                            scene.generatedMediaType
                        ),
                        Takes.offsetSeconds(scene.generatedMediaPath, scene.startTimeSeconds)
                    )

                continue
            }

            repository.markSceneGenerating(
                scene
            )

            val referenceImagePath =
                scene.referenceImagePath
                    ?: project.characterReferenceImagePath

            val result =
                orchestrator.generateScene(
                    scene = scene,
                    workflow = storedWorkflow,
                    negativePrompt =
                        project.negativePrompt,
                    width =
                        project.resolutionWidth,
                    height =
                        project.resolutionHeight,
                    characterReferenceImagePath =
                        referenceImagePath,
                    prompt = prompts[index],
                    singing = orchestrator.singingFor(project.songFilePath, scene),
                    onStatusUpdate = { statusText ->
                    val combinedLabel =
                        "$statusLabel – $statusText"

                    setProgressAsync(
                        workDataOf(
                            KEY_PROGRESS_PERCENT to
                                progressPercent,
                            KEY_CURRENT_SCENE to
                                combinedLabel
                        )
                    )

                    updateNotification(
                        combinedLabel,
                        progressPercent
                    )
                    }
                )

            when (result) {
                is SceneGenerationResult.Success -> {
                    repository.markSceneGenerated(
                        scene,
                        result.filePath,
                        result.mediaType
                    )

                    aiGeneratedMedia[scene.id] =
                        SceneMediaInfo(
                            result.filePath,
                            result.mediaType
                        )
                }

                is SceneGenerationResult.Failure -> {
                    repository.markSceneFailed(
                        scene,
                        result.message
                    )

                    throw IllegalStateException(
                        "ComfyUI-Szene '${scene.label}' fehlgeschlagen: ${result.message}"
                    )
                }
            }
        }
    }

    /** LTX-2.5: mehrere Szenen je Durchlauf, damit Figuren, Bühne und Licht über die Schnitte gleich bleiben. */
    private suspend fun generateTakes(
        repository: ProjectRepository,
        project: com.example.aivideostudio.data.ProjectEntity,
        sortedScenes: List<com.example.aivideostudio.data.SceneEntity>,
        orchestrator: SceneGenerationOrchestrator,
        workflowId: String,
        aiGeneratedMedia: MutableMap<String, SceneMediaInfo>
    ) {
        val byId = sortedScenes.associateBy { it.id }
        val pending = ArrayList<com.example.aivideostudio.storyboard.Shot>()
        for (shot in orchestrator.shots(project, sortedScenes)) {
            val scene = byId.getValue(shot.sceneId)
            val path = scene.generatedMediaPath
            if (scene.generationStatus == GenerationStatus.GENERATED.name && path != null && File(path).exists()) {
                aiGeneratedMedia[scene.id] = SceneMediaInfo(
                    path,
                    GeneratedMediaType.valueOf(scene.generatedMediaType),
                    Takes.offsetSeconds(path, scene.startTimeSeconds)
                )
            } else {
                pending.add(shot)
            }
        }
        if (pending.isEmpty()) return
        orchestrator.ltxProblem(workflowId, pending)?.let { throw IllegalStateException(it) }

        val takes = Takes.group(pending, Ltx.MAX_SECONDS)
        for ((index, take) in takes.withIndex()) {
            val takeScenes = take.shots.map { byId.getValue(it.sceneId) }
            val percent = index * 100 / takes.size
            val label = "Szene ${index + 1} von ${takes.size}"
            fun report(text: String) {
                setProgressAsync(workDataOf(KEY_PROGRESS_PERCENT to percent, KEY_CURRENT_SCENE to text))
                updateNotification(text, percent)
            }
            report(label)
            takeScenes.forEach { repository.markSceneGenerating(it) }
            val result = orchestrator.generateTake(project, workflowId, take, takeScenes.first().seed) { status ->
                report("$label – $status")
            }
            when (result) {
                is SceneGenerationResult.Success -> takeScenes.forEach { scene ->
                    repository.markSceneGenerated(scene, result.filePath, result.mediaType)
                    aiGeneratedMedia[scene.id] = SceneMediaInfo(
                        result.filePath,
                        result.mediaType,
                        Takes.offsetSeconds(result.filePath, scene.startTimeSeconds)
                    )
                }
                is SceneGenerationResult.Failure -> {
                    takeScenes.forEach { repository.markSceneFailed(it, result.message) }
                    throw IllegalStateException("$label fehlgeschlagen: ${result.message}")
                }
            }
        }
    }

    private fun updateNotification(
        contentText: String,
        progressPercent: Int
    ) {
        try {
            val notification =
                RenderNotifications.buildNotification(
                    applicationContext,
                    contentText,
                    progressPercent
                )

            NotificationManagerCompat
                .from(applicationContext)
                .notify(
                    RenderNotifications.NOTIFICATION_ID,
                    notification
                )
        } catch (_: SecurityException) {
        }
    }

    private fun resolutionLabelFromHeight(
        height: Int
    ): String {
        return when (height) {
            720 -> "720p"
            2160 -> "4K"
            else -> "1080p"
        }
    }

    companion object {
        fun workName(projectId: String) = "render_job_$projectId"

        const val KEY_PROJECT_ID = "project_id"
        const val KEY_PROGRESS_PERCENT = "progress_percent"
        const val KEY_CURRENT_SCENE = "current_scene"
        const val KEY_OUTPUT_PATH = "output_path"
        const val KEY_ERROR_MESSAGE = "error_message"
    }
}