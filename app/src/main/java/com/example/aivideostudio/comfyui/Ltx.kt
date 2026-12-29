package com.example.aivideostudio.comfyui

import kotlin.math.ceil
import kotlinx.serialization.json.JsonObjectBuilder
import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/**
 * LTX-2.5: erzeugt mehrere Einstellungen mit Schnitten in einem Durchlauf und hört dabei das Lied.
 * Der Ton bleibt unverändert, ein Blatt mit Bildern hält Figuren und Bühne über die ganze Länge fest.
 */
object Ltx {
    const val ID_FULL_HD = "builtin_ltx_2_5_full_hd"
    const val ID_FAST = "builtin_ltx_2_5_fast"

    const val FPS = 24
    const val MAX_SECONDS = 15.0

    private const val TRANSFORMER = "ltx-2.5-22b-distilled-transformer-bf16.safetensors"
    private const val TEXT_ENCODER = "gemma4-12b-with-proj-ltx-2.5-bf16.safetensors"
    private const val VIDEO_VAE = "ltx-2.5-video-vae-bf16.safetensors"
    private const val AUDIO_VAE = "ltx-2.5-audio-vae-bf16.safetensors"
    private const val UPSCALER = "ltx-2.5-latent-spatial-upscaler-x2-bf16-1.0.safetensors"
    private const val REFERENCE_LORA = "ltx-2.3-22b-ic-lora-ingredients-0.9.safetensors"
    private const val REFERENCE_NODE = "LTXICLoRALoaderModelOnly"

    private const val FIRST_SIGMAS = "1.0, 0.99375, 0.9875, 0.98125, 0.975, 0.909375, 0.725, 0.421875, 0.0"
    private const val UPSCALE_SIGMAS = "0.909375, 0.725, 0.421875, 0.0"

    // Mit Referenzblatt sanfter verfeinern, sonst driften die Gesichter wieder weg.
    private const val UPSCALE_SIGMAS_REFERENCE = "0.7250, 0.4219, 0.0"

    /** Node, Modelldatei, Ordner auf dem Server und bei Hugging Face. */
    private data class Model(val node: String, val name: String, val folder: String)

    private val BASE = listOf(
        Model("UNETLoader", TRANSFORMER, "diffusion_models"),
        Model("CLIPLoader", TEXT_ENCODER, "text_encoders"),
        Model("VAELoader", VIDEO_VAE, "vae"),
        Model("VAELoader", AUDIO_VAE, "vae")
    )
    private val UPSCALE = Model("LatentUpscaleModelLoader", UPSCALER, "latent_upscale_models")

    fun isLtx(workflowId: String?): Boolean = workflowId == ID_FULL_HD || workflowId == ID_FAST

    /** LTX braucht 8n+1 Bilder. Lieber etwas zu lang als zu kurz, die App schneidet passend ab. */
    fun framesFor(seconds: Double): Int =
        ceil(seconds.coerceIn(1.0, MAX_SECONDS) * FPS / 8).toInt() * 8 + 1

    /** Größe des ersten Durchlaufs. Vielfache von 64, damit auch halbierte Referenzen aufgehen. */
    fun sizeFor(aspectRatio: String): Pair<Int, Int> = when (aspectRatio) {
        "9:16" -> 576 to 1024
        "1:1" -> 768 to 768
        else -> 1024 to 576
    }

    /** null = alles vorhanden, sonst eine Meldung mit den Befehlen zum Nachladen. */
    suspend fun missing(client: ComfyUiClient, workflowId: String, withReference: Boolean): String? {
        val wanted = if (workflowId == ID_FULL_HD) BASE + UPSCALE else BASE
        val models = wanted.filterNot { client.hasModel(it.node, it.name) }.map { "${it.folder}/${it.name}" }
        val nodes = withReference && !client.hasNode(REFERENCE_NODE)
        // Ohne die Erweiterung kennt der Server auch den Ladeknoten für die Datei nicht.
        val lora = withReference && (nodes || !client.hasModel(REFERENCE_NODE, REFERENCE_LORA))
        if (models.isEmpty() && !nodes && !lora) return null
        return "Für LTX-2.5 fehlt etwas auf dem Server.\n\n${setupCommands(models, nodes, lora)}"
    }

    fun setupCommands(models: List<String>, nodes: Boolean, lora: Boolean): String = buildString {
        if (models.isNotEmpty() || lora) {
            append("1. Auf huggingface.co anmelden und den Bedingungen von Lightricks/LTX-2.5 zustimmen (falls verlangt, auch bei Lightricks/LTX-2.3-22b-IC-LoRA-Ingredients).\n")
            append("2. Im Server-Terminal eingeben:\n")
            append("pip install -U huggingface_hub\n")
            append("hf auth login\n")
        } else {
            append("Im Server-Terminal eingeben:\n")
        }
        if (models.isNotEmpty()) {
            append("hf download Lightricks/LTX-2.5 ").append(models.joinToString(" "))
            append(" --local-dir /workspace/ComfyUI/models\n")
        }
        if (lora) {
            append("hf download Lightricks/LTX-2.3-22b-IC-LoRA-Ingredients $REFERENCE_LORA")
            append(" --local-dir /workspace/ComfyUI/models/loras\n")
        }
        if (nodes) {
            append("git clone https://github.com/Lightricks/ComfyUI-LTXVideo ")
            append("/workspace/ComfyUI/custom_nodes/ComfyUI-LTXVideo\n")
            append("pip install -r /workspace/ComfyUI/custom_nodes/ComfyUI-LTXVideo/requirements.txt\n")
        }
        append("Danach ComfyUI auf den neuesten Stand bringen und neu starten.")
    }

    /** [sheetName] = null: ohne Bilder, dann entscheidet allein der Text über das Aussehen. */
    fun workflow(
        prompt: String,
        negativePrompt: String,
        sheetName: String?,
        audioName: String,
        startSeconds: Double,
        width: Int,
        height: Int,
        frames: Int,
        seed: Long,
        fullHd: Boolean
    ): String = buildJsonObject {
        val reference = sheetName != null

        node("unet", "UNETLoader") { put("unet_name", TRANSFORMER); put("weight_dtype", "default") }
        node("clip", "CLIPLoader") { put("clip_name", TEXT_ENCODER); put("type", "ltxv"); put("device", "default") }
        node("vae", "VAELoader") { put("vae_name", VIDEO_VAE) }
        node("audio_vae", "VAELoader") { put("vae_name", AUDIO_VAE) }
        node("positive", "CLIPTextEncode") { link("clip", "clip"); put("text", prompt) }
        node("negative", "CLIPTextEncode") { link("clip", "clip"); put("text", negativePrompt) }
        node("conditioning", "LTXVConditioning") {
            link("positive", "positive")
            link("negative", "negative")
            put("frame_rate", FPS.toDouble())
        }

        // Der Liedausschnitt wird gehört, aber nicht verändert (Maske 0).
        node("song", "LoadAudio") { put("audio", audioName) }
        node("part", "TrimAudioDuration") {
            link("audio", "song")
            put("start_index", startSeconds)
            put("duration", frames / FPS.toDouble())
        }
        node("heard", "LTXVAudioVAEEncode") { link("audio", "part"); link("audio_vae", "audio_vae") }
        node("keep", "SolidMask") { put("value", 0.0); put("width", 1024); put("height", 1024) }
        node("frozen", "SetLatentNoiseMask") { link("samples", "heard"); link("mask", "keep") }

        node("empty", "EmptyLTXVLatentVideo") {
            put("width", width)
            put("height", height)
            put("length", frames)
            put("batch_size", 1)
        }

        if (sheetName != null) {
            node("lora", REFERENCE_NODE) {
                link("model", "unet")
                put("lora_name", REFERENCE_LORA)
                put("strength_model", 1.3)
            }
            node("sheet", "LoadImage") { put("image", sheetName) }
            node("held", "RepeatImageBatch") { link("image", "sheet"); put("amount", frames) }
            node("guide", "LTXAddVideoICLoRAGuide") {
                link("positive", "conditioning", 0)
                link("negative", "conditioning", 1)
                link("vae", "vae")
                link("latent", "empty")
                link("image", "held")
                put("frame_idx", 0)
                put("strength", 1.0)
                link("latent_downscale_factor", "lora", 1)
                put("crop", "disabled")
                put("use_tiled_encode", false)
                put("tile_size", 256)
                put("tile_overlap", 64)
            }
        }

        val model = if (reference) "lora" else "unet"
        val conditioning = if (reference) "guide" else "conditioning"
        node("av", "LTXVConcatAVLatent") {
            if (reference) link("video_latent", "guide", 2) else link("video_latent", "empty")
            link("audio_latent", "frozen")
        }
        sampler("first", model, conditioning, "av", FIRST_SIGMAS, "euler_ancestral", seed)
        if (reference) {
            node("cropped", "LTXVCropGuides") {
                link("positive", "guide", 0)
                link("negative", "guide", 1)
                link("latent", "first_split")
            }
        }

        var video = if (reference) "cropped" to 2 else "first_split" to 0
        if (fullHd) {
            node("upscaler", "LatentUpscaleModelLoader") { put("model_name", UPSCALER) }
            node("larger", "LTXVLatentUpsampler") {
                link("samples", video.first, video.second)
                link("upscale_model", "upscaler")
                link("vae", "vae")
            }
            node("larger_av", "LTXVConcatAVLatent") { link("video_latent", "larger"); link("audio_latent", "frozen") }
            sampler(
                "second", model, if (reference) "cropped" else "conditioning", "larger_av",
                if (reference) UPSCALE_SIGMAS_REFERENCE else UPSCALE_SIGMAS, "euler", seed
            )
            video = "second_split" to 0
        }

        node("decode", "VAEDecodeTiled") {
            link("samples", video.first, video.second)
            link("vae", "vae")
            put("tile_size", 768)
            put("overlap", 192)
            put("temporal_size", 128)
            put("temporal_overlap", 32)
        }
        node("video", "CreateVideo") { link("images", "decode"); put("fps", FPS.toDouble()) }
        node("save", "SaveVideo") {
            link("video", "video")
            put("filename_prefix", "video/ltx")
            put("format", "auto")
            put("codec", "auto")
        }
    }.toString()

    private fun JsonObjectBuilder.sampler(
        id: String, model: String, conditioning: String, latent: String, sigmas: String, name: String, seed: Long
    ) {
        node("${id}_noise", "RandomNoise") { put("noise_seed", seed) }
        node("${id}_guider", "CFGGuider") {
            link("model", model)
            link("positive", conditioning, 0)
            link("negative", conditioning, 1)
            put("cfg", 1.0)
        }
        node("${id}_sampler", "KSamplerSelect") { put("sampler_name", name) }
        node("${id}_sigmas", "ManualSigmas") { put("sigmas", sigmas) }
        node("${id}_sample", "SamplerCustomAdvanced") {
            link("noise", "${id}_noise")
            link("guider", "${id}_guider")
            link("sampler", "${id}_sampler")
            link("sigmas", "${id}_sigmas")
            link("latent_image", latent)
        }
        node("${id}_split", "LTXVSeparateAVLatent") { link("av_latent", "${id}_sample") }
    }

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
