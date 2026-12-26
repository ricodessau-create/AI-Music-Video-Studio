package com.example.aivideostudio.horde

/**
 * Macht aus einer langen Videobeschreibung kurze Bildprompts je Szene.
 * Bildmodelle beachten nur wenig Text, deshalb bekommt jede Szene nur den
 * passenden Absatz, die Hauptfigur und den Stil.
 */
class ScenePromptBuilder(
    visualPrompt: String,
    private val globalStyle: String,
    private val negativePrompt: String
) {

    data class SceneInput(val label: String, val prompt: String)

    private val paragraphs: List<String> = visualPrompt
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
        val runsPerLabel = HashMap<String, Int>()
        var previousLabel: String? = null
        val occurrences = scenes.map { scene ->
            if (scene.label != previousLabel) {
                runsPerLabel[scene.label] = (runsPerLabel[scene.label] ?: 0) + 1
                previousLabel = scene.label
            }
            (runsPerLabel[scene.label] ?: 1) - 1
        }

        return scenes.mapIndexed { index, scene ->
            if (scene.prompt.isNotBlank() && !scene.prompt.contains(AUTO_PROMPT_MARKER)) {
                // Vom Nutzer selbst geschriebener Szenen-Prompt
                clip(scene.prompt, 400)
            } else {
                sectionText(scene.label, occurrences[index], runsPerLabel[scene.label] ?: 1)
            }
        }
    }

    /** Prompts für Videomodelle: je Szene Handlung, Figur, Stil und Bewegung. */
    fun videoPrompts(scenes: List<SceneInput>): List<String> =
        actions(scenes).mapIndexed { index, action ->
            listOf(action, character, style, CAMERA_MOVES[index % CAMERA_MOVES.size], "natural motion")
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

    private fun sectionText(label: String, occurrence: Int, runs: Int): String {
        val matches = when (label) {
            "Intro" -> paragraphs.filter { it.containsAny("video begins", "intro", "opening", "beginnt") }
            "Verse" -> paragraphs.filter { it.containsAny("verse", "strophe") }
            "Pre-Chorus" -> paragraphs.filter { it.containsAny("pre-chorus", "pre-refrain") }
            "Chorus" -> paragraphs.filter {
                it.containsAny("chorus", "refrain") && !it.containsAny("pre-chorus", "pre-refrain")
            }
            "Breakdown" -> paragraphs.filter { it.containsAny("bridge", "breakdown") }
            "Outro" -> paragraphs.filter { it.containsAny("outro") }
            else -> emptyList()
        }
        val chosen = when {
            matches.isEmpty() -> paragraphs.take(2).joinToString(" ")
            label == "Chorus" && runs > 1 && occurrence == runs - 1 -> matches.last()
            else -> matches[occurrence.coerceAtMost(matches.lastIndex)]
        }
        return clip(chosen, 320)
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
        private val CAMERA_MOVES = listOf("slow camera push in", "sweeping camera pan", "low angle tracking shot")
        private val SHOTS = listOf("epic wide shot", "intense close-up", "low angle medium shot")
    }
}
