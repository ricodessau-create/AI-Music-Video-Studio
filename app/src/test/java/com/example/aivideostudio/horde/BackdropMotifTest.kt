package com.example.aivideostudio.horde

import com.example.aivideostudio.render.BackdropMotif
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class BackdropMotifTest {

    @Test
    fun motifFollowsTheSceneText() {
        assertEquals(BackdropMotif.FOREST, BackdropMotif.from("Freja walks through a snow-covered forest"))
        assertEquals(BackdropMotif.FORTRESS, BackdropMotif.from("an enormous wooden fortress gate"))
        assertEquals(BackdropMotif.SHIELDWALL, BackdropMotif.from("A massive shieldwall rises"))
        assertEquals(BackdropMotif.MOUNTAINS, BackdropMotif.from("ancient snow-covered mountains"))
        assertEquals(BackdropMotif.COAST, BackdropMotif.from("stormy coastlines"))
    }

    @Test
    fun unrelatedTextKeepsTheRotation() {
        assertNull(BackdropMotif.from("neon city research, seamless"))
    }
}
