package com.example.aivideostudio.storyboard

import com.example.aivideostudio.comfyui.ComfyUiHistory
import com.example.aivideostudio.comfyui.DirectorWorkflows
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DirectorTest {
    private val sections = Lyrics.parse(
        "[Intro]\n[Strophe 1]\nAus Eis und Wind, aus der Tiefe der Nacht\nist der Ruf der Wölfin im Sturm erwacht\n" +
            "[Refrain]\nIch bin Freja Varg, der Schildwall mein Heim\nMein Wort ist die Axt, meine Stimme der Stein"
    )

    @Test
    fun parsesSections() {
        assertEquals(listOf("Intro", "Strophe 1", "Refrain"), sections.map { it.name })
        assertTrue(sections[2].isChorus)
    }

    @Test
    fun alignsSectionsToWhatWasHeard() {
        val heard = listOf(
            "-", "-", "-",
            "aus Eis und Wind aus der Tiefe", "ist der Ruf der Wölfin im Sturm",
            "-",
            "ich bin Freja Varg der Schildwall", "mein Wort ist die Axt"
        )
        assertEquals(listOf(0.0, 18.0, 36.0), LyricAligner.sectionStarts(sections, heard, 6.0))
    }

    @Test
    fun keepsOrderWhenNothingIsUnderstood() {
        val starts = LyricAligner.sectionStarts(sections, List(10) { "" }, 6.0)
        assertEquals(starts.sorted(), starts)
        assertEquals(0.0, starts[0], 0.0)
    }

    @Test
    fun alwaysDeliversRequestedNumberOfShots() {
        val shots = Director.parse("Here:\n1. Wide shot of a woman walking through deep snow at night\n", 3)
        assertEquals(3, shots.size)
        assertEquals("Wide shot of a woman walking through deep snow at night", shots[0])
        assertEquals(3, shots.distinct().size)
    }

    @Test
    fun readsTextFromHistory() {
        val body = """{"a":{"status":{"status_str":"success"},"outputs":{"5":{"text":["Hallo"]}}}}"""
        assertEquals("Hallo", ComfyUiHistory.parseText(body, "a"))
        assertNull(ComfyUiHistory.parseText("{}", "a"))
    }

    @Test
    fun buildsListeningWorkflow() {
        val json = DirectorWorkflows.listen("song.mp3", 6.0, 6.0)
        assertTrue(json.contains("TrimAudioDuration") && json.contains("\"audio\":[\"3\",0]"))
    }
}
