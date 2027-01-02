package com.example.aivideostudio.storyboard

import java.io.File
import java.util.Locale
import kotlin.math.abs

/** Eine Einstellung innerhalb eines Takes. */
data class Shot(
    val sceneId: String,
    val startSeconds: Double,
    val endSeconds: Double,
    val text: String,
    val sings: Boolean,
    val imagePath: String?,
    /** Wer zu sehen ist; nur gefüllt, wenn die Figuren Namen haben. */
    val people: List<Person> = emptyList(),
    val castKnown: Boolean = false,
    /** Steht nur mit auf demselben Referenzbild, soll aber nicht auftauchen. */
    val others: List<Person> = emptyList()
) {
    /** Plätze auf dem Referenzblatt; null = ganzes Blatt, leer = ohne Bild. */
    val imageParts: List<Int>? get() = if (castKnown) people.mapNotNull { it.image }.distinct().sorted() else null
}

/** Aufeinanderfolgende Einstellungen, die in einem Durchlauf entstehen und deshalb zusammenpassen. */
data class Take(val shots: List<Shot>) {
    val startSeconds: Double get() = shots.first().startSeconds
    val durationSeconds: Double get() = shots.last().endSeconds - startSeconds
}

object Takes {
    /** Eine Szene je Durchlauf: mehrere lässt das Modell ineinanderlaufen, dann sitzen Schnitte und Gesang nicht. */
    private const val MAX_SHOTS = 1
    private val START = Regex("^take-(\\d+)-")

    fun group(shots: List<Shot>, maxSeconds: Double): List<Take> {
        val result = ArrayList<MutableList<Shot>>()
        for (shot in shots) {
            val current = result.lastOrNull()
            val fits = current != null &&
                current.size < MAX_SHOTS &&
                abs(current.last().endSeconds - shot.startSeconds) < 0.05 &&
                shot.endSeconds - current.first().startSeconds <= maxSeconds &&
                current.first().imagePath == shot.imagePath
            if (fits) current!!.add(shot) else result.add(mutableListOf(shot))
        }
        return result.map { Take(it) }
    }

    /** Der Beginn im Lied steckt im Dateinamen, damit jede Szene ihre Stelle im Take findet. */
    fun fileName(take: Take, unique: String): String =
        String.format(Locale.ROOT, "take-%d-%s.mp4", Math.round(take.startSeconds * 1000), unique)

    /** Sekunden, die im Clip vor dieser Szene liegen; 0 bei gewöhnlichen Einzelclips. */
    fun offsetSeconds(path: String, sceneStartSeconds: Double): Double {
        val start = START.find(File(path).name)?.groupValues?.get(1)?.toLongOrNull() ?: return 0.0
        return (sceneStartSeconds - start / 1000.0).coerceAtLeast(0.0)
    }

    /** Fließtext mit ausgeschriebenen Schnitten, so versteht das Modell mehrere Einstellungen. */
    fun prompt(take: Take, cast: String, stage: String, look: String): String = buildString {
        append("A photorealistic live-action music video, filmed with real cameras. ")
        val first = take.shots.first()
        if (first.castKnown) {
            if (first.people.isNotEmpty()) {
                append(if (first.imagePath != null) "The reference sheet shows " else "The people in this video: ")
                append(sentence((first.people + first.others).joinToString("; ") { "${it.name}, ${it.description}" }))
                append("Only ").append(first.people.joinToString(" and ") { it.name }).append(" from this cast may appear. ")
            }
        } else if (cast.isNotBlank()) {
            if (take.shots.first().imagePath != null) append("The reference sheet shows, from left to right: ")
            else append("The people in this video: ")
            append(sentence(cast))
        }
        if (stage.isNotBlank()) append("Every shot takes place at the same location: ").append(sentence(stage))
        if (look.isNotBlank()) append(sentence(look))
        take.shots.forEachIndexed { index, shot ->
            append(if (index == 0) "The video opens with this shot: " else "A hard cut transitions to a new shot: ")
            append(sentence(shot.text))
            append(
                when {
                    shot.sings && shot.castKnown -> shot.people.first().name.let {
                        "Only $it sings: steady frontal close-up of $it, face large and sharp, natural singing with small, " +
                            "relaxed mouth movements in time with the vocals. Everybody else keeps their mouth closed. "
                    }
                    shot.sings -> "The lead singer performs on camera, natural singing with relaxed mouth movements in time with the vocals. "
                    else -> "Nobody sings on camera in this shot, all mouths stay closed. "
                }
            )
        }
        if (take.shots.size > 1) append("Faces, costumes, location and lighting stay the same across every cut.")
    }.trim()

    private fun sentence(text: String): String {
        val clean = text.trim().trimEnd(',', ';')
        return if (clean.isEmpty()) "" else if (clean.last() in ".!?") "$clean " else "$clean. "
    }
}
