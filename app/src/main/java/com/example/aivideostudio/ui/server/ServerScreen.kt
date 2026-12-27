package com.example.aivideostudio.ui.server

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Link
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.example.aivideostudio.ui.components.Hint
import com.example.aivideostudio.ui.components.Panel
import com.example.aivideostudio.ui.components.StudioScaffold

@Composable
fun ServerScreen(onMenu: () -> Unit) {
    val context = LocalContext.current
    StudioScaffold(title = "Server & Zugang", onMenu = onMenu) { padding ->
        Column(
            Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Panel(title = "GPU-Server (ComfyUI)") {
                ServerFields(context)
            }
            Hint(
                "Diese Angaben werden bei neuen Projekten vorausgefüllt. " +
                    "Stoppe den gemieteten Server, wenn du ihn nicht brauchst, sonst läuft die Abrechnung weiter.",
                Modifier.fillMaxWidth()
            )
        }
    }
}
