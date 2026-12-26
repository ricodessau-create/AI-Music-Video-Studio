package com.example.aivideostudio.horde

import android.content.Context

/** Optionaler eigener (kostenloser) AI-Horde-Schlüssel für kürzere Wartezeiten. */
object AiHordeSettings {
    private const val PREFS = "ai_horde"
    private const val KEY = "api_key"

    fun apiKey(context: Context): String =
        savedKey(context).ifBlank { AiHordeClient.ANONYMOUS_KEY }

    fun savedKey(context: Context): String =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY, "").orEmpty()

    fun save(context: Context, apiKey: String) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY, apiKey.trim())
            .apply()
    }
}
