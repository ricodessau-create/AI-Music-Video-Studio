package com.example.aivideostudio.rico

import android.Manifest
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.webkit.MimeTypeMap
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Flag
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.aivideostudio.ui.components.GradientButton
import com.example.aivideostudio.ui.components.Hint
import com.example.aivideostudio.ui.components.Panel
import com.example.aivideostudio.ui.components.StudioScaffold
import com.example.aivideostudio.ui.theme.Andromeda
import java.io.File

@Composable
fun RicoScreen(onMenu: () -> Unit, onOpen: (String) -> Unit, viewModel: RicoViewModel = viewModel(LocalContext.current as ComponentActivity)) {
    val context = LocalContext.current
    val view = LocalView.current
    val state by viewModel.state.collectAsState()
    var pendingReading by remember { mutableStateOf<Reading?>(null) }

    LaunchedEffect(Unit) { viewModel.open.collect { onOpen(it) } }
    // Solange Rico arbeitet, soll das Handy nicht einschlafen.
    DisposableEffect(state.busy != null) {
        view.keepScreenOn = state.busy != null
        onDispose { view.keepScreenOn = false }
    }
    DisposableEffect(Unit) { onDispose { viewModel.rest() } }
    // Auch nach Schneiden oder Sprechen, denn dafür musste das Modell Platz machen.
    LaunchedEffect(state.talkReady, state.busy == null, state.project?.id) { if (state.busy == null) viewModel.warm() }

    val videos = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { viewModel.addFiles(it) }
    val song = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { viewModel.setSong(it) }
    val microphone = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        val reading = pendingReading
        if (granted && reading != null) viewModel.record(reading)
        else if (!granted) Toast.makeText(context, "Ohne Mikrofon kann ich deine Stimme nicht aufnehmen.", Toast.LENGTH_LONG).show()
    }

    RicoContent(
        state = state,
        onMenu = onMenu,
        onSend = viewModel::send,
        onStep = viewModel::run,
        onVideos = { videos.launch(arrayOf("video/*", "image/*")) },
        onSong = { song.launch(arrayOf("audio/*")) },
        onClear = viewModel::clearFiles,
        onLoad = viewModel::load,
        onStopLoading = viewModel::stopLoading,
        onStop = viewModel::stop,
        onRecord = { reading ->
            pendingReading = reading
            if (context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) viewModel.record(reading)
            else microphone.launch(Manifest.permission.RECORD_AUDIO)
        },
        onRecordDone = viewModel::finishRecording,
        onDraft = viewModel::createProject,
        onForm = viewModel::openForm,
        onProduce = viewModel::produce,
        onStopProducing = viewModel::stopProducing,
        onScenes = viewModel::openScenes,
        onPlay = { send(context, it, Intent.ACTION_VIEW) },
        onShare = { send(context, it, Intent.ACTION_SEND) },
        onReport = { report(context, state.entries.filterIsInstance<Entry.Say>().lastOrNull { !it.mine }?.text.orEmpty()) }
    )
}

@Composable
fun RicoContent(
    state: RicoState,
    onMenu: () -> Unit,
    onSend: (String) -> Unit,
    onStep: (RicoAction) -> Unit,
    onVideos: () -> Unit,
    onSong: () -> Unit,
    onClear: () -> Unit,
    onLoad: (Pack) -> Unit,
    onStopLoading: () -> Unit,
    onStop: () -> Unit,
    onRecord: (Reading) -> Unit,
    onRecordDone: () -> Unit,
    onDraft: (Entry.Draft) -> Unit,
    onForm: (Entry.Draft) -> Unit,
    onProduce: () -> Unit,
    onStopProducing: () -> Unit,
    onScenes: () -> Unit,
    onPlay: (File) -> Unit,
    onShare: (File) -> Unit,
    onReport: () -> Unit
) {
    var text by rememberSaveable { mutableStateOf("") }
    val list = rememberLazyListState()
    val free = state.busy == null
    val submit = { if (free && text.isNotBlank()) { onSend(text); text = "" } }
    LaunchedEffect(state.entries.size, free) { 
        if (state.entries.isNotEmpty()) {
            list.animateScrollToItem(state.entries.size)
            // Sind Animationen im Handy ausgeschaltet, bleibt das sanfte Rollen auf halbem Weg stehen.
            list.scrollToItem(state.entries.size)
        }
    }

    StudioScaffold(
        title = "Rico",
        onMenu = onMenu,
        actions = { IconButton(onClick = onReport) { Icon(Icons.Filled.Flag, "KI-Inhalt melden", tint = Andromeda.Muted) } },
        bottomBar = {
            Column(
                Modifier.fillMaxWidth().background(Andromeda.Night).navigationBarsPadding().imePadding().padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                if (state.files.isNotEmpty() || state.song != null) Row(verticalAlignment = Alignment.CenterVertically) {
                    Hint(listOfNotNull(if (state.files.isEmpty()) null else if (state.files.size == 1) "1 Aufnahme" else "${state.files.size} Aufnahmen", if (state.song != null) "Lied dabei" else null).joinToString(", "), Modifier.weight(1f))
                    TextButton(onClick = onClear, enabled = free) { Text("Entfernen") }
                }
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(
                        "Video schneiden" to RicoAction(Step.CUT),
                        "Musikvideo" to RicoAction(Step.CUT, mode = CutMode.MUSIC),
                        "Shorts" to RicoAction(Step.CUT, mode = CutMode.SHORTS),
                        "Meine Stimme" to RicoAction(Step.VOICE)
                    ).forEach { (label, action) -> AssistChip(onClick = { onStep(action) }, label = { Text(label) }, enabled = free) }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = onVideos, enabled = free) { Icon(Icons.Filled.Add, "Videos und Bilder hinzufügen") }
                    IconButton(onClick = onSong, enabled = free) { Icon(Icons.Filled.MusicNote, "Lied hinzufügen") }
                    OutlinedTextField(
                        value = text,
                        onValueChange = { text = it },
                        placeholder = { Text("Schreib Rico") },
                        modifier = Modifier.weight(1f),
                        maxLines = 4,
                        shape = RoundedCornerShape(20.dp),
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                        keyboardActions = KeyboardActions(onSend = { submit() })
                    )
                    if (free) IconButton(onClick = submit) { Icon(Icons.AutoMirrored.Filled.Send, "Senden", tint = Andromeda.Cyan) }
                    else IconButton(onClick = onStop) { Icon(Icons.Filled.Stop, "Stopp", tint = Andromeda.Error) }
                }
            }
        }
    ) { padding ->
        LazyColumn(
            Modifier.fillMaxSize().padding(padding).padding(horizontal = 14.dp),
            state = list,
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            items(state.entries) { entry ->
                when (entry) {
                    is Entry.Say -> Bubble(entry)
                    is Entry.Load -> LoadCard(entry, state.loading, onLoad, onStopLoading)
                    is Entry.Result -> ResultCard(entry, onPlay, onShare)
                    is Entry.Record -> RecordCard(entry.reading, state, onRecord, onRecordDone)
                    is Entry.Draft -> Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        GradientButton(if (state.song == null) "Lied hinzufügen" else "Drehbuch anlegen", { if (state.song == null) onSong() else onDraft(entry) }, Modifier.fillMaxWidth(), enabled = free)
                        OutlinedButton(onClick = { onForm(entry) }, enabled = free, modifier = Modifier.fillMaxWidth()) { Text("Mit Figurenbildern anlegen") }
                    }
                    Entry.Project -> state.project?.let { ProjectCard(it, free, onProduce, onStopProducing, onScenes) }
                }
            }
            item {
                if (state.busy != null) Column(Modifier.padding(vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(state.busy, color = Andromeda.Muted)
                    LinearProgressIndicator(Modifier.fillMaxWidth())
                } else Hint("Rico ist ${state.mode}. Er ist eine KI und kann sich irren.", Modifier.padding(vertical = 8.dp))
            }
        }
    }
}

@Composable
private fun Bubble(entry: Entry.Say) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = if (entry.mine) Arrangement.End else Arrangement.Start) {
        Surface(
            Modifier.widthIn(max = 320.dp),
            shape = RoundedCornerShape(18.dp),
            color = if (entry.mine) Andromeda.PanelLight else Andromeda.Panel,
            contentColor = Andromeda.Text,
            border = BorderStroke(1.dp, if (entry.error) Andromeda.Error else if (entry.mine) Andromeda.Violet else Andromeda.Line)
        ) {
            SelectionContainer { Text(entry.text, Modifier.padding(horizontal = 14.dp, vertical = 10.dp)) }
        }
    }
}

@Composable
private fun LoadCard(entry: Entry.Load, loading: Int?, onLoad: (Pack) -> Unit, onStop: () -> Unit) {
    Panel(title = when (entry.pack) { Pack.TALK -> "Rico laden"; Pack.SENSES -> "Augen und Ohren laden"; Pack.VOICE -> "Stimme laden" }) {
        Text(
            if (entry.pack == Pack.SENSES) "Damit sehe ich mir deine Aufnahmen an und höre hinein. Alles bleibt auf deinem Handy. Das sind ${entry.size}, am besten im WLAN."
            else if (entry.pack == Pack.TALK) "Damit wir uns richtig unterhalten können, lade ich mich einmal auf dein Handy. Danach brauche ich dafür weder Internet noch Server. Das sind ${entry.size}, am besten im WLAN."
            else "Um deine Stimme zu prüfen und damit zu sprechen, brauche ich noch ${entry.size}. Am besten im WLAN."
        )
        if (loading == null) GradientButton("Jetzt laden", { onLoad(entry.pack) }, Modifier.fillMaxWidth())
        else {
            LinearProgressIndicator(progress = { loading / 100f }, modifier = Modifier.fillMaxWidth())
            Row(verticalAlignment = Alignment.CenterVertically) {
                Hint("$loading %, läuft auch weiter, wenn du die App schließt.", Modifier.weight(1f))
                TextButton(onClick = onStop) { Text("Anhalten") }
            }
        }
    }
}

@Composable
private fun ProjectCard(project: OpenProject, free: Boolean, onProduce: () -> Unit, onStop: () -> Unit, onScenes: () -> Unit) {
    var all by rememberSaveable(project.id) { mutableStateOf(false) }
    Panel(title = project.name) {
        Hint("${project.done} von ${project.scenes.size} Szenen sind erzeugt.")
        (if (all) project.scenes else project.scenes.take(4)).forEachIndexed { i, scene ->
            Text("${i + 1}. ${scene.prompt}", maxLines = if (all) 6 else 2, overflow = TextOverflow.Ellipsis)
        }
        if (project.scenes.size > 4) TextButton(onClick = { all = !all }) { Text(if (all) "Weniger zeigen" else "Alle ${project.scenes.size} Szenen zeigen") }
        if (project.percent != null) {
            LinearProgressIndicator(progress = { project.percent / 100f }, modifier = Modifier.fillMaxWidth())
            Row(verticalAlignment = Alignment.CenterVertically) {
                Hint("${project.percent} % ${project.step}", Modifier.weight(1f))
                TextButton(onClick = onStop) { Text("Anhalten") }
            }
        } else GradientButton("Video erzeugen", onProduce, Modifier.fillMaxWidth(), enabled = free && project.scenes.isNotEmpty())
        OutlinedButton(onClick = onScenes, modifier = Modifier.fillMaxWidth()) { Text("Szenen bearbeiten") }
    }
}

@Composable
private fun ResultCard(entry: Entry.Result, onPlay: (File) -> Unit, onShare: (File) -> Unit) {
    val file = entry.file
    Panel(title = entry.title ?: file.nameWithoutExtension.removePrefix(VideoCutter.PREFIX).substringBefore('_')) {
        Row {
            GradientButton(if (file.extension == "wav") "Anhören" else "Ansehen", { onPlay(file) }, icon = Icons.Filled.PlayArrow)
            Spacer(Modifier.weight(1f))
            OutlinedButton(onClick = { onShare(file) }) { Text("Teilen") }
        }
    }
}

@Composable
private fun RecordCard(reading: Reading, state: RicoState, onRecord: (Reading) -> Unit, onDone: () -> Unit) {
    Panel(title = "Lies das vor") {
        Text(reading.text)
        Hint("An einem ruhigen Ort, in normalem Tempo. Die Aufnahme bleibt auf deinem Handy.")
        if (state.recording) GradientButton("Fertig", onDone, Modifier.fillMaxWidth(), icon = Icons.Filled.Stop)
        else GradientButton("Aufnahme starten", { onRecord(reading) }, Modifier.fillMaxWidth(), enabled = state.busy == null)
    }
}

private fun send(context: Context, file: File, action: String) {
    val uri = FileProvider.getUriForFile(context, context.packageName + ".fileprovider", file)
    val type = MimeTypeMap.getSingleton().getMimeTypeFromExtension(file.extension.lowercase()) ?: "video/*"
    val intent = Intent(action).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION).apply {
        if (action == Intent.ACTION_SEND) { setType(type); putExtra(Intent.EXTRA_STREAM, uri) } else setDataAndType(uri, type)
    }
    open(context, if (action == Intent.ACTION_SEND) Intent.createChooser(intent, "Teilen") else intent)
}

/** Öffnet nur einen E-Mail-Entwurf, abgeschickt wird er vom Nutzer. */
private fun report(context: Context, answer: String) {
    val body = "Was war daran nicht in Ordnung?\n\n\nAntwort von Rico:\n${answer.take(1200)}"
    open(context, Intent(Intent.ACTION_SENDTO, Uri.parse("mailto:kontakt@ricodessau.de?subject=${Uri.encode("KI-Inhalt melden: Music Video Studio")}&body=${Uri.encode(body)}")))
}

private fun open(context: Context, intent: Intent) {
    try {
        context.startActivity(intent)
    } catch (_: ActivityNotFoundException) {
        Toast.makeText(context, "Keine passende App gefunden.", Toast.LENGTH_LONG).show()
    }
}
