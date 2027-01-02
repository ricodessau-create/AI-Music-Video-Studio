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

class RicoMoreTest {
    @Test fun aendert_szenen_nur_mit_nummer_und_text() {
        assertEquals(RicoAction(Step.SCENE, "Ok", "A wolf howls.", number = 3), RicoTalk.parse("{\"action\":\"scene\",\"say\":\"Ok\",\"number\":3,\"text\":\"A wolf howls.\"}"))
        assertEquals(Step.ANSWER, RicoTalk.parse("{\"action\":\"scene\",\"say\":\"Ok\",\"text\":\"A wolf\"}").step)
        assertEquals(Step.ANSWER, RicoTalk.parse("{\"action\":\"redo\",\"say\":\"Welche?\"}").step)
        assertEquals("lustig", RicoTalk.parse("{\"action\":\"cut\",\"say\":\"\",\"wish\":\"lustig\"}").wish)
    }

    @Test fun langes_drehbuch_passt_ins_gedaechtnis() {
        val state = RicoTalk.project("Saat", List(70) { "Wide shot of Freja at the fjord ".repeat(10) })
        assertTrue(state.length < 3600 && "\n70. " in state)
        assertTrue("no project open" in RicoTalk.state(0, false, false))
    }

    @Test fun liest_noten_und_reihenfolge() {
        assertEquals(0.7, Judge.parseRating("7")!!, 0.0); assertEquals(1.0, Judge.parseRating("Rating: 10/10")!!, 0.0)
        assertEquals(null, Judge.parseRating("gut"))
        assertEquals(listOf(2, 0, 1, 3), Judge.parseOrder("3, 1, 3, 9, 2", 4))
    }

    @Test fun rechnet_ton_um() {
        val pcm = Judge.to16k(FloatArray(48_000) { 0.5f }, 48_000)
        assertEquals(32_000, pcm.size)
        val value = (pcm[100].toInt() and 255) or (pcm[101].toInt() shl 8)
        assertEquals(16383, value)
        assertEquals(32_000, Judge.to16k(FloatArray(8_000) { 0f }, 8_000).size)
    }

    @Test fun findet_nur_gueltige_updates() {
        val hash = "a".repeat(64)
        fun list(version: String, file: String = "Music.apk", sha: String = hash, app: String = "music-video-studio") =
            "[{\"app\":\"video-studio\",\"system\":\"win\",\"version\":\"9\"},{\"app\":\"$app\",\"system\":\"android\",\"version\":\"$version\",\"datei\":\"$file\",\"sha256\":\"$sha\",\"groesse\":12}]"
        assertEquals(AppUpdate("1.10.0", "Music.apk", 12, hash), UpdateList.find(list("1.10.0"), "1.9.3"))
        assertEquals(null, UpdateList.find(list("1.5.0"), "1.5.0"))
        assertEquals(null, UpdateList.find(list("1.6.0", file = "../x.apk"), "1.5.0"))
        assertEquals(null, UpdateList.find(list("1.6.0", sha = "kurz"), "1.5.0"))
        assertEquals(null, UpdateList.find(list("1.6.0", app = "anders"), "1.5.0"))
        assertFalse(UpdateList.newer("neu", "1.0"))
    }
}

class RicoSchemaTest {
    @Test fun jeder_schritt_hat_seine_pflichtangaben() {
        val schema = RicoTalk.SCHEMA.toString()
        Step.entries.forEach { assertTrue(it.key, "{\"const\":\"${it.key}\"}" in schema) }
        assertTrue("\"required\":[\"action\",\"say\",\"number\",\"text\"]" in schema)
    }
}

class RicoCheckTest {
    @Test fun plaudern_wird_nicht_vorgelesen() {
        val talk = RicoAction(Step.SPEAK, "Erzähl mal.", "Erzähl mal.")
        assertEquals(Step.ANSWER, RicoTalk.check(talk, "Ich hatte einen miesen Tag").step)
        assertEquals(Step.SPEAK, RicoTalk.check(talk, "Sprich mit meiner Stimme: Erzähl mal.").step)
        assertEquals(Step.ANSWER, RicoTalk.check(RicoAction(Step.PROJECTS, "Welches?", "Welches?"), "Hm").step)
        assertEquals(RicoAction(Step.PROJECTS, "Keins."), RicoTalk.check(RicoAction(Step.PROJECTS, "Keins.", "Keins."), "Zeig meine Projekte"))
        assertEquals(Step.PROJECTS, RicoTalk.check(RicoAction(Step.PROJECTS, "Klar", "Saat"), "Öffne Saat").step)
    }
}

class RicoFillTest {
    private fun cut(message: String) = RicoTalk.check(RicoAction(Step.CUT), message)
    @Test fun ergaenzt_was_rico_vergisst() {
        val upright = cut("Schneide die Pausen raus und mach es hochkant")
        assertEquals("9:16", upright.format); assertTrue(upright.removePauses); assertEquals("", upright.wish)
        val dog = cut("Schneide mir ein 30 Sekunden Video und nimm vor allem die lustigen Szenen mit dem Hund")
        assertEquals(30, dog.length); assertTrue("Hund" in dog.wish)
        assertEquals(RicoAction(Step.CUT, length = 20), cut("Mach ein kurzes Video, 20 Sekunden"))
        assertEquals(RicoAction(Step.CUT), cut("Schneide alles zusammen"))
        assertEquals(60, RicoTalk.check(RicoAction(Step.CUT, length = 60), "nimm 20 Sekunden").length)
    }
}

class RicoRecentTest {
    @Test fun anfang_bleibt_ueber_mehrere_nachrichten_gleich() {
        assertEquals((1..12).toList(), RicoTalk.recent((1..12).toList()))
        val starts = (13..40).map { RicoTalk.recent((1..it).toList()).also { kept -> assertTrue(kept.size in 5..12); assertEquals(it, kept.last()) }.first() }
        assertEquals(listOf(9, 17, 25, 33), starts.distinct())
    }
}
