package com.example.aivideostudio.render

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.example.aivideostudio.comfyui.Ltx
import com.example.aivideostudio.comfyui.WorkflowRepository
import com.example.aivideostudio.data.AppDatabase
import com.example.aivideostudio.data.ProjectRepository
import com.example.aivideostudio.data.RenderMode
import com.example.aivideostudio.horde.ScenePromptBuilder
import com.example.aivideostudio.storyboard.Take
import com.example.aivideostudio.util.RenderErrorLogger

class SingleSceneRegenerationWorker(context: Context, parameters: WorkerParameters) : CoroutineWorker(context, parameters) {

    override suspend fun doWork(): Result {
        val projectId = inputData.getString(KEY_PROJECT_ID) ?: return Result.failure()
        val sceneId = inputData.getString(KEY_SCENE_ID) ?: return Result.failure()
        val useNewSeed = inputData.getBoolean(KEY_USE_NEW_SEED, false)

        val database = AppDatabase.getInstance(applicationContext)
        val repository = ProjectRepository(database)

        val project = repository.getProject(projectId) ?: return Result.failure(
            workDataOf(KEY_ERROR_MESSAGE to "Ungültige Datei.")
        )

        val renderMode = try {
            RenderMode.valueOf(project.renderMode)
        } catch (exception: Exception) {
            RenderMode.OFFLINE
        }

        if (renderMode != RenderMode.COMFYUI) {
            return Result.failure(workDataOf(KEY_ERROR_MESSAGE to "Einzelszenen-Neugenerierung ist nur im ComfyUI-Modus möglich."))
        }

        val comfyUiBaseUrl = project.comfyUiBaseUrl
        val workflowId = project.selectedWorkflowId
        if (comfyUiBaseUrl.isNullOrBlank() || workflowId.isNullOrBlank()) {
            return Result.failure(workDataOf(KEY_ERROR_MESSAGE to "ComfyUI-Server nicht erreichbar."))
        }

        val scenes = repository.getScenes(projectId)
        val scene = scenes.firstOrNull { it.id == sceneId } ?: return Result.failure(
            workDataOf(KEY_ERROR_MESSAGE to "Ungültige Datei.")
        )

        val workflowRepository = WorkflowRepository()
        val storedWorkflow = workflowRepository.listWorkflows(applicationContext).firstOrNull { it.id == workflowId }
            ?: return Result.failure(workDataOf(KEY_ERROR_MESSAGE to "Erzeugung fehlgeschlagen."))

        val newSeed = if (useNewSeed) kotlin.random.Random.nextLong().let { if (it < 0) -it else it } else scene.seed
        repository.resetSceneForRegeneration(scene, if (useNewSeed) newSeed else null)
        val refreshedScene = scene.copy(seed = newSeed)
        repository.markSceneGenerating(refreshedScene)

        try {
            setForeground(RenderNotifications.buildForegroundInfo(applicationContext, "Szene wird neu erzeugt", 0))
        } catch (exception: Exception) {
            RenderErrorLogger.logRenderFailure(applicationContext, exception, "Vordergrunddienst für Einzelszene")
        }

        val orchestrator = SceneGenerationOrchestrator(applicationContext, comfyUiBaseUrl)
        val connectionError = orchestrator.connectionError()
        if (connectionError != null) {
            repository.markSceneFailed(refreshedScene, connectionError)
            return Result.failure(workDataOf(KEY_ERROR_MESSAGE to connectionError))
        }

        if (Ltx.isLtx(workflowId)) {
            val shot = orchestrator.shots(project, scenes.sortedBy { it.orderIndex }).first { it.sceneId == sceneId }
            val result = orchestrator.ltxProblem(workflowId, listOf(shot))?.let { SceneGenerationResult.Failure(it) }
                ?: orchestrator.generateTake(project, workflowId, Take(listOf(shot)), refreshedScene.seed) { statusText ->
                    setProgressAsync(workDataOf(KEY_STATUS_TEXT to statusText))
                }
            return finish(repository, refreshedScene, result)
        }

        orchestrator.singingProblem(project.songFilePath, listOf(refreshedScene), project.characterReferenceImagePath)?.let {
            repository.markSceneFailed(refreshedScene, it)
            return Result.failure(workDataOf(KEY_ERROR_MESSAGE to it))
        }

        val sortedScenes = scenes.sortedBy { it.orderIndex }
        val prompt =
            ScenePromptBuilder(project.visualPrompt, project.globalVisualStyle, project.negativePrompt)
                .videoPrompts(sortedScenes.map { ScenePromptBuilder.SceneInput(it.label, it.prompt) })[
                    sortedScenes.indexOfFirst { it.id == sceneId }
                ]

        val result = orchestrator.generateScene(
            scene = refreshedScene,
            workflow = storedWorkflow,
            negativePrompt = project.negativePrompt,
            width = project.resolutionWidth,
            height = project.resolutionHeight,
            characterReferenceImagePath = scene.referenceImagePath ?: project.characterReferenceImagePath,
            prompt = prompt,
            singing = orchestrator.singingFor(project.songFilePath, refreshedScene),
            onStatusUpdate = { statusText ->
                setProgressAsync(workDataOf(KEY_STATUS_TEXT to statusText))
            }
        )

        return finish(repository, refreshedScene, result)
    }

    private suspend fun finish(
        repository: ProjectRepository,
        scene: com.example.aivideostudio.data.SceneEntity,
        result: SceneGenerationResult
    ): Result = when (result) {
        is SceneGenerationResult.Success -> {
            repository.markSceneGenerated(scene, result.filePath, result.mediaType)
            Result.success()
        }
        is SceneGenerationResult.Failure -> {
            repository.markSceneFailed(scene, result.message)
            Result.failure(workDataOf(KEY_ERROR_MESSAGE to result.message))
        }
    }

    companion object {
        const val KEY_PROJECT_ID = "project_id"
        const val KEY_SCENE_ID = "scene_id"
        const val KEY_USE_NEW_SEED = "use_new_seed"
        const val KEY_STATUS_TEXT = "status_text"
        const val KEY_ERROR_MESSAGE = "error_message"
    }
}
