package com.example.aivideostudio.ui.editor

import android.content.Context
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Switch
import androidx.compose.ui.Alignment
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.workDataOf
import com.example.aivideostudio.render.DirectorWorker
import com.example.aivideostudio.storyboard.SceneWorld
import com.example.aivideostudio.ui.components.Hint
import com.example.aivideostudio.ui.components.Panel
import com.example.aivideostudio.ui.theme.Andromeda

/** Liedtext einfügen, den Rest übernimmt die Regie auf dem GPU-Server. */
@Composable
fun DirectorPanel(projectId: String, blocked: Boolean) {
    val context = LocalContext.current
    val manager = remember { WorkManager.getInstance(context) }
    val infos by remember(projectId) {
        manager.getWorkInfosForUniqueWorkFlow(DirectorWorker.workName(projectId))
    }.collectAsState(initial = emptyList())
    val info = infos.firstOrNull()
    val running = info != null && !info.state.isFinished
    val prefs = remember { context.getSharedPreferences("director", Context.MODE_PRIVATE) }
    var open by remember { mutableStateOf(false) }
    var lipSync by remember(projectId) { mutableStateOf(prefs.getBoolean("lipsync_$projectId", true)) }
    var lyrics by remember(projectId) { mutableStateOf(prefs.getString(projectId, "").orEmpty()) }

    var world by remember(projectId) { mutableStateOf(SceneWorld.load(context, projectId)) }
    fun change(value: SceneWorld) {
        world = value
        value.save(context, projectId)
    }

    Panel(title = "Figuren und Ort") {
        OutlinedTextField(
            value = world.cast,
            onValueChange = { change(world.copy(cast = it)) },
            label = { Text("Wer ist zu sehen?") },
            placeholder = { Text("Anna: singer, red hair, fur coat\nBen: drummer, black beard") },
            enabled = !running,
            minLines = 2,
            modifier = Modifier.fillMaxWidth()
        )
        OutlinedTextField(
            value = world.stage,
            onValueChange = { change(world.copy(stage = it)) },
            label = { Text("Ein Ort für alle Szenen (optional)") },
            placeholder = { Text("Dunkle Bühne, blaues Licht von hinten, Nebel, Holzboden") },
            enabled = !running,
            minLines = 2,
            modifier = Modifier.fillMaxWidth()
        )
        Hint("Eine Zeile je Bild, von links nach rechts, mit „Name: Beschreibung“. Zwei Personen auf einem Bild kommen in dieselbe Zeile. Nur wer als „singer“ beschrieben ist, singt. Mit Ort wird es ein Auftritt, ohne Ort eine Geschichte.")
    }

    Panel(title = "Regie") {
        if (running) {
            LinearProgressIndicator(Modifier.fillMaxWidth())
            Text(info?.progress?.getString(DirectorWorker.KEY_STATUS) ?: "Wird gestartet")
        } else {
            Hint("Die App hört dein Lied und schreibt zu jeder Szene eine eigene Einstellung.")
            OutlinedButton(onClick = { open = true }, enabled = !blocked, modifier = Modifier.fillMaxWidth()) {
                Text("Liedtext einfügen")
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Lippensync in Gesangsszenen", Modifier.weight(1f))
            Switch(
                checked = lipSync,
                enabled = !blocked,
                onCheckedChange = {
                    lipSync = it
                    prefs.edit().putBoolean("lipsync_$projectId", it).apply()
                }
            )
        }
        if (info?.state == WorkInfo.State.FAILED) {
            SelectionContainer {
                Text(info.outputData.getString(DirectorWorker.KEY_ERROR).orEmpty(), color = Andromeda.Error)
            }
        }
        if (info?.state == WorkInfo.State.SUCCEEDED) Hint("Drehbuch wurde neu geschrieben.")
    }

    if (open) {
        AlertDialog(
            onDismissRequest = { open = false },
            title = { Text("Liedtext") },
            text = {
                OutlinedTextField(
                    value = lyrics,
                    onValueChange = { lyrics = it },
                    placeholder = { Text("[Strophe 1]\n…\n[Refrain]\n…") },
                    modifier = Modifier.fillMaxWidth().heightIn(min = 200.dp, max = 360.dp)
                )
            },
            confirmButton = {
                TextButton(
                    enabled = lyrics.isNotBlank(),
                    onClick = {
                        open = false
                        prefs.edit().putString(projectId, lyrics).apply()
                        manager.enqueueUniqueWork(
                            DirectorWorker.workName(projectId),
                            ExistingWorkPolicy.KEEP,
                            OneTimeWorkRequestBuilder<DirectorWorker>()
                                .setInputData(
                                    workDataOf(
                                        DirectorWorker.KEY_PROJECT_ID to projectId,
                                        DirectorWorker.KEY_LYRICS to lyrics
                                    )
                                )
                                .build()
                        )
                    }
                ) { Text("Drehbuch neu schreiben") }
            },
            dismissButton = { TextButton(onClick = { open = false }) { Text("Abbrechen") } }
        )
    }
}
