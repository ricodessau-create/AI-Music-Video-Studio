package com.example.aivideostudio.ui.videos

import android.app.Application
import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import android.os.Build
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.aivideostudio.di.ServiceLocator
import com.example.aivideostudio.rico.VideoCutter
import com.example.aivideostudio.ui.components.ConfirmDelete
import com.example.aivideostudio.ui.components.EmptyState
import com.example.aivideostudio.ui.components.GradientButton
import com.example.aivideostudio.ui.components.Hint
import com.example.aivideostudio.ui.components.Panel
import com.example.aivideostudio.ui.components.StudioScaffold
import com.example.aivideostudio.ui.theme.Andromeda
import com.example.aivideostudio.util.VideoExport
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class VideoItem(val file: File, val title: String, val details: String, val thumbnail: Bitmap?)

class VideosViewModel(application: Application) : AndroidViewModel(application) {
    private val repository = ServiceLocator.getProjectRepository(application)
    private val _videos = MutableStateFlow<List<VideoItem>?>(null)
    val videos = _videos.asStateFlow()

    fun refresh() {
        viewModelScope.launch {
            _videos.value = withContext(Dispatchers.IO) { load() }
        }
    }

    fun delete(item: VideoItem) {
        viewModelScope.launch {
            withContext(Dispatchers.IO) { item.file.delete() }
            refresh()
        }
    }

    private suspend fun load(): List<VideoItem> {
        val directory = File(getApplication<Application>().getExternalFilesDir(null), "rendered_videos")
        val files = directory.listFiles { file -> (file.name.startsWith(PREFIX) || file.name.startsWith(VideoCutter.PREFIX)) && file.extension == "mp4" }.orEmpty()
        val date = SimpleDateFormat("dd.MM.yyyy HH:mm", Locale.GERMANY)
        return files.sortedByDescending { it.lastModified() }.map { file ->
            val cut = file.name.startsWith(VideoCutter.PREFIX)
            val project = if (cut) null else repository.getProject(file.nameWithoutExtension.removePrefix(PREFIX))
            val megabytes = (file.length() / 1_000_000).coerceAtLeast(1)
            VideoItem(
                file,
                if (cut) file.nameWithoutExtension.removePrefix(VideoCutter.PREFIX).substringBefore('_') else project?.name ?: "Gelöschtes Projekt",
                "${date.format(Date(file.lastModified()))}, $megabytes MB",
                thumbnail(file)
            )
        }
    }

    private fun thumbnail(file: File): Bitmap? {
        val retriever = MediaMetadataRetriever()
        return try {
            retriever.setDataSource(file.absolutePath)
            retriever.getFrameAtTime(2_000_000L)?.let {
                Bitmap.createScaledBitmap(it, 640, (640f * it.height / it.width).toInt().coerceAtLeast(1), true)
            }
        } catch (_: Exception) {
            null
        } finally {
            retriever.release()
        }
    }

    private companion object {
        const val PREFIX = "ai_music_video_"
    }
}

@Composable
fun VideosScreen(onMenu: () -> Unit, onNewProject: () -> Unit, viewModel: VideosViewModel = viewModel()) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val videos by viewModel.videos.collectAsState()
    var pending by remember { mutableStateOf<File?>(null) }
    LaunchedEffect(Unit) { viewModel.refresh() }

    fun toast(ok: Boolean) {
        Toast.makeText(
            context,
            if (ok) "Video gespeichert." else "Speichern fehlgeschlagen.",
            Toast.LENGTH_LONG
        ).show()
    }

    val saveAs = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("video/mp4")) { uri ->
        val file = pending
        if (uri != null && file != null) {
            scope.launch { toast(withContext(Dispatchers.IO) { VideoExport.copyTo(context, file, uri) }) }
        }
    }

    VideosContent(
        videos = videos,
        onMenu = onMenu,
        onNewProject = onNewProject,
        onPlay = { VideoExport.play(context, it.file) },
        onSave = { item ->
            val name = VideoExport.fileName(item.title)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                scope.launch { toast(withContext(Dispatchers.IO) { VideoExport.saveToGallery(context, item.file, name) }) }
            } else {
                pending = item.file
                saveAs.launch(name)
            }
        },
        onShare = { VideoExport.share(context, it.file) },
        onDelete = viewModel::delete
    )
}

@Composable
fun VideosContent(
    videos: List<VideoItem>?,
    onMenu: () -> Unit,
    onNewProject: () -> Unit,
    onPlay: (VideoItem) -> Unit,
    onSave: (VideoItem) -> Unit,
    onShare: (VideoItem) -> Unit,
    onDelete: (VideoItem) -> Unit
) {
    var deleting by remember { mutableStateOf<VideoItem?>(null) }
    StudioScaffold(title = "Meine Videos", onMenu = onMenu) { padding ->
        if (videos == null) {
            Hint("Videos werden geladen ...", Modifier.padding(padding).padding(16.dp))
        } else if (videos.isEmpty()) {
            EmptyState(
                Icons.Filled.Movie,
                "Noch kein fertiges Video",
                "Sobald ein Video fertig gerendert ist, kannst du es hier abspielen, speichern und teilen.",
                Modifier.padding(padding)
            ) { GradientButton("Neues Projekt", onNewProject) }
        } else {
            LazyColumn(
                Modifier.fillMaxSize().padding(padding).padding(horizontal = 16.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                items(videos, key = { it.file.name }) { video ->
                    Panel {
                        Box(
                            Modifier.fillMaxWidth().aspectRatio(16f / 9f).clip(MaterialTheme.shapes.small)
                                .background(Color.Black).clickable { onPlay(video) },
                            contentAlignment = Alignment.Center
                        ) {
                            video.thumbnail?.let {
                                Image(it.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.Fit)
                            }
                            Icon(Icons.Filled.PlayArrow, "Abspielen", tint = Color.White, modifier = Modifier.size(56.dp))
                        }
                        Text(video.title, style = MaterialTheme.typography.titleMedium)
                        Hint(video.details)
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            GradientButton("Herunterladen", { onSave(video) }, icon = Icons.Filled.Download)
                            Spacer(Modifier.weight(1f))
                            IconButton(onClick = { onShare(video) }) { Icon(Icons.Filled.Share, "Teilen") }
                            IconButton(onClick = { deleting = video }) {
                                Icon(Icons.Filled.Delete, "Löschen", tint = Andromeda.Muted)
                            }
                        }
                    }
                }
            }
        }
    }
    deleting?.let { video ->
        ConfirmDelete(
            "Video",
            "\"${video.title}\" wird aus der App entfernt. Gespeicherte Kopien in der Galerie bleiben erhalten.",
            onConfirm = { onDelete(video); deleting = null },
            onDismiss = { deleting = null }
        )
    }
}
