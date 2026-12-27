package com.example.aivideostudio.storyboard

import kotlin.math.abs

/**
 * Ordnet gehörte Ausschnitte (gleich lange Zeitfenster) den Liedabschnitten zu.
 * Die Reihenfolge des Liedtextes bleibt immer erhalten. Wo nichts zu verstehen ist,
 * entscheidet die erwartete Lage nach Zeilenzahl.
 */
object LyricAligner {

    /** Liefert je Abschnitt die Startzeit in Sekunden. */
    fun sectionStarts(sections: List<LyricSection>, heard: List<String>, windowSeconds: Double): List<Double> {
        if (sections.isEmpty()) return emptyList()
        val n = heard.size
        // Zu kurzes Lied für diese Aufteilung: gleichmäßig verteilen.
        if (n < sections.size) return sections.indices.map { it * n * windowSeconds / sections.size }

        val weights = sections.map { maxOf(1, it.lines.size).toDouble() }
        val total = weights.sum()
        var before = 0.0
        val expected = weights.map { w -> ((before + w / 2) / total).also { before += w } }
        val texts = sections.map { trigrams(it.lines.joinToString(" ")) }

        fun score(i: Int, s: Int): Double {
            val window = trigrams(heard[i])
            val match = when {
                window.isEmpty() -> if (sections[s].lines.isEmpty()) 0.2 else 0.0
                else -> window.count { it in texts[s] }.toDouble() / window.size
            }
            return match - 0.3 * abs((i + 0.5) / n - expected[s])
        }

        val s = sections.size
        val best = Array(n) { DoubleArray(s) { Double.NEGATIVE_INFINITY } }
        val moved = Array(n) { BooleanArray(s) }
        best[0][0] = score(0, 0)
        for (i in 1 until n) {
            for (j in 0 until s) {
                val stay = best[i - 1][j]
                val next = if (j > 0) best[i - 1][j - 1] else Double.NEGATIVE_INFINITY
                moved[i][j] = next > stay
                best[i][j] = maxOf(stay, next) + score(i, j)
            }
        }
        val starts = DoubleArray(s)
        var j = s - 1
        for (i in n - 1 downTo 1) {
            if (moved[i][j]) {
                starts[j] = i * windowSeconds
                j--
            }
        }
        // Ein Teil mit Text beginnt erst, wenn gesungen wird: Stille davor gehört zum vorigen Teil.
        for (k in 1 until s) {
            if (sections[k].lines.isEmpty()) continue
            var first = (starts[k] / windowSeconds).toInt()
            val end = if (k + 1 < s) (starts[k + 1] / windowSeconds).toInt() else n
            while (first + 1 < end && trigrams(heard[first]).isEmpty()) first++
            starts[k] = first * windowSeconds
        }
        return starts.toList()
    }

    private fun trigrams(text: String): Set<String> {
        val clean = text.lowercase().replace(Regex("[^a-zäöüß ]"), " ").replace(Regex("\\s+"), " ").trim()
        return if (clean.length < 3) emptySet() else clean.windowed(3).toSet()
    }
}
