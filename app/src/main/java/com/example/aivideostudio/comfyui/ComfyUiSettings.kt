package com.example.aivideostudio.comfyui

import android.content.Context

/** Merkt sich die zuletzt genutzte Server-Adresse. */
object ComfyUiSettings {
    private const val PREFS = "comfyui"
    private const val KEY_URL = "base_url"

    fun load(context: Context): String =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY_URL, "").orEmpty()

    fun save(context: Context, url: String) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString(KEY_URL, url).apply()
    }
}
