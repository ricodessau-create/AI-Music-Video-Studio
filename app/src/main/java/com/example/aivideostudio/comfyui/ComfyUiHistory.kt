package com.example.aivideostudio.comfyui

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive

/**
 * Liest die Antwort von /history. Sie enthält auch den gesendeten Workflow,
 * deshalb darf nur der Abschnitt "outputs" ausgewertet werden.
 */
object ComfyUiHistory {

    fun parse(body: String, promptId: String): ComfyUiPollResult {
        val entry = try {
            (Json.parseToJsonElement(body) as? JsonObject)?.get(promptId) as? JsonObject
        } catch (_: Exception) {
            null
        } ?: return ComfyUiPollResult.Pending

        val status = entry["status"] as? JsonObject
        if (status?.get("status_str")?.jsonPrimitive?.contentOrNull == "error") {
            return ComfyUiPollResult.Failure("ComfyUI-Fehler: " + errorMessage(status))
        }

        val outputs = entry["outputs"] as? JsonObject ?: return ComfyUiPollResult.Pending
        val files = outputs.values
            .filterIsInstance<JsonObject>()
            .flatMap { node -> node.values.filterIsInstance<JsonArray>().flatten() }
            .filterIsInstance<JsonObject>()
            .filter { it["filename"] != null }

        // Fertige Ausgaben haben Vorrang vor Vorschaubildern.
        val file = files.firstOrNull { it.text("type") == "output" } ?: files.firstOrNull()
            ?: return ComfyUiPollResult.Failure("ComfyUI hat keine Ausgabedatei geliefert.")

        return ComfyUiPollResult.Success(
            listOf(file.text("filename")),
            file.text("subfolder"),
            file.text("type").ifBlank { "output" }
        )
    }

    /** Text aus "Preview as Text"; null = noch nicht fertig. */
    fun parseText(body: String, promptId: String): String? {
        val entry = try {
            (Json.parseToJsonElement(body) as? JsonObject)?.get(promptId) as? JsonObject
        } catch (_: Exception) {
            null
        } ?: return null
        val status = entry["status"] as? JsonObject
        if (status?.get("status_str")?.jsonPrimitive?.contentOrNull == "error") {
            throw IllegalStateException("ComfyUI-Fehler: " + errorMessage(status))
        }
        val outputs = entry["outputs"] as? JsonObject ?: return null
        return outputs.values.filterIsInstance<JsonObject>()
            .mapNotNull { (it["text"] as? JsonArray)?.firstOrNull()?.jsonPrimitive?.contentOrNull }
            .firstOrNull()
    }

    private fun errorMessage(status: JsonObject): String {
        val messages = status["messages"] as? JsonArray ?: return "unbekannt"
        return messages.filterIsInstance<JsonArray>()
            .mapNotNull { (it.getOrNull(1) as? JsonObject)?.get("exception_message")?.jsonPrimitive?.contentOrNull }
            .firstOrNull()?.trim()?.take(300) ?: "unbekannt"
    }

    private fun JsonObject.text(name: String): String = this[name]?.jsonPrimitive?.contentOrNull.orEmpty()
}
