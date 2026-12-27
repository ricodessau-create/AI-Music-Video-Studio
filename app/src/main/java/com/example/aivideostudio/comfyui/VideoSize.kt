package com.example.aivideostudio.comfyui

/** Videomodelle rechnen in kleinen Auflösungen; die App skaliert beim Rendern hoch. */
object VideoSize {
    const val FRAMES = 81
    const val FPS = 16

    /** Bilderzahl passend zur Szenenlänge (Wan braucht 4n+1, höchstens [FRAMES]). */
    fun framesFor(durationSeconds: Double): Int {
        val wanted = kotlin.math.ceil(durationSeconds * FPS).toInt().coerceIn(17, FRAMES)
        return minOf(FRAMES, (wanted - 1 + 3) / 4 * 4 + 1)
    }

    fun forOutput(width: Int, height: Int): Pair<Int, Int> {
        val ratio = width.toFloat() / height.coerceAtLeast(1)
        return when {
            ratio > 1.2f -> 832 to 480
            ratio < 0.8f -> 480 to 832
            else -> 624 to 624
        }
    }
}
