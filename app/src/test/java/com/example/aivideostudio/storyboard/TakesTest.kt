package com.example.aivideostudio.storyboard

import com.example.aivideostudio.comfyui.Ltx
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TakesTest {

    private fun shot(id: Int, start: Double, end: Double, sings: Boolean = false, image: String? = "sheet.png") =
        Shot("s$id", start, end, "Close-up of the singer number $id", sings, image)

    @Test
    fun neighboursAreGroupedUpToTheLimit() {
        val takes = Takes.group(List(7) { shot(it, it * 4.0, it * 4.0 + 4.0) }, Ltx.MAX_SECONDS)
        assertEquals(listOf(3, 3, 1), takes.map { it.shots.size })
        assertTrue(takes.all { it.durationSeconds <= Ltx.MAX_SECONDS })
    }

    @Test
    fun atMostFourShotsPerTake() {
        val takes = Takes.group(List(5) { shot(it, it * 2.0, it * 2.0 + 2.0) }, Ltx.MAX_SECONDS)
        assertEquals(listOf(4, 1), takes.map { it.shots.size })
    }

    @Test
    fun gapsAndOtherImagesStartANewTake() {
        val takes = Takes.group(
            listOf(shot(0, 0.0, 3.0), shot(1, 6.0, 9.0), shot(2, 9.0, 12.0, image = "other.png")), Ltx.MAX_SECONDS
        )
        assertEquals(3, takes.size)
    }

    @Test
    fun everySceneFindsItsPlaceInTheTake() {
        val take = Take(listOf(shot(0, 61.234, 65.0), shot(1, 65.0, 69.0)))
        val path = "/data/x/" + Takes.fileName(take, "abc")
        assertEquals(0.0, Takes.offsetSeconds(path, 61.234), 0.001)
        assertEquals(3.766, Takes.offsetSeconds(path, 65.0), 0.001)
        assertEquals(0.0, Takes.offsetSeconds("/data/x/1234_clip.mp4", 65.0), 0.0)
    }

    @Test
    fun promptDescribesCutsCastAndSinging() {
        val take = Take(listOf(shot(1, 0.0, 4.0, sings = true), shot(2, 4.0, 8.0)))
        val text = Takes.prompt(take, "Left: a singer", "A dark stage", "cinematic")
        assertTrue(text.contains("from left to right: Left: a singer."))
        assertEquals(1, Regex("A hard cut transitions").findAll(text).count())
        assertEquals(1, Regex("performs on camera").findAll(text).count())
        assertEquals(1, Regex("Nobody sings").findAll(text).count())
        assertFalse(Takes.prompt(Take(listOf(shot(1, 0.0, 4.0, image = null))), "A singer", "", "").contains("sheet"))
    }

    @Test
    fun framesFitTheModelAndCoverTheScene() {
        for (seconds in listOf(1.0, 2.3, 5.0, 11.7, 15.0)) {
            val frames = Ltx.framesFor(seconds)
            assertEquals(1, frames % 8)
            assertTrue(frames / 24.0 >= seconds)
        }
        assertEquals(361, Ltx.framesFor(40.0))
    }

    @Test
    fun allLinksInTheWorkflowPointToExistingNodes() {
        for (sheet in listOf("sheet.png", null)) for (fullHd in listOf(true, false)) {
            val nodes = Json.parseToJsonElement(
                Ltx.workflow("a \"wolf\"", "blurry", sheet, "song.mp3", 12.5, 1024, 576, 121, 7L, fullHd)
            ).jsonObject
            for ((_, node) in nodes) for (input in node.jsonObject.getValue("inputs").jsonObject.values) {
                if (input is JsonArray) assertTrue(input[0].jsonPrimitive.content in nodes)
            }
        }
    }

    @Test
    fun directorKeepsTheLocation() {
        val section = LyricSection("Strophe 1", listOf("Zeile"))
        val text = Director.instruction("idea", section, 3, emptyList(), SceneWorld("singer", "dark stage"))
        assertTrue(text.contains("dark stage"))
        assertTrue(text.contains("sings with an open mouth"))
        assertFalse(Director.instruction("idea", section, 3, emptyList()).contains("one location"))
    }
}
