package com.example.aivideostudio.storyboard

import android.content.Context

/** Was in allen Szenen eines Projekts gleich bleibt: Figuren und Ort. */
data class SceneWorld(val cast: String, val stage: String) {

    fun save(context: Context, projectId: String) {
        prefs(context).edit().putString("cast_$projectId", cast).putString("stage_$projectId", stage).apply()
    }

    companion object {
        fun load(context: Context, projectId: String) = SceneWorld(
            prefs(context).getString("cast_$projectId", "").orEmpty().trim(),
            prefs(context).getString("stage_$projectId", "").orEmpty().trim()
        )

        private fun prefs(context: Context) = context.getSharedPreferences("director", Context.MODE_PRIVATE)
    }
}
