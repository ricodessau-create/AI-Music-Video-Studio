package com.example.aivideostudio.comfyui

/** Bringt eingetippte oder aus dem Browser kopierte Adressen in eine nutzbare Form. */
object ComfyUiAddress {
    fun normalize(raw: String): String {
        val cleaned = raw.filterNot { it.isWhitespace() }
            .substringBefore('#')
            .substringBefore('?')
            .trimEnd('/')
        if (cleaned.isEmpty()) return ""
        return if (cleaned.contains("://")) cleaned else "http://$cleaned"
    }
}
