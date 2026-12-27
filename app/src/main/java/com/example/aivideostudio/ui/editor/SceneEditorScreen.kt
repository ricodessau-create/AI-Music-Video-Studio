package com.example.aivideostudio.ui.editor

import kotlinx.coroutines.flow.map
import androidx.work.WorkManager
import androidx.compose.foundation.clickable
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.aivideostudio.data.GenerationStatus
import com.example.aivideostudio.data.RenderMode
import com.example.aivideostudio.data.SceneEntity
import com.example.aivideostudio.ui.components.GradientButton
import com.example.aivideostudio.ui.components.Hint
import com.example.aivideostudio.ui.components.Panel
import com.example.aivideostudio.ui.components.StatusChip
import com.example.aivideostudio.ui.components.StudioScaffold
import com.example.aivideostudio.ui.theme.Andromeda
import com.example.aivideostudio.util.FileCopyUtils

@Composable
fun SceneEditorScreen(
    projectId: String,
    onBack: () -> Unit,
    onOpenPreview: (String) -> Unit,
    onOpenSettings: (String) -> Unit,
    viewModel: SceneEditorViewModel = viewModel()
) {
    val context = LocalContext.current

    LaunchedEffect(projectId) {
        viewModel.load(projectId)
    }

    val scenes by viewModel.scenes.collectAsState()
    val project by viewModel.project.collectAsState()

    // Nur wenn wirklich ein Rendern läuft: sonst würde das Antippen eins starten.
    val rendering by remember(projectId) {
        WorkManager.getInstance(context).getWorkInfosForUniqueWorkFlow("render_job_$projectId")
            .map { infos -> infos.any { !it.state.isFinished } }
    }.collectAsState(initial = false)

    StoryboardContent(
        rendering = rendering,
        director = { if (project?.renderMode == RenderMode.COMFYUI.name) DirectorPanel(projectId, rendering) },
        title = project?.name ?: "Drehbuch",
        mode = project?.renderMode,
        scenes = scenes.sortedBy { it.orderIndex },
        onBack = onBack,
        onSettings = { onOpenSettings(projectId) },
        onCreateVideo = { onOpenPreview(projectId) },
        actions = { scene ->
            SceneActions(
                prompt = { viewModel.updateScenePrompt(scene, it) },
                delete = { viewModel.deleteScene(scene) },
                duplicate = { viewModel.duplicateScene(scene) },
                up = { viewModel.moveSceneUp(scene) },
                down = { viewModel.moveSceneDown(scene) },
                longer = { viewModel.updateSceneTiming(scene, scene.startTimeSeconds, scene.endTimeSeconds + 1.0) },
                shorter = { viewModel.updateSceneTiming(scene, scene.startTimeSeconds, scene.endTimeSeconds - 1.0) },
                generate = { newSeed -> viewModel.regenerateScene(scene, useNewSeed = newSeed) },
                image = { uri ->
                    val isVideo = project?.renderMode == RenderMode.COMFYUI.name
                    val prefix = if (isVideo) "scene_reference_" else "scene_background_"
                    val path = FileCopyUtils.copyUriToInternalStorage(context, uri, prefix + scene.id)
                    if (path != null) {
                        if (isVideo) viewModel.updateSceneReferenceImage(scene, path)
                        else viewModel.updateSceneBackgroundImage(scene, path)
                    }
                },
                clearImage = {
                    if (project?.renderMode == RenderMode.COMFYUI.name) viewModel.clearSceneReferenceImage(scene)
                    else viewModel.clearSceneBackgroundImage(scene)
                }
            )
        }
    )
}

class SceneActions(
    val prompt: (String) -> Unit = {},
    val delete: () -> Unit = {},
    val duplicate: () -> Unit = {},
    val up: () -> Unit = {},
    val down: () -> Unit = {},
    val longer: () -> Unit = {},
    val shorter: () -> Unit = {},
    val generate: (Boolean) -> Unit = {},
    val image: (android.net.Uri) -> Unit = {},
    val clearImage: () -> Unit = {}
)

@Composable
fun StoryboardContent(
    title: String,
    mode: String?,
    scenes: List<SceneEntity>,
    onBack: () -> Unit,
    onSettings: () -> Unit,
    onCreateVideo: () -> Unit,
    actions: (SceneEntity) -> SceneActions,
    rendering: Boolean = false,
    director: @Composable () -> Unit = {}
) {
    val isVideo = mode == RenderMode.COMFYUI.name
    StudioScaffold(
        title = title,
        onBack = onBack,
        actions = { IconButton(onClick = onSettings) { Icon(Icons.Filled.Settings, "Projekteinstellungen") } },
        bottomBar = {
            GradientButton(
                "Video erstellen",
                onCreateVideo,
                Modifier.fillMaxWidth().padding(16.dp),
                icon = Icons.Filled.Movie,
                enabled = scenes.isNotEmpty()
            )
        }
    ) { padding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(padding).padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item {
                val done = scenes.count { it.generationStatus == GenerationStatus.GENERATED.name }
                Column(Modifier.fillMaxWidth().clickable(enabled = rendering, onClick = onCreateVideo)) {
                    Text("Drehbuch", style = MaterialTheme.typography.headlineMedium)
                    Hint(if (isVideo) "$done von ${scenes.size} Szenen fertig" else "${scenes.size} Szenen")
                    if (isVideo && scenes.isNotEmpty()) {
                        LinearProgressIndicator(
                            progress = { done.toFloat() / scenes.size },
                            modifier = Modifier.fillMaxWidth().padding(top = 8.dp)
                        )
                    }
                    if (rendering) {
                        Text(
                            "Video wird erstellt. Hier tippen für den Fortschritt.",
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.padding(vertical = 8.dp)
                        )
                    }
                }
            }
            item { director() }
            itemsIndexed(scenes, key = { _, scene -> scene.id }) { index, scene ->
                SceneCard(index + 1, scene, isVideo, actions(scene))
            }
        }
    }
}

@Composable
private fun SceneCard(number: Int, scene: SceneEntity, isVideo: Boolean, actions: SceneActions) {
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) actions.image(uri)
    }
    var menu by remember { mutableStateOf(false) }
    // Eigener Zustand, damit der Cursor beim Speichern nicht springt.
    var text by remember(scene.id, scene.label) { mutableStateOf(scene.prompt) }
    val image = if (isVideo) scene.referenceImagePath else scene.backgroundImagePath

    Panel {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("Szene $number, ${scene.label}", style = MaterialTheme.typography.titleMedium)
                Hint("${clock(scene.startTimeSeconds)} bis ${clock(scene.endTimeSeconds)}")
            }
            if (isVideo) {
                StatusChip(statusLabel(scene.generationStatus), statusColor(scene.generationStatus))
            }
            Box {
                IconButton(onClick = { menu = true }) { Icon(Icons.Filled.MoreVert, "Mehr") }
                DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                    fun close(action: () -> Unit) {
                        menu = false
                        action()
                    }
                    DropdownMenuItem({ Text("1 Sekunde länger") }, { close(actions.longer) })
                    DropdownMenuItem({ Text("1 Sekunde kürzer") }, { close(actions.shorter) })
                    DropdownMenuItem({ Text("Nach oben") }, { close(actions.up) })
                    DropdownMenuItem({ Text("Nach unten") }, { close(actions.down) })
                    DropdownMenuItem({ Text("Duplizieren") }, { close(actions.duplicate) })
                    DropdownMenuItem(
                        { Text(if (image == null) "Eigenes Bild wählen" else "Bild ändern") },
                        { close { picker.launch("image/*") } }
                    )
                    if (image != null) DropdownMenuItem({ Text("Bild entfernen") }, { close(actions.clearImage) })
                    if (isVideo) DropdownMenuItem({ Text("Mit neuem Zufall erzeugen") }, { close { actions.generate(true) } })
                    DropdownMenuItem({ Text("Szene löschen", color = Andromeda.Error) }, { close(actions.delete) })
                }
            }
        }
        OutlinedTextField(
            value = text,
            onValueChange = {
                text = it
                actions.prompt(it)
            },
            label = { Text("Was passiert?") },
            modifier = Modifier.fillMaxWidth()
        )
        if (image != null) Hint("Eigenes Bild ausgewählt")
        if (scene.generationStatus == GenerationStatus.FAILED.name) {
            scene.generationErrorMessage?.let { Text(it, color = Andromeda.Error) }
        }
        if (isVideo) {
            OutlinedButton(
                onClick = { actions.generate(false) },
                enabled = scene.generationStatus != GenerationStatus.GENERATING.name,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(if (scene.generationStatus == GenerationStatus.GENERATED.name) "Neu erzeugen" else "Szene erzeugen")
            }
        }
    }
}

private fun clock(seconds: Double): String = "%d:%02d".format(seconds.toInt() / 60, seconds.toInt() % 60)

private fun statusColor(status: String) = when (status) {
    GenerationStatus.GENERATED.name -> Andromeda.Success
    GenerationStatus.GENERATING.name -> Andromeda.Warning
    GenerationStatus.FAILED.name -> Andromeda.Error
    else -> Andromeda.Muted
}

private fun statusLabel(status: String): String {
    return when (status) {
        GenerationStatus.NOT_GENERATED.name -> "Offen"
        GenerationStatus.GENERATING.name -> "Läuft"
        GenerationStatus.GENERATED.name -> "Fertig"
        GenerationStatus.FAILED.name -> "Fehlgeschlagen"
        else -> status
    }
}
