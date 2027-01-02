package com.example.aivideostudio.render

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CutOutTest {
    private val white = 0xFFFFFFFF.toInt()
    private val dark = 0xFF332211.toInt()
    private val w = 200
    private val h = 100

    /** Hohe Figur bei x 60..79 und ein niedriger Wolf mit Abstand daneben. */
    private fun picture() = IntArray(w * h) { i ->
        val x = i % w
        val y = i / w
        if (x in 60..79 && y in 5..94 || x in 110..150 && y in 50..94) dark else white
    }

    @Test
    fun whiteSurroundingsAreRecognised() {
        assertTrue(CutOut.isPlain(picture(), w, h))
        assertTrue(CutOut.isPlain(IntArray(w * h), w, h))
        assertFalse(CutOut.isPlain(IntArray(w * h) { dark }, w, h))
    }

    @Test
    fun onlyTheOuterWhiteDisappears() {
        val pixels = picture()
        pixels[50 * w + 70] = white
        CutOut.removeBackground(pixels, w, h)
        assertEquals(0, pixels[0])
        assertEquals(white, pixels[50 * w + 70])
        assertEquals(dark, pixels[30 * w + 70])
    }

    @Test
    fun enclosedGapsDisappearToo() {
        val pixels = picture()
        for (y in 40..49) for (x in 66..72) pixels[y * w + x] = white
        CutOut.removeBackground(pixels, w, h)
        assertEquals(0, pixels[45 * w + 69])
    }

    @Test
    fun portraitShowsTheHeadOfTheFirstFigure() {
        val pixels = picture()
        CutOut.removeBackground(pixels, w, h)
        val crop = CutOut.portrait(pixels, w, h, 16f / 9f)!!
        assertEquals(69.5f, crop.left + crop.width / 2f, 1f)
        assertTrue(crop.top < 5f)
        assertTrue(crop.height < 50f)
        assertEquals(16f / 9f, crop.width / crop.height, 0.01f)
    }

    @Test
    fun emptyPictureHasNoPortrait() {
        assertEquals(null, CutOut.portrait(IntArray(w * h), w, h, 1f))
    }

    @Test
    fun findsThePicturesOnTheSheet() {
        val width = 10 + 32 + 20 + 32 + 5
        val dark = 0xFF202020.toInt()
        val row = IntArray(width) { x -> if (x in 10..41 || x in 62..93) -1 else dark }
        val parts = CutOut.sheetParts(row + row, width, 2)
        assertEquals(listOf(0..9, 42..61, 94..98), parts)
        assertEquals(1, CutOut.sheetParts(IntArray(40) { dark }, 20, 2).size)
    }
}
