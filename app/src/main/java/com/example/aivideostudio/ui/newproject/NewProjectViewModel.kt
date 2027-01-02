package com.example.aivideostudio.ui.newproject

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.aivideostudio.audio.SongGenre
import com.example.aivideostudio.data.RenderMode
import com.example.aivideostudio.data.createWithScenes
import com.example.aivideostudio.di.ServiceLocator
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

sealed class NewProjectUiState {
    object Idle : NewProjectUiState()
    object Analyzing : NewProjectUiState()
    data class Error(val message: String) : NewProjectUiState()
    data class Created(val projectId: String) : NewProjectUiState()
}

class NewProjectViewModel(application: Application) : AndroidViewModel(application) {

    private val repository = ServiceLocator.getProjectRepository(application)

    private val _uiState = MutableStateFlow<NewProjectUiState>(NewProjectUiState.Idle)
    val uiState: StateFlow<NewProjectUiState> = _uiState.asStateFlow()

    fun createProject(
        projectName: String,
        songFilePath: String,
        visualPrompt: String,
        resolutionLabel: String,
        aspectRatio: String,
        renderMode: RenderMode,
        comfyUiBaseUrl: String?,
        globalVisualStyle: String,
        negativePrompt: String,
        characterReferenceImagePath: String?,
        selectedWorkflowId: String?,
        manualGenre: SongGenre?
    ) {
        viewModelScope.launch {
            _uiState.value = NewProjectUiState.Analyzing
            try {
                val projectId = repository.createWithScenes(
                    name = projectName,
                    songFilePath = songFilePath,
                    story = visualPrompt,
                    resolutionLabel = resolutionLabel,
                    aspectRatio = aspectRatio,
                    renderMode = renderMode,
                    comfyUiBaseUrl = comfyUiBaseUrl,
                    style = globalVisualStyle,
                    negativePrompt = negativePrompt,
                    characterReferenceImagePath = characterReferenceImagePath,
                    workflowId = selectedWorkflowId,
                    manualGenre = manualGenre
                )
                _uiState.value = NewProjectUiState.Created(projectId)
            } catch (exception: Exception) {
                _uiState.value = NewProjectUiState.Error(exception.message ?: "Audio konnte nicht analysiert werden.")
            }
        }
    }
}
