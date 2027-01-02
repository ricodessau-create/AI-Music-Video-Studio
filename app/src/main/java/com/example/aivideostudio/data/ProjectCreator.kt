package com.example.aivideostudio.data

import com.example.aivideostudio.audio.BeatDetector
import com.example.aivideostudio.audio.GenreEstimator
import com.example.aivideostudio.audio.PcmAudioDecoder
import com.example.aivideostudio.audio.SongGenre
import com.example.aivideostudio.storyboard.StoryboardGenerator
import com.example.aivideostudio.storyboard.VisualPromptAnalyzer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

const val DEFAULT_STYLE = "dark fantasy, cinematic, dramatic lighting, high detail"
const val DEFAULT_NEGATIVE = "low quality, blurry, distorted, deformed, bad anatomy, duplicate, text, watermark, logo"

/** Analysiert das Lied und legt Projekt samt Drehbuch an. */
suspend fun ProjectRepository.createWithScenes(
    name: String,
    songFilePath: String,
    story: String,
    resolutionLabel: String,
    aspectRatio: String,
    renderMode: RenderMode,
    comfyUiBaseUrl: String?,
    style: String,
    negativePrompt: String,
    characterReferenceImagePath: String?,
    workflowId: String?,
    manualGenre: SongGenre?
): String {
    val audio = withContext(Dispatchers.Default) {
        val decoded = PcmAudioDecoder(songFilePath).decode()
        BeatDetector(decoded.samples, decoded.sampleRate, decoded.channelCount).analyze()
    }
    val detectedGenre = GenreEstimator.estimate(audio)
    val size = RenderPresets.forResolutionLabel(resolutionLabel, aspectRatio)
    val projectId = createProject(
        name = name,
        songFilePath = songFilePath,
        audioFeatures = audio,
        visualPrompt = story,
        resolutionWidth = size.resolutionWidth,
        resolutionHeight = size.resolutionHeight,
        aspectRatio = aspectRatio,
        renderMode = renderMode,
        comfyUiBaseUrl = comfyUiBaseUrl,
        globalVisualStyle = style,
        negativePrompt = negativePrompt,
        characterReferenceImagePath = characterReferenceImagePath,
        selectedWorkflowId = workflowId,
        manualGenre = manualGenre,
        detectedGenre = detectedGenre
    )
    val scenes = StoryboardGenerator().generate(
        projectId = projectId,
        audioFeatures = audio,
        visualParameters = VisualPromptAnalyzer().analyze(story),
        basePrompt = story,
        globalVisualStyle = style,
        genre = manualGenre ?: detectedGenre
    )
    saveScenes(projectId, scenes)
    return projectId
}

/** Text oder Vorlage geändert: der alte Clip passt nicht mehr. */
fun SceneEntity.outdated() = copy(
    generationStatus = GenerationStatus.NOT_GENERATED.name,
    generatedMediaPath = null,
    generatedMediaType = GeneratedMediaType.NONE.name,
    generationErrorMessage = null
)
