package com.example.aivideostudio.comfyui

import okhttp3.Credentials

/** "benutzer:passwort" wird als Basic-Anmeldung gesendet, alles andere als Token. */
object ComfyUiAuth {
    fun header(secret: String): String? {
        // Beim Kopieren aus einem Terminal geraten oft Zeilenumbrüche mit hinein.
        val value = secret.filterNot { it.isISOControl() }.trim()
        if (value.isEmpty()) return null
        return if (value.contains(':')) {
            Credentials.basic(value.substringBefore(':'), value.substringAfter(':'), Charsets.UTF_8)
        } else {
            "Bearer " + value.filterNot { it.isWhitespace() }
        }
    }
}
