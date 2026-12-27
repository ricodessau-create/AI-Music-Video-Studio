package com.example.aivideostudio.ui.editor

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.work.Data
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import com.example.aivideostudio.data.GeneratedMediaType
import com.example.aivideostudio.data.GenerationStatus
import com.example.aivideostudio.data.ProjectEntity
import com.example.aivideostudio.data.SceneEntity
import com.example.aivideostudio.data.saveScenesRaw
import com.example.aivideostudio.di.ServiceLocator
import com.example.aivideostudio.render.SingleSceneRegenerationWorker
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.util.UUID

class SceneEditorViewModel(application: Application) : AndroidViewModel(application) {

    private val repository = ServiceLocator.getProjectRepository(application)
    private val workManager = WorkManager.getInstance(application)

    private val _scenes = MutableStateFlow<List<SceneEntity>>(emptyList())
    val scenes: StateFlow<List<SceneEntity>> = _scenes.asStateFlow()

    private val _project = MutableStateFlow<ProjectEntity?>(null)
    val project: StateFlow<ProjectEntity?> = _project.asStateFlow()

    private var currentProjectId: String = ""
    fun load(projectId: String) {
        if (currentProjectId == projectId) return
        currentProjectId = projectId
        viewModelScope.launch {
            repository.observeScenes(projectId).collect { list ->
                _scenes.value = list
            }
        }
        viewModelScope.launch {
            _project.value = repository.getProject(projectId)
        }
    }

    /** Text oder Vorlage geändert: der alte Clip passt nicht mehr. */
    private fun SceneEntity.outdated() = copy(
        generationStatus = GenerationStatus.NOT_GENERATED.name,
        generatedMediaPath = null,
        generatedMediaType = GeneratedMediaType.NONE.name,
        generationErrorMessage = null
    )

    fun updateScenePrompt(scene: SceneEntity, newPrompt: String) {
        viewModelScope.launch { repository.updateScene(scene.copy(prompt = newPrompt).outdated()) }
    }

    fun updateSceneBackgroundImage(scene: SceneEntity, imagePath: String) {
        viewModelScope.launch { repository.updateScene(scene.copy(backgroundImagePath = imagePath)) }
    }

    fun clearSceneBackgroundImage(scene: SceneEntity) {
        viewModelScope.launch { repository.updateScene(scene.copy(backgroundImagePath = null)) }
    }

    fun updateSceneReferenceImage(scene: SceneEntity, imagePath: String) {
        viewModelScope.launch { repository.updateScene(scene.copy(referenceImagePath = imagePath).outdated()) }
    }

    fun clearSceneReferenceImage(scene: SceneEntity) {
        viewModelScope.launch { repository.updateScene(scene.copy(referenceImagePath = null).outdated()) }
    }

    fun updateSceneTiming(scene: SceneEntity, startTime: Double, endTime: Double) {
        if (endTime <= startTime) return
        viewModelScope.launch {
            val currentScenes = _scenes.value.sortedBy { it.orderIndex }
            val sceneIndex = currentScenes.indexOfFirst { it.id == scene.id }
            if (sceneIndex < 0) {
                repository.updateScene(scene.copy(startTimeSeconds = startTime, endTimeSeconds = endTime))
                return@launch
            }
            val nextScene = currentScenes.getOrNull(sceneIndex + 1)
            val minimumNextDuration = 1.0
            if (nextScene != null && endTime >= nextScene.endTimeSeconds - minimumNextDuration) {
                return@launch
            }
            repository.updateScene(scene.copy(startTimeSeconds = startTime, endTimeSeconds = endTime))
            if (nextScene != null && nextScene.startTimeSeconds != endTime) {
                repository.updateScene(nextScene.copy(startTimeSeconds = endTime))
            }
        }
    }

    fun deleteScene(scene: SceneEntity) {
        viewModelScope.launch { repository.deleteScene(scene) }
    }

    fun duplicateScene(scene: SceneEntity) {
        viewModelScope.launch {
            val duplicated = scene.copy(id = UUID.randomUUID().toString(), orderIndex = scene.orderIndex + 1)
            val currentScenes = _scenes.value.toMutableList()
            currentScenes.add(duplicated)
            repository.saveScenesRaw(currentScenes)
        }
    }

    fun moveSceneUp(scene: SceneEntity) = reorderScene(scene, moveUp = true)

    fun moveSceneDown(scene: SceneEntity) = reorderScene(scene, moveUp = false)

    fun regenerateScene(scene: SceneEntity, useNewSeed: Boolean) {
        val inputData = Data.Builder()
            .putString(SingleSceneRegenerationWorker.KEY_PROJECT_ID, currentProjectId)
            .putString(SingleSceneRegenerationWorker.KEY_SCENE_ID, scene.id)
            .putBoolean(SingleSceneRegenerationWorker.KEY_USE_NEW_SEED, useNewSeed)
            .build()
        val request = OneTimeWorkRequestBuilder<SingleSceneRegenerationWorker>().setInputData(inputData).build()
        workManager.enqueue(request)
    }

    private fun reorderScene(scene: SceneEntity, moveUp: Boolean) {
        viewModelScope.launch {
            val currentScenes = _scenes.value.sortedBy { it.orderIndex }.toMutableList()
            val index = currentScenes.indexOfFirst { it.id == scene.id }
            if (index < 0) return@launch
            val targetIndex = if (moveUp) index - 1 else index + 1
            if (targetIndex < 0 || targetIndex >= currentScenes.size) return@launch
            val temp = currentScenes[index]
            currentScenes[index] = currentScenes[targetIndex]
            currentScenes[targetIndex] = temp
            val reindexed = currentScenes.mapIndexed { newIndex, item -> item.copy(orderIndex = newIndex) }
            repository.saveScenesRaw(reindexed)
        }
    }

}
