package com.example.aivideostudio.horde

import com.example.aivideostudio.storyboard.StoryScript

/**
 * Macht aus einer langen Videobeschreibung kurze Bildprompts je Szene.
 * Bildmodelle beachten nur wenig Text, deshalb bekommt jede Szene nur den
 * passenden Absatz, die Hauptfigur und den Stil.
 */
class ScenePromptBuilder(
    private val description: String,
    private val globalStyle: String,
    private val negativePrompt: String
) {

    data class SceneInput(val label: String, val prompt: String)

    private val paragraphs: List<String> = description
        .split(Regex("\\r?\\n"))
        .map { it.trim() }
        .filter { it.isNotEmpty() }

    private val character: String = listOfNotNull(
        paragraphs.firstOrNull { it.containsAny("protagonist", "main character", "hauptfigur") }
            ?.let { sentences(it, 2, 240) },
        paragraphs.firstOrNull { it.containsAny("accompanies", "companion", "begleitet") }
            ?.let { sentences(it, 1, 100) }
    ).joinToString(" ")

    private val style: String = listOfNotNull(
        "photorealistic cinematic film still",
        clip(globalStyle, 150).ifBlank { null },
        paragraphs.firstOrNull { it.containsAny("color palette", "farbpalette") }?.let { clip(it, 140) }
    ).joinToString(", ")

    /** Figur und Stil aus der Beschreibung, gültig für alle Szenen. */
    val look: String = listOf(character, style).filter { it.isNotBlank() }.joinToString(" ")

    /** Ein Prompt je Szene; gleiche Prompts bedeuten: dasselbe Bild wird wiederverwendet. */
    fun build(scenes: List<SceneInput>, maxImages: Int = 14): List<String> {
        if (scenes.isEmpty()) return emptyList()

        val actions = actions(scenes)

        val seen = HashMap<String, Int>()
        val withShots = actions.map { action ->
            val count = seen[action] ?: 0
            seen[action] = count + 1
            compose(action, SHOTS[count % SHOTS.size])
        }
        if (withShots.distinct().size <= maxImages) return withShots

        val plain = actions.map { compose(it, SHOTS[0]) }
        val distinct = plain.distinct()
        if (distinct.size <= maxImages) return plain

        return plain.map { distinct[distinct.indexOf(it) * maxImages / distinct.size * distinct.size / maxImages] }
    }

    /** Der zur Szene gehörende Teil der Beschreibung, ohne Figur und Stil. */
    fun actions(scenes: List<SceneInput>): List<String> {
        val story = StoryScript.assign(description, scenes.size)
        return scenes.mapIndexed { index, scene ->
            if (scene.prompt.isNotBlank() && !scene.prompt.contains(AUTO_PROMPT_MARKER)) {
                // Szenentext aus dem Drehbuch oder vom Nutzer
                clip(scene.prompt, 400)
            } else {
                clip(story[index], 400)
            }
        }
    }

    /** Prompts für Videomodelle: je Szene Handlung, Figur, Stil und Bewegung. */
    fun videoPrompts(scenes: List<SceneInput>): List<String> =
        actions(scenes).mapIndexed { index, action ->
            val ownCamera = OWN_CAMERA.containsMatchIn(action)
            listOf(
                if (ownCamera) "" else VIDEO_SHOTS[index % VIDEO_SHOTS.size],
                action, character, style, "natural motion", "the picture fills the entire frame, whole head visible"
            )
                .filter { it.isNotBlank() }
                .joinToString(", ")
        }

    private fun compose(action: String, shot: String): String {
        val positive = listOf(shot, action, character, style)
            .filter { it.isNotBlank() }
            .joinToString(", ")
        val negative = listOf(negativePrompt.trim(), "cartoon, painting, modern objects, futuristic")
            .filter { it.isNotBlank() }
            .joinToString(", ")
        return "$positive ### $negative"
    }

    private fun sentences(text: String, count: Int, maxLength: Int): String =
        clip(text.split(Regex("(?<=[.!?])\\s+")).take(count).joinToString(" "), maxLength)

    private fun clip(text: String, maxLength: Int): String {
        val clean = text.replace("###", " ").trim()
        if (clean.length <= maxLength) return clean
        val cut = clean.take(maxLength)
        val sentenceEnd = cut.lastIndexOf('.')
        return if (sentenceEnd > maxLength / 2) cut.take(sentenceEnd + 1) else cut.substringBeforeLast(' ')
    }

    private fun String.containsAny(vararg words: String): Boolean =
        words.any { contains(it, ignoreCase = true) }

    companion object {
        private const val AUTO_PROMPT_MARKER = "Musikvideo-Szene "
        private val OWN_CAMERA = Regex("close-up|\\bshot\\b|camera|kamera|nahaufnahme", RegexOption.IGNORE_CASE)
        private val VIDEO_SHOTS = listOf(
            "wide establishing shot",
            "close-up of the face",
            "tracking shot from the side",
            "low angle shot",
            "over-the-shoulder view from behind",
            "aerial view from above",
            "close-up detail of hands and equipment",
            "medium shot with slow camera orbit"
        )
        private val SHOTS = listOf("epic wide shot", "intense close-up", "low angle medium shot")
    }
}
