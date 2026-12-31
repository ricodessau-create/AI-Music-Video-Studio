package com.example.aivideostudio.ui.preview

import com.example.aivideostudio.data.SceneEntity
import com.example.aivideostudio.data.GeneratedMediaType
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.runtime.remember
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.Image
import android.widget.VideoView
import android.graphics.BitmapFactory
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import java.io.File
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import com.example.aivideostudio.ui.components.GradientButton
import com.example.aivideostudio.ui.components.Hint
import com.example.aivideostudio.ui.components.Panel
import com.example.aivideostudio.ui.components.StudioScaffold
import com.example.aivideostudio.ui.theme.Andromeda
import com.example.aivideostudio.util.VideoExport

@Composable
fun PreviewScreen(projectId: String, onBack: () -> Unit, onOpenVideos: () -> Unit, viewModel: PreviewViewModel = viewModel()) {
    val context = LocalContext.current
    val uiState by viewModel.uiState.collectAsState()

    val latestScene by remember(projectId) { viewModel.latestScene(projectId) }
        .collectAsState(initial = null)

    LaunchedEffect(projectId) {
        viewModel.startRender(projectId)
    }

    PreviewContent(
        uiState = uiState,
        latestScene = latestScene,
        onBack = onBack,
        onRetry = { viewModel.retryRender(projectId) },
        onStop = { viewModel.stopRender(projectId) },
        onPlay = { VideoExport.play(context, File(it)) },
        onShare = { VideoExport.share(context, File(it)) },
        onOpenVideos = onOpenVideos
    )
}

@Composable
fun PreviewContent(
    uiState: PreviewUiState,
    latestScene: SceneEntity?,
    onBack: () -> Unit,
    onRetry: () -> Unit,
    onStop: () -> Unit,
    onPlay: (String) -> Unit,
    onShare: (String) -> Unit,
    onOpenVideos: () -> Unit
) {
    StudioScaffold(title = "Video erstellen", onBack = onBack) { paddingValues ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(paddingValues)
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            when (uiState) {
                is PreviewUiState.Idle -> Hint("Wird vorbereitet ...")
                is PreviewUiState.Rendering -> {
                    Panel {
                        Text("${uiState.percent} %", style = MaterialTheme.typography.displayMedium)
                        LinearProgressIndicator(
                            progress = { uiState.percent / 100f },
                            modifier = Modifier.fillMaxWidth()
                        )
                        Text(uiState.sceneLabel)
                        Hint("Das läuft im Hintergrund weiter, auch wenn du die App minimierst.")
                        OutlinedButton(onClick = onStop, modifier = Modifier.fillMaxWidth()) { Text("Anhalten") }
                    }
                    latestScene?.let { Panel { ScenePreview(it) } }
                }
                is PreviewUiState.Stopped -> Panel(title = "Angehalten") {
                    Text("Fertige Szenen bleiben erhalten. Dein GPU-Server läuft weiter und kostet Geld, bis du ihn beim Anbieter stoppst.")
                    GradientButton("Weitermachen", onRetry, Modifier.fillMaxWidth())
                }
                is PreviewUiState.Failed -> Panel(title = "Das hat nicht geklappt") {
                    Text(uiState.message, color = Andromeda.Error)
                    GradientButton("Erneut versuchen", onRetry, Modifier.fillMaxWidth())
                }
                is PreviewUiState.Completed -> Panel(title = "Dein Video ist fertig") {
                    GradientButton("Abspielen", { onPlay(uiState.outputPath) }, Modifier.fillMaxWidth(), icon = Icons.Filled.PlayArrow)
                    GradientButton("Zu meinen Videos", onOpenVideos, Modifier.fillMaxWidth(), icon = Icons.Filled.Download)
                    OutlinedButton(onClick = { onShare(uiState.outputPath) }, modifier = Modifier.fillMaxWidth()) {
                        Text("Teilen")
                    }
                }
            }
        }
    }
}

@Composable
private fun ScenePreview(scene: SceneEntity) {
    val path = scene.generatedMediaPath ?: return
    Text("Zuletzt fertig: Szene ${scene.orderIndex + 1} (${scene.label})")
    val size = Modifier.fillMaxWidth().aspectRatio(16f / 9f)
    if (scene.generatedMediaType == GeneratedMediaType.VIDEO.name) {
        AndroidView(
            modifier = size,
            factory = { context ->
                VideoView(context).apply {
                    setOnPreparedListener { player ->
                        player.isLooping = true
                        player.setVolume(0f, 0f)
                        start()
                    }
                    // Fehler still hinnehmen, die Vorschau ist nur eine Zugabe.
                    setOnErrorListener { _, _, _ -> true }
                }
            },
            update = { view ->
                if (view.tag != path) {
                    view.tag = path
                    view.setVideoPath(path)
                }
            }
        )
    } else {
        val bitmap = remember(path) {
            BitmapFactory.decodeFile(path, BitmapFactory.Options().apply { inSampleSize = 2 })
        }
        bitmap?.let { Image(it.asImageBitmap(), contentDescription = "Szenenbild", modifier = size) }
    }
}
