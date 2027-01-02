package com.example.aivideostudio.storyboard

/** Eine benannte Figur; [image] ist ihr Platz auf dem Referenzblatt, von links gezählt. */
data class Person(val name: String, val description: String, val image: Int?) {
    val isSinger: Boolean get() = SINGER.containsMatchIn(description)

    private companion object {
        val SINGER = Regex("\\b(singer|vocalist|sänger|sängerin)\\b", RegexOption.IGNORE_CASE)
    }
}

/** Liest „Name: Beschreibung“ und entscheidet je Szene, wer zu sehen ist und wer singt. */
object Cast {
    private val ENTRY = Regex("(?:^|(?<=[.;\\n]))\\s*(\\p{Lu}[\\p{L}'-]+(?: \\p{Lu}[\\p{L}'-]+)?)\\s*:\\s*")
    private val PLACES = setOf("left", "right", "center", "centre", "middle", "links", "rechts", "mitte")
    private val EVERYONE = Regex("\\b(whole band|entire band|the band|band members|all six|ganze band)\\b", RegexOption.IGNORE_CASE)
    private val SING = Regex("\\bsing(s|ing)?\\b", RegexOption.IGNORE_CASE)

    /** Eine Zeile je Bild; stehen alle in einer Zeile, gehört zu jeder Figur ein Bild. */
    fun parse(text: String): List<Person> {
        val lines = text.lines().map { it.trim() }.filter { it.isNotEmpty() }
        val perLine = lines.size > 1
        val people = lines.flatMapIndexed { line, content ->
            val entries = ENTRY.findAll(content).toList()
            entries.mapIndexed { index, entry ->
                val end = entries.getOrNull(index + 1)?.range?.first ?: content.length
                Person(
                    entry.groupValues[1],
                    content.substring(entry.range.last + 1, end).trim().trimEnd('.', ';', ','),
                    if (perLine) line else index
                )
            }
        }
        return if (people.any { it.name.lowercase() in PLACES }) emptyList() else people
    }

    /** Gibt der Szene ihre Figuren. Singen darf nur, wer als Sänger beschrieben ist. */
    fun assign(shot: Shot, people: List<Person>): Shot {
        if (people.isEmpty()) return shot
        val named = people.filter { mentions(shot.text, it.name) }
        val visible = if (named.isEmpty() && EVERYONE.containsMatchIn(shot.text)) people else named
        val singer = if (shot.sings) singer(shot.text, visible) else null
        return shot.copy(
            text = if (shot.sings && singer == null) SING.replace(shot.text, "performs") else shot.text,
            sings = singer != null,
            people = if (singer != null) listOf(singer) else visible,
            castKnown = true,
            others = people.filter { person -> visible.none { it.name == person.name } && visible.any { it.image == person.image } }
        )
    }

    private fun singer(text: String, visible: List<Person>): Person? {
        val singers = visible.filter { it.isSinger }
        val verb = SING.find(text)?.range?.first ?: return singers.firstOrNull()
        return singers.filter { text.indexOf(it.name) in 0 until verb }.maxByOrNull { text.lastIndexOf(it.name, verb) }
            ?: singers.firstOrNull()
    }

    private fun mentions(text: String, name: String): Boolean =
        Regex("(?<!\\p{L})" + Regex.escape(name) + "(?!\\p{L})", RegexOption.IGNORE_CASE).containsMatchIn(text)
}
