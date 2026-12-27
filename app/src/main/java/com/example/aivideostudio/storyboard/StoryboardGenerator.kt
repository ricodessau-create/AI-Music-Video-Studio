package com.example.aivideostudio.storyboard

import com.example.aivideostudio.audio.AudioFeatures
import com.example.aivideostudio.audio.SongGenre
import com.example.aivideostudio.horde.ScenePromptBuilder
import java.util.UUID
import kotlin.math.max

class StoryboardGenerator {

    fun generate(
        projectId: String,
        audioFeatures: AudioFeatures,
        visualParameters: VisualParameters,
        basePrompt: String,
        globalVisualStyle: String = "",
        genre: SongGenre? = null
    ): List<GeneratedScene> {
        if (audioFeatures.durationSeconds <= 0.0) {
            return emptyList()
        }

        val boundaries = buildSceneBoundaries(
            audioFeatures = audioFeatures,
            targetSceneDurationSeconds = 5.0
        )

        if (boundaries.size < 2) {
            return emptyList()
        }

        val scenes = ArrayList<GeneratedScene>()

        for (index in 0 until boundaries.size - 1) {
            val startTime = boundaries[index]
            val endTime = boundaries[index + 1]

            if (endTime <= startTime) {
                continue
            }

            val label = determineSectionLabel(
                index = index,
                totalScenes = boundaries.size - 1,
                audioFeatures = audioFeatures
            )

            val intensity = calculateIntensity(
                startTime = startTime,
                endTime = endTime,
                audioFeatures = audioFeatures
            )

            scenes.add(
                GeneratedScene(
                    id = UUID.randomUUID().toString(),
                    orderIndex = index,
                    label = label,
                    startTimeSeconds = startTime,
                    endTimeSeconds = endTime,
                    prompt = "",
                    cameraMovement = determineCameraMovement(
                        sceneIndex = index,
                        intensity = intensity
                    ),
                    transitionType = determineTransitionType(
                        sceneIndex = index,
                        totalScenes = boundaries.size - 1
                    ),
                    effects = determineEffects(
                        visualParameters = visualParameters,
                        intensity = intensity
                    ),
                    intensity = intensity,
                    seed = createSeed(
                        projectId = projectId,
                        sceneIndex = index
                    )
                )
            )
        }

        if (scenes.isEmpty()) {
            return scenes
        }

        val lastIndex = scenes.lastIndex
        val lastScene = scenes[lastIndex]

        if (lastScene.label != "Outro") {
            scenes[lastIndex] = lastScene.copy(
                label = "Outro"
            )
        }

        // Jede Szene bekommt nur den passenden Absatz der Beschreibung.
        val texts = ScenePromptBuilder(basePrompt, "", "")
            .actions(scenes.map { ScenePromptBuilder.SceneInput(it.label, "") })

        return scenes.mapIndexed { index, scene -> scene.copy(prompt = texts[index]) }
    }

    private fun buildSceneBoundaries(
        audioFeatures: AudioFeatures,
        targetSceneDurationSeconds: Double
    ): List<Double> = boundaries(
        audioFeatures.durationSeconds,
        audioFeatures.barTimestamps,
        targetSceneDurationSeconds
    )

    private fun determineSectionLabel(
        index: Int,
        totalScenes: Int,
        audioFeatures: AudioFeatures
    ): String {
        if (totalScenes <= 1) {
            return "Outro"
        }

        if (index == 0) {
            return "Intro"
        }

        if (index == totalScenes - 1) {
            return "Outro"
        }

        val scenePosition = index.toFloat() / totalScenes.toFloat()

        if (audioFeatures.intenseSections.isNotEmpty()) {
            val midpoint = indexPosition(
                index = index,
                totalScenes = totalScenes,
                duration = audioFeatures.durationSeconds
            )

            val intense = audioFeatures.intenseSections.any {
                midpoint in it
            }

            if (intense) {
                return "Chorus"
            }
        }

        return when {
            scenePosition < 0.25f -> "Verse"
            scenePosition < 0.35f -> "Pre-Chorus"
            scenePosition < 0.65f -> "Chorus"
            scenePosition < 0.8f -> "Verse"
            scenePosition < 0.92f -> "Breakdown"
            else -> "Outro"
        }
    }

    private fun indexPosition(
        index: Int,
        totalScenes: Int,
        duration: Double
    ): Double {
        if (totalScenes <= 0) {
            return 0.0
        }

        return (
            index.toDouble() /
                totalScenes.toDouble()
            ) * duration
    }

    private fun calculateIntensity(
        startTime: Double,
        endTime: Double,
        audioFeatures: AudioFeatures
    ): Float {
        if (audioFeatures.rmsEnergyCurve.isEmpty()) {
            return 0.5f
        }

        val duration = audioFeatures.durationSeconds

        if (duration <= 0.0) {
            return 0.5f
        }

        val startIndex = (
            startTime /
                duration *
                audioFeatures.rmsEnergyCurve.size
            ).toInt().coerceIn(
                0,
                audioFeatures.rmsEnergyCurve.lastIndex
            )

        val endIndex = (
            endTime /
                duration *
                audioFeatures.rmsEnergyCurve.size
            ).toInt().coerceIn(
                startIndex,
                audioFeatures.rmsEnergyCurve.lastIndex
            )

        var total = 0.0
        var count = 0

        for (index in startIndex..endIndex) {
            total += audioFeatures.rmsEnergyCurve[index].toDouble()
            count++
        }

        if (count == 0) {
            return 0.5f
        }

        val average = (
            total /
                count.toDouble()
        ).toFloat()

        val maxEnergy = audioFeatures.rmsEnergyCurve
            .maxOrNull()
            ?.coerceAtLeast(0.0001f)
            ?: 1f

        return (
            average /
                maxEnergy
            ).coerceIn(0f, 1f)
    }

    private fun determineCameraMovement(
        sceneIndex: Int,
        intensity: Float
    ): String {
        return when {
            intensity >= 0.8f && sceneIndex % 3 == 0 ->
                "dynamic_push_in"

            intensity >= 0.65f && sceneIndex % 3 == 1 ->
                "slow_orbit"

            intensity >= 0.5f ->
                "slow_dolly"

            sceneIndex % 2 == 0 ->
                "slow_zoom"

            else ->
                "static_with_parallax"
        }
    }

    private fun determineTransitionType(
        sceneIndex: Int,
        totalScenes: Int
    ): String {
        if (sceneIndex == 0) {
            return "fade_in"
        }

        if (sceneIndex == totalScenes - 1) {
            return "fade_out"
        }

        return when (sceneIndex % 3) {
            0 -> "cross_fade"
            1 -> "cut"
            else -> "cross_fade"
        }
    }

    private fun determineEffects(
        visualParameters: VisualParameters,
        intensity: Float
    ): List<String> {
        val effects = ArrayList<String>()

        if (visualParameters.hasSnowParticles) {
            effects.add("snow")
        }

        if (visualParameters.hasFireParticles) {
            effects.add("fire")
        }

        if (visualParameters.hasRain) {
            effects.add("rain")
        }

        if (visualParameters.hasSmoke) {
            effects.add("smoke")
        }

        if (intensity >= 0.75f) {
            effects.add("light_flicker")
        }

        return effects
    }

    private fun createSeed(
        projectId: String,
        sceneIndex: Int
    ): Long {
        val hash = projectId.hashCode().toLong()

        return max(
            1L,
            hash * 31L + sceneIndex.toLong()
        )
    }

    companion object {
        private const val MIN_SCENE_SECONDS = 2.0

        /** Schnitte möglichst auf Taktanfängen; keine Szene ist länger als [maxSeconds]. */
        fun boundaries(duration: Double, bars: List<Double>, maxSeconds: Double): List<Double> {
            val result = arrayListOf(0.0)
            var last = 0.0
            while (duration - last > maxSeconds) {
                val latest = minOf(last + maxSeconds, duration - MIN_SCENE_SECONDS)
                val bar = bars.filter { it >= last + MIN_SCENE_SECONDS && it <= latest }.maxOrNull()
                last = bar ?: latest
                result.add(last)
            }
            result.add(duration)
            return result
        }
    }
}
