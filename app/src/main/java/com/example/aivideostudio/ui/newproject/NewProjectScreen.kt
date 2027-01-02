package com.example.aivideostudio.ui.newproject

import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.material3.TextButton
import com.example.aivideostudio.comfyui.ComfyUiSettings
import androidx.compose.foundation.clickable
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import com.example.aivideostudio.ui.components.GradientButton
import com.example.aivideostudio.ui.components.Hint
import com.example.aivideostudio.ui.components.Panel
import com.example.aivideostudio.ui.components.StudioScaffold
import com.example.aivideostudio.ui.server.ServerFields
import com.example.aivideostudio.ui.theme.Andromeda
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.aivideostudio.audio.SongGenre
import com.example.aivideostudio.comfyui.StoredWorkflow
import com.example.aivideostudio.comfyui.WorkflowRepository
import com.example.aivideostudio.data.RenderMode
import com.example.aivideostudio.render.ReferenceImages
import com.example.aivideostudio.horde.AiHordeSettings
import com.example.aivideostudio.util.FileCopyUtils
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private fun genreDisplayName(genre: SongGenre?): String {
    return when (genre) {
        null -> "Automatisch erkennen"
        SongGenre.BALLADE -> "Ballade"
        SongGenre.POP -> "Pop"
        SongGenre.ROCK -> "Rock"
        SongGenre.METAL -> "Metal"
        SongGenre.HIP_HOP -> "Hip-Hop"
        SongGenre.OTHER -> "Sonstiges"
    }
}

private fun decodePreview(path: String): Bitmap? {
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeFile(path, bounds)
    var sampleSize = 1
    while (maxOf(bounds.outWidth, bounds.outHeight) / sampleSize > 1024) {
        sampleSize *= 2
    }
    val options = BitmapFactory.Options().apply { inSampleSize = sampleSize }
    return BitmapFactory.decodeFile(path, options)
}

@Composable
fun NewProjectScreen(onMenu: () -> Unit, onProjectCreated: (String) -> Unit, viewModel: NewProjectViewModel = viewModel()) {
    val uiState by viewModel.uiState.collectAsState()
    LaunchedEffect(uiState) {
        val currentState = uiState
        if (currentState is NewProjectUiState.Created) {
            onProjectCreated(currentState.projectId)
        }
    }
    NewProjectForm(uiState, onMenu, viewModel::createProject)
}

typealias CreateProject = (
    String, String, String, String, String, RenderMode, String?, String, String, String?, String?, SongGenre?
) -> Unit

@Composable
fun NewProjectForm(uiState: NewProjectUiState, onMenu: () -> Unit, createProject: CreateProject) {
    val context = LocalContext.current
    val coroutineScope = rememberCoroutineScope()

    var projectName by rememberSaveable { mutableStateOf("Mein Musikvideo") }
    var visualPrompt by rememberSaveable { mutableStateOf(com.example.aivideostudio.rico.RicoDraft.take()) }
    var globalVisualStyle by rememberSaveable { mutableStateOf("dark fantasy, cinematic, dramatic lighting, high detail") }
    var negativePrompt by rememberSaveable { mutableStateOf("low quality, blurry, distorted, deformed, bad anatomy, duplicate, text, watermark, logo") }
    var selectedSongUri by remember { mutableStateOf<Uri?>(null) }
    var referenceImagePath by rememberSaveable { mutableStateOf<String?>(null) }
    var referencePreview by remember { mutableStateOf(referenceImagePath?.let { decodePreview(it) }) }
    var resolutionExpanded by remember { mutableStateOf(false) }
    var selectedResolution by rememberSaveable { mutableStateOf("1080p") }
    var aspectExpanded by remember { mutableStateOf(false) }
    var selectedAspect by rememberSaveable { mutableStateOf("16:9") }
    var hordeKey by remember { mutableStateOf(AiHordeSettings.savedKey(context)) }
    var renderMode by rememberSaveable {
        mutableStateOf(if (ComfyUiSettings.load(context).isBlank()) RenderMode.AIHORDE else RenderMode.COMFYUI)
    }
    var showAdvanced by rememberSaveable { mutableStateOf(false) }
    var workflowExpanded by remember { mutableStateOf(false) }
    var availableWorkflows by remember { mutableStateOf<List<StoredWorkflow>>(emptyList()) }
    var selectedWorkflow by remember { mutableStateOf<StoredWorkflow?>(null) }
    var genreExpanded by remember { mutableStateOf(false) }
    var selectedGenre by remember { mutableStateOf<SongGenre?>(null) }

    val workflowRepository = remember { WorkflowRepository() }

    LaunchedEffect(renderMode) {
        if (renderMode == RenderMode.COMFYUI) {
            availableWorkflows = withContext(Dispatchers.IO) {
                workflowRepository.listWorkflows(context)
            }
            if (selectedWorkflow == null) selectedWorkflow = availableWorkflows.firstOrNull()
        }
    }

    val songPickerLauncher = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        selectedSongUri = uri
    }

    // Bis zu vier Figurenbilder, die zu einem Referenzblatt zusammengesetzt werden.
    val referencePickerLauncher = rememberLauncherForActivityResult(ActivityResultContracts.GetMultipleContents()) { uris ->
        if (uris.isNotEmpty()) {
            coroutineScope.launch {
                val result = withContext(Dispatchers.IO) {
                    val path = FileCopyUtils.createReferenceSheet(context, uris)
                    val preview = path?.let { decodePreview(it) }
                    Pair(path, preview)
                }
                if (result.first != null) {
                    referenceImagePath = result.first
                    referencePreview = result.second
                }
            }
        }
    }

    StudioScaffold(
        title = "Neues Projekt",
        onMenu = onMenu,
        bottomBar = {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                when (uiState) {
                    is NewProjectUiState.Analyzing -> {
                        Hint("Der Song wird analysiert ...")
                        LinearProgressIndicator(Modifier.fillMaxWidth())
                    }
                    is NewProjectUiState.Error -> Text(uiState.message, color = Andromeda.Error)
                    else -> if (selectedSongUri == null) Hint("Wähle zuerst einen Song.")
                }
                GradientButton(
                    "Drehbuch erstellen",
                    onClick = {
                        val songUri = selectedSongUri
                        if (songUri != null) {
                            val localSongPath = FileCopyUtils.copyUriToInternalStorage(context, songUri, "song_input")
                            if (localSongPath != null) {
                                createProject(
                                    projectName,
                                    localSongPath,
                                    visualPrompt,
                                    selectedResolution,
                                    selectedAspect,
                                    renderMode,
                                    if (renderMode == RenderMode.COMFYUI) ComfyUiSettings.load(context) else null,
                                    globalVisualStyle,
                                    negativePrompt,
                                    referenceImagePath,
                                    selectedWorkflow?.id,
                                    selectedGenre
                                )
                            }
                        }
                    },
                    enabled = selectedSongUri != null &&
                        uiState !is NewProjectUiState.Analyzing &&
                        (renderMode != RenderMode.COMFYUI || selectedWorkflow != null),
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }
    ) { paddingValues ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(paddingValues)
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Panel(title = "Song") {
                OutlinedTextField(
                    value = projectName,
                    onValueChange = { projectName = it },
                    label = { Text("Projektname") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedButton(onClick = { songPickerLauncher.launch("audio/*") }, modifier = Modifier.fillMaxWidth()) {
                    Text(if (selectedSongUri == null) "Song auswählen" else "Song ausgewählt, ändern")
                }
            }

            Panel(title = "Figuren") {
                referencePreview?.let {
                    Image(
                        bitmap = it.asImageBitmap(),
                        contentDescription = "Vorschau der Figurenbilder",
                        contentScale = ContentScale.Fit,
                        modifier = Modifier.fillMaxWidth().height(180.dp)
                    )
                }
                OutlinedButton(onClick = { referencePickerLauncher.launch("image/*") }, modifier = Modifier.fillMaxWidth()) {
                    Text(if (referenceImagePath == null) "Bis zu 4 Bilder auswählen" else "Bilder ändern")
                }
                if (referenceImagePath != null) {
                    TextButton(onClick = { referenceImagePath = null; referencePreview = null }) { Text("Bilder entfernen") }
                }
                val cutOut = remember(referencePreview) { referencePreview?.let { ReferenceImages.isCutOut(it) } == true }
                if (cutOut) {
                    Text(
                        "Dein Bild hat keinen Hintergrund. Die App setzt die Figur ins Dunkle. Schöner wird es mit einem Bild, auf dem sie schon in der Szene steht.",
                        color = Andromeda.Error
                    )
                }
                Hint("Am besten nah, mit ganzem Gesicht und passender Umgebung, zum Beispiel nachts am Fjord. Bei Gesang wird genau dieses Bild lebendig.")
            }

            Panel(title = "Geschichte") {
                OutlinedTextField(
                    value = visualPrompt,
                    onValueChange = { visualPrompt = it },
                    label = { Text("Was soll passieren?") },
                    modifier = Modifier.fillMaxWidth(),
                    minLines = 6,
                    maxLines = 14
                )
                Hint("Jeder Absatz erzählt den nächsten Teil, in dieser Reihenfolge kommen die Szenen.")
            }

            Panel(title = "Bildart") {
                listOf(
                    Triple(RenderMode.COMFYUI, "Echtes Video", "Bewegte Clips von deinem GPU-Server"),
                    Triple(RenderMode.AIHORDE, "Bilder", "Kostenlos über aihorde.net, dorthin geht dein Text"),
                    Triple(RenderMode.OFFLINE, "Offline", "Animiert dein Bild direkt auf dem Gerät")
                ).forEach { (mode, title, detail) ->
                    Row(
                        Modifier.fillMaxWidth().clickable { renderMode = mode },
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        RadioButton(selected = renderMode == mode, onClick = { renderMode = mode })
                        Column {
                            Text(title)
                            Hint(detail)
                        }
                    }
                }
                if (renderMode == RenderMode.AIHORDE) {
                    OutlinedTextField(
                        value = hordeKey,
                        onValueChange = {
                            hordeKey = it
                            AiHordeSettings.save(context, it)
                        },
                        label = { Text("Horde-Schlüssel (optional)") },
                        visualTransformation = PasswordVisualTransformation(),
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }

            if (renderMode == RenderMode.COMFYUI) {
                Panel(title = "GPU-Server") {
                    ServerFields(context)
                if (availableWorkflows.isEmpty()) {
                    Hint("Kein Workflow vorhanden.")
                } else {
                    ExposedDropdownMenuBox(expanded = workflowExpanded, onExpandedChange = { workflowExpanded = it }) {
                        OutlinedTextField(
                            value = selectedWorkflow?.name ?: "Workflow wählen",
                            onValueChange = {},
                            readOnly = true,
                            label = { Text("Qualität") },
                            trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = workflowExpanded) },
                            modifier = Modifier
                                .fillMaxWidth()
                                .menuAnchor()
                        )
                        DropdownMenu(expanded = workflowExpanded, onDismissRequest = { workflowExpanded = false }) {
                            availableWorkflows.forEach { workflow ->
                                DropdownMenuItem(text = { Text(workflow.name) }, onClick = {
                                    selectedWorkflow = workflow
                                    workflowExpanded = false
                                })
                            }
                        }
                    }
                }
                }
            }

            Panel(title = "Format") {
            ExposedDropdownMenuBox(expanded = resolutionExpanded, onExpandedChange = { resolutionExpanded = it }) {
                OutlinedTextField(
                    value = selectedResolution,
                    onValueChange = {},
                    readOnly = true,
                    label = { Text("Auflösung") },
                    trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = resolutionExpanded) },
                    modifier = Modifier
                        .fillMaxWidth()
                        .menuAnchor()
                )
                DropdownMenu(expanded = resolutionExpanded, onDismissRequest = { resolutionExpanded = false }) {
                    listOf("720p", "1080p", "4K").forEach { option ->
                        DropdownMenuItem(text = { Text(option) }, onClick = {
                            selectedResolution = option
                            resolutionExpanded = false
                        })
                    }
                }
            }

            ExposedDropdownMenuBox(expanded = aspectExpanded, onExpandedChange = { aspectExpanded = it }) {
                OutlinedTextField(
                    value = selectedAspect,
                    onValueChange = {},
                    readOnly = true,
                    label = { Text("Seitenverhältnis") },
                    trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = aspectExpanded) },
                    modifier = Modifier
                        .fillMaxWidth()
                        .menuAnchor()
                )
                DropdownMenu(expanded = aspectExpanded, onDismissRequest = { aspectExpanded = false }) {
                    listOf("16:9", "9:16", "1:1").forEach { option ->
                        DropdownMenuItem(text = { Text(option) }, onClick = {
                            selectedAspect = option
                            aspectExpanded = false
                        })
                    }
                }
            }

            }

            TextButton(onClick = { showAdvanced = !showAdvanced }) {
                Text(if (showAdvanced) "Weniger Einstellungen" else "Mehr Einstellungen")
            }
            if (showAdvanced) {
                Panel(title = "Feineinstellungen") {
            ExposedDropdownMenuBox(expanded = genreExpanded, onExpandedChange = { genreExpanded = it }) {
                OutlinedTextField(
                    value = genreDisplayName(selectedGenre),
                    onValueChange = {},
                    readOnly = true,
                    label = { Text("Genre") },
                    trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = genreExpanded) },
                    modifier = Modifier
                        .fillMaxWidth()
                        .menuAnchor()
                )
                DropdownMenu(expanded = genreExpanded, onDismissRequest = { genreExpanded = false }) {
                    val options = listOf<SongGenre?>(null, SongGenre.BALLADE, SongGenre.POP, SongGenre.ROCK, SongGenre.METAL, SongGenre.HIP_HOP)
                    options.forEach { option ->
                        DropdownMenuItem(text = { Text(genreDisplayName(option)) }, onClick = {
                            selectedGenre = option
                            genreExpanded = false
                        })
                    }
                }
            }
                    OutlinedTextField(
                        value = globalVisualStyle,
                        onValueChange = { globalVisualStyle = it },
                        label = { Text("Stil für jede Szene") },
                        modifier = Modifier.fillMaxWidth(),
                        minLines = 2
                    )
                    OutlinedTextField(
                        value = negativePrompt,
                        onValueChange = { negativePrompt = it },
                        label = { Text("Was nicht vorkommen soll") },
                        modifier = Modifier.fillMaxWidth(),
                        minLines = 2
                    )
                }
            }
        }
    }
}
