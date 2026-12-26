package com.example.aivideostudio.comfyui

/** Bringt eingetippte oder aus dem Browser kopierte Adressen in eine nutzbare Form. */
object ComfyUiAddress {
    fun normalize(raw: String): String {
        val cleaned = raw.filterNot { it.isWhitespace() }
            .substringBefore('#')
            .substringBefore('?')
            .trimEnd('/')
        if (cleaned.isEmpty()) return ""
        val withScheme = if (cleaned.contains("://")) cleaned else "http://$cleaned"
        // Zugangsdaten nie als Teil der Adresse behalten oder anzeigen.
        val start = withScheme.indexOf("://") + 3
        val end = withScheme.indexOf('/', start).let { if (it < 0) withScheme.length else it }
        val at = withScheme.lastIndexOf('@', end - 1)
        return if (at >= start) withScheme.removeRange(start, at + 1) else withScheme
    }

    /** Token aus einem Link wie http://host:port/?token=abc, sonst leer. */
    fun tokenFromLink(raw: String): String =
        raw.substringAfter('?', "")
            .substringBefore('#')
            .split('&')
            .firstOrNull { it.startsWith("token=") }
            ?.removePrefix("token=")
            ?.trim()
            .orEmpty()
}
