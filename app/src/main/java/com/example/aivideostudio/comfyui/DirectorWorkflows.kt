package com.example.aivideostudio.comfyui

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/** Zuhören und Schreiben mit Gemma 4 über die Bordmittel von ComfyUI. */
object DirectorWorkflows {
    const val MODEL = "gemma4_e4b_it_fp8_scaled.safetensors"
    const val DOWNLOAD =
        "wget -c -P /workspace/ComfyUI/models/text_encoders " +
            "https://huggingface.co/Comfy-Org/gemma-4/resolve/main/text_encoders/$MODEL"

    private const val LISTEN =
        "Transcribe the sung German words in this recording. Answer only with the words. " +
            "If nobody sings, answer with a single dash."

    fun listen(audioName: String, startSeconds: Double, durationSeconds: Double): String = workflow(
        buildJsonObject {
            put("2", node("LoadAudio", buildJsonObject { put("audio", audioName) }))
            put("3", node("TrimAudioDuration", buildJsonObject {
                put("audio", link("2"))
                put("start_index", startSeconds)
                put("duration", durationSeconds)
            }))
        },
        LISTEN, 200, audio = "3"
    )

    fun write(instruction: String): String = workflow(JsonObject(emptyMap()), instruction, 2000, audio = null)

    private fun workflow(extra: JsonObject, prompt: String, maxLength: Int, audio: String?): String = buildJsonObject {
        put("1", node("CLIPLoader", buildJsonObject {
            put("clip_name", MODEL)
            put("type", "stable_diffusion")
        }))
        extra.forEach { (key, value) -> put(key, value) }
        put("4", node("TextGenerate", buildJsonObject {
            put("clip", link("1"))
            put("prompt", prompt)
            if (audio != null) put("audio", link(audio))
            put("max_length", maxLength)
            put("sampling_mode", JsonPrimitive("off"))
            put("thinking", false)
            put("use_default_template", true)
        }))
        put("5", node("PreviewAny", buildJsonObject { put("source", link("4")) }))
    }.toString()

    private fun node(type: String, inputs: JsonObject) = buildJsonObject {
        put("class_type", type)
        put("inputs", inputs)
    }

    private fun link(id: String): JsonArray = buildJsonArray {
        add(id)
        add(0)
    }
}
