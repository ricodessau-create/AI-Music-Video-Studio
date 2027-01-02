package com.example.aivideostudio.rico

/** Was Rico beim Auswählen fragt und wie seine Antworten gelesen werden. */
object Judge {
    fun rating(wish: String, notes: List<String>): String =
        "These are frames from one video clip. Rate from 0 to 10 how much this clip belongs in an edit that follows this wish of the user: \"${wish.take(400)}\"." +
            (if (notes.isEmpty()) "" else " The user generally likes: ${notes.joinToString("; ").take(400)}.") + " Answer only with the number."

    fun parseRating(answer: String): Double? =
        Regex("\\b(10|\\d)(?:[.,]\\d+)?\\b").find(answer)?.groupValues?.get(1)?.toDouble()?.div(10)

    fun order(wish: String, texts: List<String>): String =
        "Below are numbered sections of one long video with what is said in each. Order the numbers from the most to the least interesting as a short clip" +
            (if (wish.isBlank()) "" else " for this wish: \"${wish.take(400)}\"") + ". Answer only with the numbers separated by commas.\n\n" +
            texts.withIndex().joinToString("\n") { (i, text) -> "${i + 1}: ${text.take(600).ifBlank { "-" }}" }

    /** Immer alle Nummern genau einmal, auch wenn die Antwort lückenhaft ist. */
    fun parseOrder(answer: String, count: Int): List<Int> =
        (Regex("\\d+").findAll(answer).mapNotNull { it.value.toIntOrNull() }.map { it - 1 }.filter { it in 0 until count } + (0 until count)).distinct().toList()

    /** Mono mit 16 kHz, so wie Rico hört. */
    fun to16k(mono: FloatArray, rate: Int): ByteArray {
        val size = (mono.size.toLong() * 16_000 / rate).toInt()
        val out = ByteArray(size * 2)
        for (i in 0 until size) {
            val from = (i.toLong() * rate / 16_000).toInt()
            val to = maxOf(from + 1, ((i + 1L) * rate / 16_000).toInt()).coerceAtMost(mono.size)
            var sum = 0f
            for (k in from until to) sum += mono[k]
            val value = (sum / maxOf(1, to - from) * 32767).toInt().coerceIn(-32768, 32767)
            out[i * 2] = value.toByte()
            out[i * 2 + 1] = (value shr 8).toByte()
        }
        return out
    }
}
