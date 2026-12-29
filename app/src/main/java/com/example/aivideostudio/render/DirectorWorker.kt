package com.example.aivideostudio.render

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.example.aivideostudio.comfyui.ComfyUiClient
import com.example.aivideostudio.comfyui.ComfyUiConnectionConfig
import com.example.aivideostudio.comfyui.ComfyUiSettings
import com.example.aivideostudio.comfyui.ComfyUiUploadResult
import com.example.aivideostudio.comfyui.DirectorWorkflows
import com.example.aivideostudio.data.AppDatabase
import com.example.aivideostudio.data.GeneratedMediaType
import com.example.aivideostudio.data.GenerationStatus
import com.example.aivideostudio.data.ProjectRepository
import com.example.aivideostudio.storyboard.Director
import com.example.aivideostudio.storyboard.LyricAligner
import com.example.aivideostudio.storyboard.Lyrics
import com.example.aivideostudio.storyboard.SceneWorld
import com.example.aivideostudio.util.RenderErrorLogger
import java.io.File
import kotlin.math.ceil
import kotlinx.coroutines.CancellationException

/** Hört das Lied, ordnet die Szenen den Liedteilen zu und schreibt je Szene eine Einstellung. */
class DirectorWorker(context: Context, parameters: WorkerParameters) : CoroutineWorker(context, parameters) {

    override suspend fun doWork(): Result = try {
        direct()
        Result.success()
    } catch (exception: CancellationException) {
        throw exception
    } catch (exception: Exception) {
        RenderErrorLogger.logRenderFailure(applicationContext, exception, "Regie")
        Result.failure(workDataOf(KEY_ERROR to (exception.message ?: "Die Regie ist fehlgeschlagen.")))
    }

    private suspend fun direct() {
        val repository = ProjectRepository(AppDatabase.getInstance(applicationContext))
        val project = repository.getProject(inputData.getString(KEY_PROJECT_ID).orEmpty())
            ?: error("Projekt nicht gefunden.")
        val sections = Lyrics.parse(inputData.getString(KEY_LYRICS).orEmpty())
        require(sections.any { it.lines.isNotEmpty() }) { "Bitte den Liedtext einfügen." }
        val url = project.comfyUiBaseUrl?.takeIf { it.isNotBlank() } ?: error("Kein GPU-Server eingetragen.")
        val client = ComfyUiClient(
            ComfyUiConnectionConfig(url, secret = ComfyUiSettings.loadSecret(applicationContext, url))
        )
        client.connectionError()?.let { error(it) }
        check(client.hasModel("CLIPLoader", DirectorWorkflows.MODEL)) {
            "Auf dem Server fehlt das Sprachmodell. Im Server-Terminal eingeben:\n${DirectorWorkflows.DOWNLOAD}"
        }

        status("Lied wird hochgeladen")
        val song = File(project.songFilePath)
        check(song.exists()) { "Die Liedatei fehlt." }
        val upload = client.uploadImage("song_${project.id}.${song.extension.ifBlank { "mp3" }}", song.readBytes())
        val audioName = when (upload) {
            is ComfyUiUploadResult.Success -> upload.imageName
            is ComfyUiUploadResult.Failure -> error("Das Lied konnte nicht hochgeladen werden.")
        }

        val windows = ceil(project.songDurationSeconds / WINDOW_SECONDS).toInt()
        val heard = List(windows) { i ->
            status("Lied wird angehört: ${i + 1} von $windows")
            client.runForText(DirectorWorkflows.listen(audioName, i * WINDOW_SECONDS, WINDOW_SECONDS))
        }
        val starts = LyricAligner.sectionStarts(sections, heard, WINDOW_SECONDS)

        val scenes = repository.getScenes(project.id).sortedBy { it.orderIndex }
        val bySection = scenes.groupBy { scene ->
            val middle = (scene.startTimeSeconds + scene.endTimeSeconds) / 2
            starts.indexOfLast { it <= middle }.coerceAtLeast(0)
        }

        val world = SceneWorld.load(applicationContext, project.id)
        val written = ArrayList<String>()
        val updated = bySection.entries.sortedBy { it.key }.flatMap { (index, group) ->
            val section = sections[index]
            status("Regie schreibt: ${section.name} (${index + 1} von ${sections.size})")
            val answer = client.runForText(
                DirectorWorkflows.write(Director.instruction(project.visualPrompt, section, group.size, written, world))
            )
            val shots = Director.parse(answer, group.size)
            written.addAll(shots)
            group.mapIndexed { i, scene ->
                scene.copy(
                    label = section.name,
                    prompt = shots[i],
                    generationStatus = GenerationStatus.NOT_GENERATED.name,
                    generatedMediaPath = null,
                    generatedMediaType = GeneratedMediaType.NONE.name,
                    generationErrorMessage = null
                )
            }
        }
        // Erst speichern, wenn alles da ist: ein Abbruch lässt das alte Drehbuch stehen.
        updated.forEach { repository.updateScene(it) }
    }

    private suspend fun status(text: String) {
        setProgress(workDataOf(KEY_STATUS to text))
        try {
            setForeground(RenderNotifications.buildForegroundInfo(applicationContext, text, 0))
        } catch (exception: Exception) {
            RenderErrorLogger.logRenderFailure(applicationContext, exception, "Vordergrunddienst für Regie")
        }
    }

    companion object {
        const val KEY_PROJECT_ID = "project_id"
        const val KEY_LYRICS = "lyrics"
        const val KEY_STATUS = "status"
        const val KEY_ERROR = "error"
        private const val WINDOW_SECONDS = 6.0
        fun workName(projectId: String) = "director_$projectId"
    }
}
