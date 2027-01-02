package com.example.aivideostudio.ui.help

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.example.aivideostudio.ui.components.Panel
import com.example.aivideostudio.ui.components.StudioScaffold

private val STEPS = listOf(
    "Mit Rico reden" to "Rico läuft nach dem einmaligen Laden ohne Internet auf deinem Handy. Er schneidet deine Aufnahmen nach Wunsch, baut Musikvideos im Takt und Shorts und spricht mit deiner Stimme. Er schreibt auch dein Drehbuch, ändert einzelne Szenen und lässt das Video erzeugen. Neue Videos erzeugt weiterhin der GPU-Server.",
    "1. Server eintragen" to "Unter „Server & Zugang“ Adresse und Token deines GPU-Servers eingeben und die Verbindung testen.",
    "2. Projekt anlegen" to "Song, bis zu vier Figurenbilder und die Beschreibung wählen. Jeder Absatz erzählt den nächsten Teil der Handlung.",
    "3. Figuren und Ort" to "Beschreibe im Drehbuch, wer auf den Bildern zu sehen ist und wo alles spielt. Lass danach mit dem Liedtext das Drehbuch schreiben.",
    "4. Drehbuch prüfen" to "Jede Szene hat ihren eigenen Text. Ändere ihn, bevor du generierst.",
    "5. Erst testen" to "Erzeuge zwei Szenen mit „Szene erzeugen“, sieh sie dir an und miss die Zeit. Der Qualitätsmodus ist langsam.",
    "6. Video erstellen" to "LTX-2.5 dreht mehrere Szenen am Stück, deshalb passen sie am besten zusammen, wenn du das ganze Video erstellst. Fertige Szenen werden wiederverwendet. Das Ergebnis findest du unter „Meine Videos“."
)

@Composable
fun HelpScreen(onMenu: () -> Unit) {
    StudioScaffold(title = "So geht's", onMenu = onMenu) { padding ->
        Column(
            Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            STEPS.forEach { (title, text) -> Panel(title = title) { Text(text) } }
        }
    }
}
