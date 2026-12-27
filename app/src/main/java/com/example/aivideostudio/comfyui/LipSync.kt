package com.example.aivideostudio.comfyui

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonObjectBuilder
import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/** Gesangsszenen mit Wan 2.2 S2V: das Modell hört den Tonausschnitt und bewegt die Lippen dazu. */
object LipSync {
    private const val REPO = "https://huggingface.co/Comfy-Org/Wan_2.2_ComfyUI_Repackaged/resolve/main/split_files"

    const val MODEL = "wan2.2_s2v_14B_fp8_scaled.safetensors"
    const val AUDIO_ENCODER = "wav2vec2_large_english_fp16.safetensors"
    const val LORA = "wan2.2_t2v_lightx2v_4steps_lora_v1.1_high_noise.safetensors"

    /** Node, Modelldatei, Ordner auf dem Server. */
    private val FILES = listOf(
        Triple("UNETLoader", MODEL, "diffusion_models"),
        Triple("AudioEncoderLoader", AUDIO_ENCODER, "audio_encoders"),
        Triple("LoraLoaderModelOnly", LORA, "loras")
    )

    private val SINGS = Regex("\\bsing(s|ing)?\\b", RegexOption.IGNORE_CASE)

    fun isSinging(sceneText: String): Boolean = SINGS.containsMatchIn(sceneText)

    /** null = alles vorhanden, sonst eine Meldung mit den Befehlen zum Nachladen. */
    suspend fun missingModels(client: ComfyUiClient): String? {
        val missing = FILES.filterNot { client.hasModel(it.first, it.second) }
        if (missing.isEmpty()) return null
        return "Für den Lippensync fehlt etwas auf dem Server. Im Server-Terminal eingeben:\n" +
            missing.joinToString("\n") {
                "wget -c -P /workspace/ComfyUI/models/${it.third} $REPO/${it.third}/${it.second}"
            }
    }

    fun workflow(
        prompt: String,
        imageName: String,
        audioName: String,
        startSeconds: Double,
        width: Int,
        height: Int,
        frames: Int,
        seed: Long
    ): String = buildJsonObject {
        node("unet", "UNETLoader") { put("unet_name", MODEL); put("weight_dtype", "default") }
        node("lora", "LoraLoaderModelOnly") { link("model", "unet"); put("lora_name", LORA); put("strength_model", 1.0) }
        node("shift", "ModelSamplingSD3") { link("model", "lora"); put("shift", 8.0) }
        node("clip", "CLIPLoader") { put("clip_name", "umt5_xxl_fp8_e4m3fn_scaled.safetensors"); put("type", "wan") }
        node("positive", "CLIPTextEncode") { link("clip", "clip"); put("text", prompt) }
        node("negative", "CLIPTextEncode") { link("clip", "clip"); put("text", "cartoon, painting, text, watermark, deformed face") }
        node("vae", "VAELoader") { put("vae_name", "wan_2.1_vae.safetensors") }
        node("encoder", "AudioEncoderLoader") { put("audio_encoder_name", AUDIO_ENCODER) }
        node("song", "LoadAudio") { put("audio", audioName) }
        node("part", "TrimAudioDuration") {
            link("audio", "song")
            put("start_index", startSeconds)
            put("duration", frames / VideoSize.FPS.toDouble())
        }
        node("heard", "AudioEncoderEncode") { link("audio_encoder", "encoder"); link("audio", "part") }
        node("image", "LoadImage") { put("image", imageName) }
        node("s2v", "WanSoundImageToVideo") {
            link("positive", "positive")
            link("negative", "negative")
            link("vae", "vae")
            link("audio_encoder_output", "heard")
            link("ref_image", "image")
            put("width", width)
            put("height", height)
            put("length", frames)
            put("batch_size", 1)
        }
        node("sample", "KSampler") {
            link("model", "shift")
            link("positive", "s2v", 0)
            link("negative", "s2v", 1)
            link("latent_image", "s2v", 2)
            put("seed", seed)
            put("steps", 4)
            put("cfg", 1.0)
            put("sampler_name", "uni_pc")
            put("scheduler", "simple")
            put("denoise", 1.0)
        }
        // Wie in der offiziellen Vorlage: verhindert überstrahlte erste Bilder.
        node("first", "LatentCut") { link("samples", "sample"); put("dim", "t"); put("index", 0); put("amount", 1) }
        node("joined", "LatentConcat") { link("samples1", "first"); link("samples2", "sample"); put("dim", "t") }
        node("decode", "VAEDecode") { link("samples", "joined"); link("vae", "vae") }
        node("trimmed", "ImageFromBatch") { link("image", "decode"); put("batch_index", 3); put("length", 4096) }
        node("video", "CreateVideo") { link("images", "trimmed"); put("fps", VideoSize.FPS) }
        node("save", "SaveVideo") {
            link("video", "video")
            put("filename_prefix", "video/lipsync")
            put("format", "auto")
            put("codec", "auto")
        }
    }.toString()

    private fun JsonObjectBuilder.node(id: String, type: String, inputs: JsonObjectBuilder.() -> Unit) {
        put(id, buildJsonObject {
            put("class_type", type)
            put("inputs", buildJsonObject(inputs))
        })
    }

    private fun JsonObjectBuilder.link(name: String, from: String, output: Int = 0) {
        put(name, buildJsonArray { add(from); add(output) })
    }
}
