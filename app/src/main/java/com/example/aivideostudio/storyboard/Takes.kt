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
    val imagePath: String?
)

/** Aufeinanderfolgende Einstellungen, die in einem Durchlauf entstehen und deshalb zusammenpassen. */
data class Take(val shots: List<Shot>) {
    val startSeconds: Double get() = shots.first().startSeconds
    val durationSeconds: Double get() = shots.last().endSeconds - startSeconds
}

object Takes {
    /** Laut Anleitung des Modells sind zwei bis vier Einstellungen je Durchlauf am besten. */
    private const val MAX_SHOTS = 4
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
        if (cast.isNotBlank()) {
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
                if (shot.sings) "The lead singer performs on camera, lips and jaw moving exactly in time with the vocals of the song. "
                else "Nobody sings on camera in this shot. "
            )
        }
        if (take.shots.size > 1) append("Faces, costumes, location and lighting stay the same across every cut.")
    }.trim()

    private fun sentence(text: String): String {
        val clean = text.trim().trimEnd(',', ';')
        return if (clean.isEmpty()) "" else if (clean.last() in ".!?") "$clean " else "$clean. "
    }
}
