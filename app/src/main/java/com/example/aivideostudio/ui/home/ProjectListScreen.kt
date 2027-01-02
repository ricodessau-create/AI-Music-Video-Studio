package com.example.aivideostudio.ui.home

import android.graphics.BitmapFactory
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.aivideostudio.data.ProjectEntity
import com.example.aivideostudio.data.RenderMode
import com.example.aivideostudio.ui.components.ConfirmDelete
import com.example.aivideostudio.ui.components.EmptyState
import com.example.aivideostudio.ui.components.GradientButton
import com.example.aivideostudio.ui.components.Hero
import com.example.aivideostudio.ui.components.Hint
import com.example.aivideostudio.ui.components.Panel
import com.example.aivideostudio.ui.components.StudioScaffold
import com.example.aivideostudio.ui.theme.Andromeda

@Composable
fun ProjectListScreen(
    onMenu: () -> Unit,
    onCreateNewProject: () -> Unit,
    onRico: () -> Unit,
    onOpenProject: (String) -> Unit,
    viewModel: ProjectListViewModel = viewModel()
) {
    val projects by viewModel.projects.collectAsState()
    ProjectListContent(projects, onMenu, onCreateNewProject, onRico, onOpenProject, viewModel::deleteProject)
}

@Composable
fun ProjectListContent(
    projects: List<ProjectEntity>,
    onMenu: () -> Unit,
    onCreate: () -> Unit,
    onRico: () -> Unit,
    onOpen: (String) -> Unit,
    onDelete: (ProjectEntity) -> Unit
) {
    var deleting by remember { mutableStateOf<ProjectEntity?>(null) }
    StudioScaffold(
        title = "Meine Projekte",
        onMenu = onMenu,
        bottomBar = {
            if (projects.isNotEmpty()) {
                GradientButton("Neues Projekt", onCreate, Modifier.fillMaxWidth().padding(16.dp), icon = Icons.Filled.Add)
            }
        }
    ) { padding ->
        if (projects.isEmpty()) {
            EmptyState(
                Icons.Filled.MusicNote,
                "Dein erstes Musikvideo",
                "Wähle einen Song, lade deine Figuren hoch und beschreibe die Geschichte.",
                Modifier.padding(padding)
            ) {
                GradientButton("Neues Projekt", onCreate, icon = Icons.Filled.Add)
                TextButton(onClick = onRico) { Text("Oder erst mit Rico reden") }
            }
        } else {
            LazyColumn(
                Modifier.fillMaxSize().padding(padding).padding(horizontal = 16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                item { Hero() }
                item {
                    Panel(Modifier.clickable(onClick = onRico), title = "Mit Rico reden") {
                        Hint("Videos schneiden, Shorts, deine Stimme und Ideen, direkt im Gespräch.")
                    }
                }
                items(projects, key = { it.id }) { project ->
                    Panel(Modifier.clickable { onOpen(project.id) }) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Cover(project.characterReferenceImagePath)
                            Spacer(Modifier.width(14.dp))
                            Column(Modifier.weight(1f)) {
                                Text(
                                    project.name,
                                    style = MaterialTheme.typography.titleMedium,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Hint("${duration(project.songDurationSeconds)} Min, ${project.aspectRatio}, ${project.bpm.toInt()} BPM")
                                Hint(modeName(project.renderMode))
                            }
                            IconButton(onClick = { deleting = project }) {
                                Icon(Icons.Filled.Delete, "Löschen", tint = Andromeda.Muted)
                            }
                        }
                    }
                }
            }
        }
    }
    deleting?.let { project ->
        ConfirmDelete(
            "Projekt",
            "\"${project.name}\" mit Drehbuch wird gelöscht.",
            onConfirm = { onDelete(project); deleting = null },
            onDismiss = { deleting = null }
        )
    }
}

@Composable
private fun Cover(path: String?) {
    val bitmap = remember(path) {
        path?.let { BitmapFactory.decodeFile(it, BitmapFactory.Options().apply { inSampleSize = 8 }) }
    }
    Box(
        Modifier.size(72.dp).clip(MaterialTheme.shapes.small).background(Andromeda.Action),
        contentAlignment = Alignment.Center
    ) {
        if (bitmap != null) {
            Image(bitmap.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        } else {
            Icon(Icons.Filled.MusicNote, null)
        }
    }
}

private fun duration(seconds: Double): String = "%d:%02d".format(seconds.toInt() / 60, seconds.toInt() % 60)

private fun modeName(mode: String): String = when (mode) {
    RenderMode.COMFYUI.name -> "Echtes Video (GPU-Server)"
    RenderMode.AIHORDE.name -> "Bilder (Horde)"
    else -> "Offline"
}
