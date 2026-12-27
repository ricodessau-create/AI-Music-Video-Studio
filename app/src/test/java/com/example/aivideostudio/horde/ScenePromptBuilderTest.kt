package com.example.aivideostudio.horde

import com.example.aivideostudio.comfyui.VideoSize
import com.example.aivideostudio.storyboard.StoryboardGenerator
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ScenePromptBuilderTest {

    private val description = """
        The video takes place in a Nordic world.

        The central protagonist is Freja Varg, a shieldmaiden. She has long hair. She is brave.

        The video begins with a frozen landscape.

        During the first verse, Freja walks through a forest.

        As the pre-chorus builds, soldiers appear.

        During the chorus, Freja stands on a cliff.

        The final chorus reveals the community.
    """.trimIndent()

    private val builder = ScenePromptBuilder(description, "dark fantasy", "blurry")

    private fun scene(label: String, prompt: String = "Musikvideo-Szene 1") =
        ScenePromptBuilder.SceneInput(label, prompt)

    @Test
    fun scenesFollowTheTextInOrderWithTheCharacter() {
        val prompts = builder.build(List(5) { scene("Chorus") })
        val expected = listOf("frozen landscape", "walks through a forest", "soldiers appear", "stands on a cliff", "reveals the community")
        expected.forEachIndexed { index, text -> assertTrue(prompts[index].contains(text)) }
        assertTrue(prompts.all { it.contains("Freja Varg") && it.contains("### blurry") })
    }

    @Test
    fun videoScenesWithTheSameTextGetDifferentShots() {
        val prompts = builder.videoPrompts(List(15) { scene("Verse") })
        assertEquals(prompts.size, prompts.distinct().size)
    }

    @Test
    fun noSceneIsLongerThanAClip() {
        val bars = List(200) { it * 1.86 }
        val cuts = StoryboardGenerator.boundaries(270.0, bars, 5.0)
        val lengths = cuts.zipWithNext { a, b -> b - a }
        assertTrue(lengths.all { it <= 5.0001 && it >= 1.999 })
        assertTrue(lengths.all { VideoSize.framesFor(it) / VideoSize.FPS.toDouble() >= it - 0.001 })
    }

    @Test
    fun ownScenePromptWins() {
        val prompts = builder.build(listOf(scene("Verse", "a raven on a stone")))
        assertTrue(prompts[0].contains("a raven on a stone"))
    }

    @Test
    fun longSongsStayWithinImageLimit() {
        val labels = listOf("Intro", "Verse", "Pre-Chorus", "Chorus", "Outro")
        val scenes = List(45) { scene(labels[it * labels.size / 45]) }
        val prompts = builder.build(scenes)
        assertEquals(45, prompts.size)
        assertTrue(prompts.distinct().size <= 14)
    }

    @Test
    fun manyOwnPromptsAreCapped() {
        val scenes = List(45) { scene("Verse", "own prompt $it") }
        assertTrue(builder.build(scenes).distinct().size <= 14)
    }

    @Test
    fun imageSizeFollowsAspectRatio() {
        assertEquals(1024 to 576, AiHordeSceneGenerator.imageSize(1920, 1080))
        assertEquals(576 to 1024, AiHordeSceneGenerator.imageSize(1080, 1920))
        assertEquals(768 to 768, AiHordeSceneGenerator.imageSize(1080, 1080))
    }
}
