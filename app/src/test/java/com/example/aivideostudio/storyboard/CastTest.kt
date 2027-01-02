package com.example.aivideostudio.storyboard

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CastTest {
    private val people = Cast.parse(
        "Egill: strong male singer, dark beard.\nFreja: female singer, silver hair.\n" +
            "Hrafn: violinist, long braids. Skarphedin: guitarist, grey guitar.\nKormak: drummer, grey beard. Gisli: bassist, wooden bass"
    )

    private fun shot(text: String, sings: Boolean) = Cast.assign(Shot("s", 0.0, 4.0, text, sings, "sheet.png"), people)

    @Test
    fun oneLinePerPicture() {
        assertEquals(listOf("Egill", "Freja", "Hrafn", "Skarphedin", "Kormak", "Gisli"), people.map { it.name })
        assertEquals(listOf<Int?>(0, 1, 2, 2, 3, 3), people.map { it.image })
        assertEquals("violinist, long braids", people[2].description)
        assertTrue(Cast.parse("Links: Sängerin, rote Haare. Rechts: Chor").isEmpty())
    }

    @Test
    fun onlyTheNamedSingerSings() {
        val shot = shot("Close-up, Freja sings while Skarphedin plays behind her", true)
        assertEquals(listOf("Freja"), shot.people.map { it.name })
        assertEquals(listOf(1), shot.imageParts)
        val text = Takes.prompt(Take(listOf(shot)), "", "", "")
        assertTrue(text.contains("Only Freja sings"))
        assertFalse(text.contains("Egill"))
    }

    @Test
    fun theGuitaristNeverSings() {
        val shot = shot("Low angle, Skarphedin sings in a ring of fire", true)
        assertFalse(shot.sings)
        assertFalse(shot.text.contains("sings"))
        assertEquals(listOf(2), shot.imageParts)
        assertTrue(Takes.prompt(Take(listOf(shot)), "", "", "").contains("all mouths stay closed"))
    }

    @Test
    fun withoutNamesNobodyIsShown() {
        val shot = shot("Masked lords curse at a long table", false)
        assertEquals(emptyList<Int>(), shot.imageParts)
        assertEquals(6, shot("The whole band stands behind shields", false).people.size)
    }

    @Test
    fun theSingerClosestToTheVerbWins() {
        assertEquals("Egill", shot("Freja watches as Egill sings", true).people.single().name)
    }

    @Test
    fun oldDescriptionsStillWork() {
        val plain = Shot("s", 0.0, 4.0, "She sings", true, "sheet.png")
        assertEquals(plain, Cast.assign(plain, emptyList()))
    }
}
