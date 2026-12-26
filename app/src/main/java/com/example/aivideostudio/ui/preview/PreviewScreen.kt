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
import android.content.Intent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import androidx.lifecycle.viewmodel.compose.viewModel
import java.io.File

@Composable
fun PreviewScreen(projectId: String, onBack: () -> Unit, viewModel: PreviewViewModel = viewModel()) {
    val context = LocalContext.current
    val uiState by viewModel.uiState.collectAsState()

    val latestScene by remember(projectId) { viewModel.latestScene(projectId) }
        .collectAsState(initial = null)

    LaunchedEffect(projectId) {
        viewModel.startRender(projectId)
    }

    Scaffold(topBar = { TopAppBar(title = { Text("Rendering & Vorschau") }) }) { paddingValues ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(paddingValues)
                .padding(16.dp)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(16.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            when (val currentState = uiState) {
                is PreviewUiState.Idle -> {
                    Text("Bereite Rendern vor...")
                }
                is PreviewUiState.Rendering -> {
                    Text(currentState.sceneLabel)
                    LinearProgressIndicator(
                        progress = { currentState.percent / 100f },
                        modifier = Modifier.padding(top = 8.dp)
                    )
                    Text("${currentState.percent}%")
                    Text("Das Rendern läuft im Hintergrund weiter, auch wenn du die App minimierst.")
                    latestScene?.let { ScenePreview(it) }
                }
                is PreviewUiState.Failed -> {
                    Text(text = currentState.message)
                    Button(onClick = { viewModel.retryRender(projectId) }) {
                        Text("Erneut versuchen")
                    }
                }
                is PreviewUiState.Completed -> {
                    Text("Video fertig gestellt.")
                    Button(onClick = {
                        val file = File(currentState.outputPath)
                        val uri = FileProvider.getUriForFile(context, context.packageName + ".fileprovider", file)
                        val intent = Intent(Intent.ACTION_VIEW)
                        intent.setDataAndType(uri, "video/mp4")
                        intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                        context.startActivity(intent)
                    }) {
                        Text("Video abspielen")
                    }
                    Button(onClick = {
                        val file = File(currentState.outputPath)
                        val uri = FileProvider.getUriForFile(context, context.packageName + ".fileprovider", file)
                        val shareIntent = Intent(Intent.ACTION_SEND)
                        shareIntent.type = "video/mp4"
                        shareIntent.putExtra(Intent.EXTRA_STREAM, uri)
                        shareIntent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                        context.startActivity(Intent.createChooser(shareIntent, "Video teilen"))
                    }) {
                        Text("Video teilen")
                    }
                }
            }

            Button(onClick = onBack) {
                Text("Zurück zum Storyboard")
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
