package com.example.aivideostudio.rico

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.longOrNull

data class AppUpdate(val version: String, val file: String, val size: Long, val sha256: String)

/** Liest dieselbe Download-Liste wie die PC-Programme. */
object UpdateList {
    fun find(json: String, current: String): AppUpdate? = Json.parseToJsonElement(json).jsonArray.firstNotNullOfOrNull { element ->
        val entry = element as? JsonObject ?: return@firstNotNullOfOrNull null
        fun text(key: String) = (entry[key] as? JsonPrimitive)?.contentOrNull.orEmpty()
        if (text("app") != "music-video-studio" || text("system") != "android") return@firstNotNullOfOrNull null
        val size = (entry["groesse"] as? JsonPrimitive)?.longOrNull ?: 0
        val file = text("datei")
        val valid = Regex("[A-Za-z0-9._-]+\\.apk").matches(file) && Regex("[0-9a-fA-F]{64}").matches(text("sha256")) && size > 0
        if (valid && newer(text("version"), current)) AppUpdate(text("version"), file, size, text("sha256")) else null
    }

    fun newer(offered: String, current: String): Boolean {
        val a = numbers(offered) ?: return false
        val b = numbers(current) ?: return false
        for (i in 0 until maxOf(a.size, b.size)) {
            val difference = a.getOrElse(i) { 0 }.compareTo(b.getOrElse(i) { 0 })
            if (difference != 0) return difference > 0
        }
        return false
    }

    private fun numbers(version: String): List<Int>? = version.split('.').map { it.toIntOrNull() ?: return null }
}
