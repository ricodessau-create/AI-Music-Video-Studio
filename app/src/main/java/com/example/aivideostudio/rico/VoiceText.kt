package com.example.aivideostudio.rico

import java.text.Normalizer
import kotlin.random.Random

data class Reading(val text: String, val words: List<String>)

/** Vorlesetext und Prüfung, dass wirklich die Person selbst gerade eben gesprochen hat. */
object VoiceText {
    const val CONSENT = "Ich bin selbst die Person, die hier spricht, und erlaube, meine Stimme nachzubilden."
    const val TRANSCRIBE = "Write down the words spoken in this recording, in their language. Answer only with the words. If there are none, answer with a single dash."

    private val WORDS = listOf("Apfel", "Brücke", "Kerze", "Wolke", "Garten", "Fenster", "Löffel", "Sommer", "Berg", "Schlüssel", "Fluss", "Lampe", "Vogel", "Koffer", "Stern")
    private val STORIES = listOf(
        "Heute erzähle ich eine kurze Geschichte: Am Morgen zog dichter Nebel über die Felder, doch schon bald schien die Sonne warm und hell.",
        "Manchmal frage ich mich, wohin die Wege führen. Vielleicht zum Meer, vielleicht in die Berge, aber sicher immer ein Stück weiter."
    )

    /** Zufällige Wörter stellen sicher, dass die Aufnahme für genau diesen Text entstanden ist. */
    fun reading(random: Random = Random.Default): Reading {
        val words = WORDS.shuffled(random).take(3)
        return Reading("$CONSENT Meine drei Wörter sind ${words.joinToString(", ")}. ${STORIES.random(random)}", words)
    }

    /** Hörfehler sind eingerechnet. */
    fun matches(heard: String, reading: Reading): Boolean {
        val said = split(heard).toSet()
        val wanted = split(reading.text)
        return wanted.count { it in said } >= wanted.size * 0.6 && reading.words.count { it.lowercase() in said } >= 2
    }

    private fun split(text: String) =
        Regex("[\\p{L}\\p{N}]+").findAll(Normalizer.normalize(text.lowercase(), Normalizer.Form.NFC)).map { it.value }.toList()
}
