package com.example.aivideostudio.render

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import com.example.aivideostudio.audio.AudioFeatures
import com.example.aivideostudio.data.GeneratedMediaType
import com.example.aivideostudio.data.RenderSettings
import com.example.aivideostudio.storyboard.GeneratedScene
import com.example.aivideostudio.storyboard.VisualParameters
import java.io.File
import kotlin.math.exp

sealed class RenderProgress {
    data class InProgress(
        val currentFrame: Int,
        val totalFrames: Int,
        val currentSceneLabel: String
    ) : RenderProgress()

    data class Failed(
        val message: String,
        val throwable: Throwable? = null
    ) : RenderProgress()

    data class Completed(
        val outputFilePath: String
    ) : RenderProgress()
}

data class SceneMediaInfo(
    val filePath: String,
    val mediaType: GeneratedMediaType,
    val offsetSeconds: Double = 0.0
)

class VideoRenderPipeline(
    private val outputDirectory: File,
    private val renderSettings: RenderSettings
) {

    fun render(
        projectId: String,
        songFilePath: String,
        scenes: List<GeneratedScene>,
        visualParameters: VisualParameters,
        audioFeatures: AudioFeatures,
        backgroundImagePaths: Map<String, String>,
        aiGeneratedMedia: Map<String, SceneMediaInfo> = emptyMap(),
        onProgress: (RenderProgress) -> Unit
    ) {
        var encoder: VideoEncoder? = null
        var frameRenderer: SceneFrameRenderer? = null

        val aiFrameSources =
            HashMap<String, AiSceneFrameSource>()

        try {
            require(scenes.isNotEmpty()) {
                "Keine Szenen für das Rendern vorhanden."
            }

            if (!outputDirectory.exists()) {
                outputDirectory.mkdirs()
            }

            val tempVideoFile =
                File(
                    outputDirectory,
                    "temp_video_$projectId.mp4"
                )

            if (tempVideoFile.exists()) {
                tempVideoFile.delete()
            }

            val createdEncoder =
                VideoEncoder(
                    outputFile = tempVideoFile,
                    width = renderSettings.resolutionWidth,
                    height = renderSettings.resolutionHeight,
                    frameRate = renderSettings.frameRate,
                    bitrate = renderSettings.videoBitrate
                )

            encoder = createdEncoder
            createdEncoder.start()

            val createdFrameRenderer =
                SceneFrameRenderer(
                    renderSettings.resolutionWidth,
                    renderSettings.resolutionHeight
                )

            frameRenderer =
                createdFrameRenderer

            loadBackgroundBitmaps(
                createdFrameRenderer,
                backgroundImagePaths
            )

            loadAiMedia(
                aiGeneratedMedia,
                aiFrameSources
            )

            val totalDuration =
                audioFeatures.durationSeconds
                    .coerceAtLeast(0.01)

            val totalFrames =
                (
                    totalDuration *
                        renderSettings.frameRate
                    )
                    .toInt()
                    .coerceAtLeast(1)

            val particleSystems =
                buildParticleSystems(
                    visualParameters
                )

            var currentSceneIndex = 0

            val loudest =
                (audioFeatures.rmsEnergyCurve.maxOrNull() ?: 1f)
                    .coerceAtLeast(0.0001f)
            val history = FloatArray(24)
            var beatIndex = 0

            for (
                frameNumber in 0 until totalFrames
            ) {
                val timeSeconds =
                    frameNumber.toDouble() /
                        renderSettings.frameRate.toDouble()

                while (
                    currentSceneIndex <
                    scenes.size - 1 &&
                    timeSeconds >=
                    scenes[currentSceneIndex]
                        .endTimeSeconds
                ) {
                    currentSceneIndex++
                }

                val scene =
                    scenes[
                        currentSceneIndex.coerceIn(
                            0,
                            scenes.lastIndex
                        )
                    ]

                val sceneDuration =
                    (
                        scene.endTimeSeconds -
                            scene.startTimeSeconds
                        )
                        .coerceAtLeast(0.01)

                val sceneProgress =
                    (
                        (
                            timeSeconds -
                                scene.startTimeSeconds
                            ) /
                            sceneDuration
                        )
                        .toFloat()
                        .coerceIn(
                            0f,
                            1f
                        )

                val cameraController =
                    CameraMotionController(
                        scene.cameraMovement
                    )

                val cameraState =
                    cameraController.computeState(
                        sceneProgress,
                        scene.intensity
                    )

                val aiSource =
                    aiFrameSources[scene.id]

                val aiFrame =
                    aiSource?.getFrameBitmapAtSceneProgress(
                        sceneProgress,
                        sceneDuration
                    )

                val hasGeneratedVideo =
                    aiSource != null &&
                        aiGeneratedMedia[scene.id]
                            ?.mediaType ==
                        GeneratedMediaType.VIDEO

                val parallaxLayers =
                    if (aiFrame == null) {
                        listOf(
                            ParallaxLayer(
                                bitmapKey =
                                    "background_${scene.id}",
                                depthFactor = 0.3f
                            ),
                            ParallaxLayer(
                                bitmapKey =
                                    "background_${scene.id}",
                                depthFactor = 0.6f
                            ),
                            ParallaxLayer(
                                bitmapKey =
                                    "background_${scene.id}",
                                depthFactor = 1.0f
                            )
                        )
                    } else {
                        emptyList()
                    }

                val parallaxEngine =
                    ParallaxEngine(
                        parallaxLayers
                    )

                val particleSnapshots =
                    HashMap<
                        ParticleType,
                        List<Particle>
                    >()

                for (
                    (type, system)
                    in particleSystems
                ) {
                    particleSnapshots[type] =
                        system.update(
                            1f /
                                renderSettings
                                    .frameRate
                                    .toFloat(),
                            scene.intensity
                        )
                }

                val amplitude =
                    sampleAmplitude(
                        audioFeatures,
                        timeSeconds
                    )

                val backgroundKey =
                    if (
                        aiFrame == null &&
                        !hasGeneratedVideo
                    ) {
                        backgroundImagePaths[
                            scene.id
                        ]?.let {
                            "background_${scene.id}"
                        }
                    } else {
                        null
                    }

                while (
                    beatIndex < audioFeatures.beatTimestamps.size &&
                    audioFeatures.beatTimestamps[beatIndex] <= timeSeconds
                ) {
                    beatIndex++
                }

                val level = (amplitude / loudest).coerceIn(0f, 1f)
                history.copyInto(history, 1, 0, history.size - 1)
                history[0] = level

                val beatPulse =
                    if (beatIndex == 0) {
                        0f
                    } else {
                        exp(
                            -7.0 * (timeSeconds - audioFeatures.beatTimestamps[beatIndex - 1])
                        ).toFloat()
                    }

                val frameBitmap =
                    createdFrameRenderer.renderFrame(
                        scene = scene,
                        visualParameters =
                            visualParameters,
                        parallaxEngine =
                            parallaxEngine,
                        cameraState =
                            cameraState,
                        particleSnapshots =
                            particleSnapshots,
                        audioAmplitude =
                            amplitude,
                        backgroundKey =
                            backgroundKey,
                        aiFrameOverride =
                            aiFrame,
                        aiFrameIsVideo =
                            hasGeneratedVideo,
                        beat =
                            BeatState(
                                time = timeSeconds.toFloat(),
                                level = level,
                                beatPulse = beatPulse,
                                beatCount = beatIndex,
                                history = history
                            )
                    )

                val presentationTimeUs =
                    (
                        timeSeconds *
                            1_000_000
                        )
                        .toLong()

                createdEncoder.encodeFrame(
                    frameBitmap,
                    presentationTimeUs
                )

                if (
                    !frameBitmap.isRecycled
                ) {
                    frameBitmap.recycle()
                }

                if (
                    aiFrame != null &&
                    !aiFrame.isRecycled
                ) {
                    aiFrame.recycle()
                }

                onProgress(
                    RenderProgress.InProgress(
                        currentFrame =
                            frameNumber + 1,
                        totalFrames =
                            totalFrames,
                        currentSceneLabel =
                            scene.label
                    )
                )
            }

            createdEncoder.finish()

            val finalOutputFile =
                File(
                    outputDirectory,
                    "ai_music_video_$projectId.mp4"
                )

            if (finalOutputFile.exists()) {
                finalOutputFile.delete()
            }

            AudioVideoMuxer(
                videoOnlyFile =
                    tempVideoFile,
                originalAudioFilePath =
                    songFilePath,
                outputFile =
                    finalOutputFile
            ).mux()

            if (tempVideoFile.exists()) {
                tempVideoFile.delete()
            }

            if (
                !finalOutputFile.exists() ||
                finalOutputFile.length() < 1024L
            ) {
                throw IllegalStateException(
                    "Die fertige Videodatei wurde nicht korrekt erzeugt."
                )
            }

            onProgress(
                RenderProgress.Completed(
                    finalOutputFile.absolutePath
                )
            )
        } catch (
            outOfMemory: OutOfMemoryError
        ) {
            onProgress(
                RenderProgress.Failed(
                    "Nicht genügend Arbeitsspeicher zum Rendern des Videos."
                )
            )
        } catch (
            exception: Exception
        ) {
            onProgress(
                RenderProgress.Failed(
                    exception.message
                        ?: "Rendern wurde abgebrochen.",
                    exception
                )
            )
        } finally {
            aiFrameSources.values.forEach {
                it.release()
            }

            frameRenderer?.recycle()

            encoder?.releaseSafely()
        }
    }

    private fun loadAiMedia(
        aiGeneratedMedia: Map<String, SceneMediaInfo>,
        destinations: MutableMap<String, AiSceneFrameSource>
    ) {
        for (
            (sceneId, mediaInfo)
            in aiGeneratedMedia
        ) {
            if (
                mediaInfo.mediaType ==
                GeneratedMediaType.NONE
            ) {
                continue
            }

            val file =
                File(mediaInfo.filePath)

            if (
                !file.exists() ||
                !file.isFile ||
                file.length() <= 0L
            ) {
                continue
            }

            val source =
                AiSceneFrameSource(
                    filePath =
                        mediaInfo.filePath,
                    mediaType =
                        mediaInfo.mediaType,
                    outputWidth =
                        renderSettings.resolutionWidth,
                    outputHeight =
                        renderSettings.resolutionHeight,
                    offsetSeconds =
                        mediaInfo.offsetSeconds
                )

            source.prepare()

            destinations[sceneId] =
                source
        }
    }

    private fun loadBackgroundBitmaps(
        frameRenderer: SceneFrameRenderer,
        backgroundImagePaths: Map<String, String>
    ) {
        val loaded = HashMap<String, Bitmap>()

        for ((sceneId, path) in backgroundImagePaths) {
            val bitmap =
                loaded[path]
                    ?: decodeBitmapSafely(path)?.also { loaded[path] = it }
                    ?: continue

            frameRenderer.registerBitmap("background_$sceneId", bitmap)
        }
    }

    private fun decodeBitmapSafely(
        path: String
    ): Bitmap? {
        return try {
            val file =
                File(path)

            if (
                !file.exists() ||
                !file.isFile ||
                file.length() <= 0L
            ) {
                return null
            }

            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(file.absolutePath, bounds)

            val targetSize =
                maxOf(renderSettings.resolutionWidth, renderSettings.resolutionHeight)
            var sampleSize = 1
            while (maxOf(bounds.outWidth, bounds.outHeight) / (sampleSize * 2) >= targetSize) {
                sampleSize *= 2
            }

            BitmapFactory.decodeFile(
                file.absolutePath,
                BitmapFactory.Options().apply {
                    inSampleSize = sampleSize
                    inPreferredConfig =
                        Bitmap.Config.ARGB_8888
                    inScaled = false
                }
            )
        } catch (_: Exception) {
            null
        }
    }

    private fun buildParticleSystems(
        visualParameters: VisualParameters
    ): Map<ParticleType, ParticleSystem> {
        val systems =
            HashMap<
                ParticleType,
                ParticleSystem
            >()

        if (visualParameters.hasSnowParticles) {
            systems[ParticleType.SNOW] =
                ParticleSystem(
                    ParticleType.SNOW,
                    renderSettings.resolutionWidth,
                    renderSettings.resolutionHeight,
                    150
                )
        }

        if (visualParameters.hasFireParticles) {
            systems[ParticleType.FIRE] =
                ParticleSystem(
                    ParticleType.FIRE,
                    renderSettings.resolutionWidth,
                    renderSettings.resolutionHeight,
                    80
                )
        }

        if (visualParameters.hasRain) {
            systems[ParticleType.RAIN] =
                ParticleSystem(
                    ParticleType.RAIN,
                    renderSettings.resolutionWidth,
                    renderSettings.resolutionHeight,
                    200
                )
        }

        if (visualParameters.hasSmoke) {
            systems[ParticleType.SMOKE] =
                ParticleSystem(
                    ParticleType.SMOKE,
                    renderSettings.resolutionWidth,
                    renderSettings.resolutionHeight,
                    40
                )
        }

        return systems
    }

    private fun sampleAmplitude(
        audioFeatures: AudioFeatures,
        timeSeconds: Double
    ): Float {
        if (
            audioFeatures.rmsEnergyCurve.isEmpty()
        ) {
            return 0f
        }

        val duration =
            audioFeatures.durationSeconds

        if (duration <= 0.0) {
            return 0f
        }

        val normalized =
            (
                timeSeconds /
                    duration
                )
                .coerceIn(
                    0.0,
                    1.0
                )

        val index =
            (
                normalized *
                    (
                        audioFeatures
                            .rmsEnergyCurve
                            .size - 1
                    )
                )
                .toInt()
                .coerceIn(
                    0,
                    audioFeatures
                        .rmsEnergyCurve
                        .lastIndex
                )

        return audioFeatures
            .rmsEnergyCurve[index]
            .coerceIn(
                0f,
                1f
            )
    }
}

private fun VideoEncoder.releaseSafely() {
    try {
        release()
    } catch (_: Exception) {
    }
}