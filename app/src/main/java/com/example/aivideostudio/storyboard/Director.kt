package com.example.aivideostudio.storyboard

/** Baut die Anweisung an das Sprachmodell und liest dessen Einstellungen. */
object Director {

    private val VARIANTS = listOf(
        "Wide establishing shot", "Intense close-up", "Low angle shot",
        "Tracking shot from the side", "Aerial view", "Slow camera orbit"
    )

    fun instruction(idea: String, section: LyricSection, count: Int, previous: List<String>, world: SceneWorld = SceneWorld("", "")): String = buildString {
        append("You are the director of a live action music video.\n")
        append("Overall idea:\n").append(idea.take(2000)).append("\n\n")
        if (world.cast.isNotBlank()) append("Cast, always refer to them by these descriptions:\n").append(world.cast.take(600)).append("\n\n")
        if (world.stage.isNotBlank()) {
            append("Every shot takes place at this one location:\n").append(world.stage.take(600)).append('\n')
            append("Vary framing, camera movement and action, never the location.\n\n")
        }
        append("Song part: ").append(section.name).append('\n')
        if (section.lines.isEmpty()) {
            append("This part is instrumental.\n")
        } else {
            append("Lyrics of this part:\n").append(section.lines.joinToString("\n")).append('\n')
        }
        if (previous.isNotEmpty()) {
            append("\nShots already used, do not repeat them:\n")
            append(previous.takeLast(8).joinToString("\n")).append('\n')
        }
        append("\nWrite exactly ").append(count).append(" different camera shots in English that show what these lyrics mean, in order.\n")
        append("Each shot is one single line of 15 to 30 words: camera angle, who, clear visible action, place.\n")
        if (section.isChorus || world.stage.isNotBlank() && section.lines.isNotEmpty()) append("In every second shot a singer sings, seen close and by name. Use only the singer that the overall idea names for this part.\n")
        append("Only people described as singers ever sing. Musicians only play their instruments. Always write names, never 'the singer' or 'he'.\n")
        append("Answer only with the lines. No numbers, no titles, no quotes.")
    }

    /** Immer genau [count] Zeilen; fehlende werden aus vorhandenen mit anderer Kamera ergänzt. */
    fun parse(answer: String, count: Int): List<String> {
        val lines = answer.split('\n')
            .map { it.trim().replace(Regex("^([-*•]|\\d+[.):])\\s*"), "").trim('"', '*', ' ') }
            .filter { it.length >= 30 && !it.endsWith(":") }
        require(lines.isNotEmpty()) { "Der Regisseur hat keine Einstellungen geliefert." }
        return List(count) { i ->
            if (i < lines.size) lines[i]
            else VARIANTS[i % VARIANTS.size] + " of the same moment: " + lines[i % lines.size]
        }
    }
}
