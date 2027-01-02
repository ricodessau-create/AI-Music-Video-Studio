package com.example.aivideostudio.render

/** Ausschnitt in Bildpunkten; darf über den Bildrand hinausragen. */
data class Crop(val left: Float, val top: Float, val width: Float, val height: Float)

/**
 * Erkennt freigestellte Figuren auf weißem oder leerem Grund.
 * Videomodelle übernehmen diesen Grund sonst als Umgebung, die Figur stünde dann vor einer weißen Wand.
 */
object CutOut {

    /** Spalten der einzelnen Bilder auf einem Referenzblatt, getrennt durch weiße Streifen. */
    fun sheetParts(pixels: IntArray, width: Int, height: Int): List<IntRange> {
        val parts = ArrayList<IntRange>()
        var start = 0
        var white = 0
        for (x in 0 until width) {
            val blank = (0 until height).all { y -> pixels[y * width + x] and 0xFFFFFF == 0xFFFFFF }
            if (blank) {
                white++
            } else {
                if (white >= MIN_GAP) {
                    if (x - white > start) parts.add(start until x - white)
                    start = x
                }
                white = 0
            }
        }
        parts.add(start until width)
        return parts
    }

    private const val MIN_GAP = 30
    private const val WHITE = 238
    private const val BORDER_SHARE = 0.85

    /** Leerer Rand ringsum? Die untere Kante zählt nicht, dort stehen oft die Füße. */
    fun isPlain(pixels: IntArray, width: Int, height: Int): Boolean {
        var empty = 0
        var total = 0
        fun check(x: Int, y: Int) {
            total++
            if (isEmpty(pixels[y * width + x])) empty++
        }
        for (x in 0 until width) check(x, 0)
        for (y in 0 until height) {
            check(0, y)
            check(width - 1, y)
        }
        return empty >= total * BORDER_SHARE
    }

    /** Macht den vom Rand aus erreichbaren weißen Grund durchsichtig. Helle Stellen in der Figur bleiben. */
    fun removeBackground(pixels: IntArray, width: Int, height: Int) {
        val stack = IntArray(width * height)
        val seen = BooleanArray(width * height)
        val kept = ArrayList<Int>()
        var size = 0
        fun visit(x: Int, y: Int) {
            if (x < 0 || y < 0 || x >= width || y >= height) return
            val index = y * width + x
            if (seen[index] || !isEmpty(pixels[index])) return
            seen[index] = true
            stack[size++] = index
        }
        for (x in 0 until width) {
            visit(x, 0)
            visit(x, height - 1)
        }
        for (y in 0 until height) {
            visit(0, y)
            visit(width - 1, y)
        }
        // Alles Weiße, das mit dem Start zusammenhängt; danach stehen die Punkte in stack[0 until size].
        fun spread(first: Int) {
            var next = first
            while (next < size) {
                val index = stack[next++]
                val x = index % width
                val y = index / width
                visit(x - 1, y)
                visit(x + 1, y)
                visit(x, y - 1)
                visit(x, y + 1)
            }
        }
        spread(0)
        // Größere weiße Lücken, etwa zwischen Arm und Körper. Kleine helle Stellen wie Augen und Zähne bleiben.
        val gap = maxOf(12, width * height / 4000)
        for (start in pixels.indices) {
            if (seen[start] || !isEmpty(pixels[start])) continue
            val first = size
            visit(start % width, start / width)
            spread(first)
            if (size - first < gap) for (i in first until size) kept.add(stack[i])
        }
        for (index in kept) seen[index] = false
        // Heller Saum: je weißer der Punkt neben dem Grund, desto durchsichtiger.
        for (index in pixels.indices) {
            if (seen[index]) continue
            val x = index % width
            val y = index / width
            val touches = x > 0 && seen[index - 1] || x < width - 1 && seen[index + 1] ||
                y > 0 && seen[index - width] || y < height - 1 && seen[index + width]
            if (!touches) continue
            val light = darkestChannel(pixels[index])
            if (light > 150) {
                val alpha = (WHITE - light).coerceAtLeast(0) * 255 / (WHITE - 150)
                pixels[index] = (alpha.coerceAtMost(pixels[index] ushr 24) shl 24) or (pixels[index] and 0xFFFFFF)
            }
        }
        for (index in pixels.indices) if (seen[index]) pixels[index] = 0
    }

    /**
     * Kopf und Oberkörper der ersten Figur von links, damit der Mund beim Singen groß genug ist.
     * Erwartet ein Bild nach [removeBackground].
     */
    fun portrait(pixels: IntArray, width: Int, height: Int, aspect: Float): Crop? {
        val columns = IntArray(width)
        for (index in pixels.indices) if (pixels[index] ushr 24 > 128) columns[index % width]++
        val minimum = maxOf(2, height / 100)
        val from = columns.indexOfFirst { it >= minimum }
        if (from < 0) return null
        var to = from
        var gap = 0
        for (x in from until width) {
            if (columns[x] >= minimum) {
                to = x
                gap = 0
            } else if (++gap >= 16) break
        }

        fun rowCount(y: Int) = (from..to).count { pixels[y * width + it] ushr 24 > 128 }
        val top = (0 until height).firstOrNull { rowCount(it) >= 2 } ?: return null
        val bottom = (height - 1 downTo top).first { rowCount(it) >= 2 }
        val figure = bottom - top + 1

        var sum = 0L
        var count = 0
        var headWidth = 1
        for (y in top until minOf(height, top + maxOf(1, figure / 10))) {
            headWidth = maxOf(headWidth, rowCount(y))
            for (x in from..to) {
                if (pixels[y * width + x] ushr 24 > 128) {
                    sum += x
                    count++
                }
            }
        }
        val center = sum.toFloat() / count
        // Kleiner Kopf im Verhältnis zur Höhe: ganze Figur. Sonst ist es bereits eine Nahaufnahme.
        val share = if (figure > headWidth * 4) 0.45f else 1f
        val cropHeight = figure * share * 1.12f
        val cropWidth = cropHeight * aspect
        return Crop(center - cropWidth / 2f, top - figure * share * 0.12f, cropWidth, cropHeight)
    }

    private fun isEmpty(color: Int) = color ushr 24 < 32 || darkestChannel(color) >= WHITE

    private fun darkestChannel(color: Int) = minOf(color shr 16 and 255, color shr 8 and 255, color and 255)
}
