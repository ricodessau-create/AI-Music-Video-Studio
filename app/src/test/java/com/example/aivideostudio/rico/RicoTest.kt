package com.example.aivideostudio.rico

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import kotlin.random.Random

class RicoTest {
    @Test fun versteht_schnittauftrag() {
        val a = RicoTalk.parse("Klar: {\"action\":\"cut\",\"say\":\"Mach ich.\",\"mode\":\"shorts\",\"length\":20,\"format\":\"9:16\",\"count\":9}")
        assertEquals(RicoAction(Step.CUT, "Mach ich.", mode = CutMode.SHORTS, length = 20, format = "9:16", count = 5), a)
    }

    @Test fun faellt_auf_gespraech_zurueck() {
        assertEquals(Step.ANSWER, RicoTalk.parse("Hallo Rico").step)
        assertEquals("Hallo Rico", RicoTalk.parse("Hallo Rico").say)
        assertEquals("Was denn?", RicoTalk.parse("{\"action\":\"speak\",\"say\":\"Was denn?\"}").say)
        assertEquals(Step.ANSWER, RicoTalk.parse("{\"action\":\"hack\",\"say\":\"x\"}").step)
        assertEquals("Abgeschnitten", RicoTalk.parse("{\"action\":\"answer\",\"say\":\"Abgeschnitten}").say.removeSuffix("}"))
    }

    @Test fun liest_halbe_antworten_mit() {
        assertEquals("", RicoTalk.partialSay("{\"action\":\"ans"))
        assertEquals("Moin \"Rico\"\nä", RicoTalk.partialSay("{\"action\":\"answer\", \"say\": \"Moin \\\"Rico\\\"\\n\\u00e4"))
        assertEquals("Hi", RicoTalk.partialSay("{\"say\":\"Hi\\"))
        assertEquals("Hi", RicoTalk.partialSay("{\"say\":\"Hi\\u00"))
    }

    @Test fun versteht_befehle_ohne_modell() {
        val a = RicoTalk.local("Schneide ein Video mit 30 Sekunden hochkant ohne Pausen")
        assertEquals(Step.CUT, a.step); assertEquals(30, a.length); assertEquals("9:16", a.format); assertTrue(a.removePauses)
        assertEquals(CutMode.MUSIC, RicoTalk.local("Musikvideo im Takt").mode)
        assertEquals(Step.FORGET_VOICE, RicoTalk.local("Vergiss meine Stimme").step)
        assertEquals(Step.VOICE, RicoTalk.local("Klone meine Stimme").step)
        assertEquals(Step.ANSWER, RicoTalk.local("Wie geht es dir").step)
    }

    private fun track(seconds: Double, value: (Double) -> Float) = Track(0.01, FloatArray((seconds * 100).toInt()) { value(it * 0.01) })

    @Test fun findet_den_takt() {
        val song = track(30.0) { if (it % 0.5 < 0.05) 0.8f else 0.1f }
        val beats = CutPlan.beats(song)
        val gaps = beats.zipWithNext { a, b -> b - a }
        assertTrue(gaps.all { abs(it - 0.5) < 0.03 })
        val marks = CutPlan.beatGrid(beats, song, 30.0)
        assertEquals(0.0, marks.first(), 0.0); assertEquals(30.0, marks.last(), 0.0)
        assertTrue(marks.zipWithNext().all { (a, b) -> b > a })
    }

    @Test fun musikvideo_ist_genau_so_lang_wie_das_lied() {
        val sources = listOf(Footage(20.0, false, null, null, null), Footage(0.0, true, null, null, null))
        val marks = listOf(0.0, 2.0, 4.0, 8.0, 12.0)
        val clips = CutPlan.fillBeats(CutPlan.segments(sources), marks, sources)
        assertEquals(12.0, clips.sumOf { it.duration }, 1e-6)
        assertTrue(clips.zipWithNext().all { (a, b) -> a != b })
        clips.filter { it.source == 0 }.forEach { assertTrue(it.start >= 0 && it.start + it.duration <= 20.0001) }
    }

    @Test fun entfernt_pausen_und_waehlt_laenge() {
        val sound = track(10.0) { if (it < 3 || it > 6) 0.5f else 0f }
        val clips = CutPlan.withoutPauses(listOf(Footage(10.0, false, null, null, sound)))
        assertEquals(2, clips.size)
        assertEquals(7.2, clips.sumOf { it.duration }, 0.2)
        val best = CutPlan.pickBest(CutPlan.segments(listOf(Footage(60.0, false, null, null, null))), 15.0)
        assertEquals(15.0, best.sumOf { it.duration }, 0.6)
    }

    @Test fun shorts_ueberlappen_nicht() {
        val sound = track(120.0) { if (it % 12 < 10) 0.4f else 0f }
        val shorts = CutPlan.highlights(0, Footage(120.0, false, null, null, sound), 20.0, 3)
        assertEquals(3, shorts.size)
        assertTrue(shorts.zipWithNext().all { (a, b) -> a.start + a.duration <= b.start })
        assertEquals(1, CutPlan.highlights(0, Footage(8.0, false, null, null, null), 20.0, 3).size)
    }

    @Test fun stimme_nur_mit_einwilligung() {
        val reading = VoiceText.reading(Random(1))
        assertTrue(reading.text.startsWith(VoiceText.CONSENT))
        assertTrue(VoiceText.matches(reading.text.uppercase(), reading))
        assertFalse(VoiceText.matches("Ich lese hier etwas ganz anderes vor", reading))
        assertFalse(VoiceText.matches(reading.text.replace(reading.words[0], "").replace(reading.words[1], ""), reading))
    }
}
