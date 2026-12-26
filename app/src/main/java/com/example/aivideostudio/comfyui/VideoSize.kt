package com.example.aivideostudio.comfyui

/** Videomodelle rechnen in kleinen Auflösungen; die App skaliert beim Rendern hoch. */
object VideoSize {
    const val FRAMES = 81
    const val FPS = 16

    fun forOutput(width: Int, height: Int): Pair<Int, Int> {
        val ratio = width.toFloat() / height.coerceAtLeast(1)
        return when {
            ratio > 1.2f -> 832 to 480
            ratio < 0.8f -> 480 to 832
            else -> 624 to 624
        }
    }
}
