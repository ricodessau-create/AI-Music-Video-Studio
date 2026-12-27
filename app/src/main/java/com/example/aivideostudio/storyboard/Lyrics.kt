package com.example.aivideostudio.storyboard

/** Liedtext mit Abschnitten wie [Refrain]. */
data class LyricSection(val name: String, val lines: List<String>) {
    val isChorus: Boolean get() = name.contains("refrain", true) || name.contains("chorus", true) && !name.contains("pre", true)
}

object Lyrics {
    private val HEADER = Regex("^\\[(.+)]$")

    fun parse(text: String): List<LyricSection> {
        val result = ArrayList<Pair<String, MutableList<String>>>()
        for (line in text.split('\n').map { it.trim() }.filter { it.isNotEmpty() }) {
            val header = HEADER.find(line)
            if (header != null) {
                result.add(header.groupValues[1].trim() to mutableListOf())
            } else {
                if (result.isEmpty()) result.add("Lied" to mutableListOf())
                result.last().second.add(line)
            }
        }
        return result.map { LyricSection(it.first, it.second) }
    }
}
