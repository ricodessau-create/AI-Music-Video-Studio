package com.example.aivideostudio.storyboard

/** Zerlegt die Beschreibung in Handlungsschritte und verteilt sie in Textreihenfolge auf die Szenen. */
object StoryScript {

    private val META = Regex(
        "protagonist|main character|hauptfigur|accompanies|companion|begleitet|takes place|spielt in|" +
            "color palette|farbpalette|visual style|negative|aspect ratio|cinematography|" +
            "^(no |avoid|do not|important|create |erstelle|style:|stil:|keine? )",
        RegexOption.IGNORE_CASE
    )
    private val SENTENCE_NOISE = Regex("^(no |avoid|do not|keine? )|photorealis|fotorealis", RegexOption.IGNORE_CASE)
    private const val SHORT = 40

    fun beats(description: String): List<String> {
        val paragraphs = description.split(Regex("\\r?\\n"))
            .map { it.replace("###", " ").trim() }
            .filter { it.length >= 20 && !it.endsWith(":") }
        val story = paragraphs.filterNot { META.containsMatchIn(it) }.ifEmpty { paragraphs }
        return story.flatMap { paragraph ->
            val sentences = paragraph.split(Regex("(?<=[.!?])\\s+"))
                .filterNot { SENTENCE_NOISE.containsMatchIn(it) }
            val merged = ArrayList<String>()
            for (sentence in sentences) {
                if (merged.isNotEmpty() && merged.last().length < SHORT) {
                    merged[merged.lastIndex] = merged.last() + " " + sentence
                } else {
                    merged.add(sentence)
                }
            }
            merged
        }.filter { it.isNotBlank() }
    }

    fun assign(description: String, sceneCount: Int): List<String> {
        val beats = beats(description).ifEmpty { listOf(description.trim()) }
        return List(sceneCount) { index ->
            val from = index * beats.size / sceneCount
            val to = maxOf(from + 1, (index + 1) * beats.size / sceneCount)
            beats.subList(from, to).joinToString(" ")
        }
    }
}
