package com.example.aivideostudio.rico

import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/** Werte in festen Zeitschritten. */
class Track(val step: Double, val values: FloatArray) {
    fun average(from: Double, to: Double): Double {
        val a = max(0, floor(from / step).toInt())
        val b = min(values.size, ceil(to / step).toInt())
        if (b <= a) return 0.0
        var sum = 0.0
        for (i in a until b) sum += values[i]
        return sum / (b - a)
    }
}

class Footage(val duration: Double, val isImage: Boolean, val brightness: Track?, val change: Track?, val sound: Track?)

data class Clip(val source: Int, val start: Double, val duration: Double, val score: Double = 0.0)

/** Plant den Schnitt, unabhängig von Android. */
object CutPlan {

    /** Zeiträume mit Ton; kurze Pausen bleiben drin, damit keine Wörter zerhackt werden. */
    fun soundRanges(track: Track, minPause: Double = 0.45, pad: Double = 0.12): List<Pair<Double, Double>> {
        val sorted = track.values.sortedArray()
        val loud = sorted.getOrElse((sorted.size * 0.95).toInt()) { 0f }
        val limit = max(0.008, loud * 0.12)
        val end = track.values.size * track.step
        val ranges = ArrayList<Pair<Double, Double>>()
        track.values.forEachIndexed { index, value ->
            if (value < limit) return@forEachIndexed
            val from = max(0.0, index * track.step - pad)
            val to = min(end, (index + 1) * track.step + pad)
            val last = ranges.lastOrNull()
            if (last != null && from - last.second < minPause) ranges[ranges.lastIndex] = last.first to max(last.second, to)
            else ranges.add(from to to)
        }
        return ranges.filter { it.second - it.first >= 0.3 }
    }

    /** Taktzeiten aus den Lautstärke-Anstiegen (60 bis 180 Schläge je Minute). */
    fun beats(track: Track): List<Double> {
        val v = track.values
        val flux = FloatArray(v.size) { if (it == 0) 0f else max(0f, v[it] - v[it - 1]) }
        val low = (0.333 / track.step).roundToInt()
        val high = (1.0 / track.step).roundToInt()
        if (flux.size < high * 4) return emptyList()
        fun score(lag: Int): Double {
            var sum = 0.0
            for (i in lag until flux.size) sum += flux[i] * flux[i - lag]
            return sum / (flux.size - lag)
        }
        var period = low
        var best = -1.0
        for (lag in low..high) {
            val value = (score(lag) + 0.5 * score(lag * 2)) * (1 - 0.1 * (lag - low) / (high - low))
            if (value > best) { best = value; period = lag }
        }
        if (best <= 0) return emptyList()
        val phase = (0 until period).maxByOrNull { offset -> (offset until flux.size step period).sumOf { flux[it].toDouble() } } ?: 0
        val result = ArrayList<Double>()
        val slack = (period * 0.1).roundToInt()
        var at = phase
        while (at < flux.size) {
            result.add(at * track.step)
            var next = at + period
            for (i in at + period - slack..at + period + slack) {
                if (flux.getOrElse(i) { 0f } > flux.getOrElse(next) { 0f } * 1.2f) next = i
            }
            at = next
        }
        return result
    }

    /** Zerlegt die Aufnahmen in Stücke und bewertet sie. */
    fun segments(sources: List<Footage>, maxPiece: Double = 6.0): List<Clip> = sources.flatMapIndexed { source, media ->
        if (media.isImage) return@flatMapIndexed listOf(Clip(source, 0.0, 3.0, 0.5))
        val parts = max(1, ceil(media.duration / maxPiece).toInt())
        val length = media.duration / parts
        if (length < 0.8) return@flatMapIndexed emptyList()
        (0 until parts).mapNotNull { p ->
            val start = p * length
            val bright = media.brightness?.average(start, start + length) ?: 128.0
            if (bright < 16 || bright > 245) return@mapNotNull null
            // Mäßige Bewegung ist am schönsten; Stillstand und Wackeln zählen weniger.
            val move = media.change?.average(start, start + length) ?: 10.0
            val moveScore = if (move < 14) move / 14 else max(0.2, 1 - (move - 14) / 60)
            val sound = media.sound?.let { min(1.0, it.average(start, start + length) * 6) } ?: 0.0
            Clip(source, start, length, 0.6 * moveScore + 0.4 * sound)
        }
    }

    /** Beste Stücke bis zur Wunschlänge, in der ursprünglichen Reihenfolge. */
    fun pickBest(clips: List<Clip>, target: Double?): List<Clip> {
        if (target == null || target <= 0) return clips
        val chosen = ArrayList<Clip>()
        var total = 0.0
        for (clip in clips.sortedByDescending { it.score }) {
            if (total >= target - 0.5) break
            val duration = min(clip.duration, target - total)
            if (duration < 0.8) continue
            chosen.add(clip.copy(duration = duration))
            total += duration
        }
        return chosen.sortedWith(compareBy({ it.source }, { it.start }))
    }

    /** Nur die Stellen mit Ton. */
    fun withoutPauses(sources: List<Footage>): List<Clip> = sources.flatMapIndexed { source, media ->
        val ranges = media.sound?.let { soundRanges(it) }.orEmpty()
        if (ranges.isEmpty()) listOf(Clip(source, 0.0, if (media.isImage) 3.0 else media.duration, 0.5))
        else ranges.map { (a, b) -> Clip(source, a, min(b, media.duration) - a, media.sound!!.average(a, b)) }.filter { it.duration >= 0.3 }
    }

    /** Schnittpunkte auf dem Takt: laute Stellen schnell, leise ruhig. */
    fun beatGrid(beats: List<Double>, song: Track, length: Double): List<Double> {
        val total = song.average(0.0, length).takeIf { it > 0 } ?: 1.0
        val usable = beats.filter { it > 0.2 && it < length }
        val marks = arrayListOf(0.0)
        if (usable.size < 4) {
            var t = 2.5
            while (t < length) { marks.add(t); t += 2.5 }
        } else {
            val beatLength = (usable.last() - usable.first()) / (usable.size - 1)
            var i = 0
            while (i < usable.size) {
                val loud = song.average(usable[i], usable[i] + 2) / total
                val seconds = if (loud > 1.15) 1.2 else if (loud < 0.8) 4.0 else 2.4
                i += max(1, (seconds / beatLength).roundToInt())
                if (i < usable.size) marks.add(usable[i])
            }
        }
        if (length - marks.last() < 0.6 && marks.size > 1) marks.removeAt(marks.lastIndex)
        marks.add(length)
        return marks
    }

    /** Füllt jeden Abschnitt zwischen zwei Takten mit dem nächstbesten unbenutzten Material. */
    fun fillBeats(clips: List<Clip>, marks: List<Double>, sources: List<Footage>): List<Clip> {
        require(clips.isNotEmpty()) { "In den Aufnahmen wurde kein brauchbares Material gefunden." }
        val uses = IntArray(clips.size)
        var previous = -1
        return marks.zipWithNext { from, to ->
            val need = to - from
            val best = clips.indices.maxByOrNull { c ->
                val fits = if (sources[clips[c].source].isImage || clips[c].duration >= need) 3 else 0
                -uses[c] * 10 + fits + clips[c].score - if (c == previous && clips.size > 1) 100 else 0
            }!!
            val clip = clips[best]
            val media = sources[clip.source]
            uses[best]++
            previous = best
            // Reicht das Stück nicht, rückt der Anfang vor, damit der Takt exakt bleibt.
            val start = if (media.isImage) 0.0 else max(0.0, min(clip.start, media.duration - need))
            Clip(clip.source, start, if (media.isImage) need else min(need, media.duration - start), clip.score)
        }
    }

    /** Die stärksten, sich nicht überlappenden Ausschnitte eines langen Videos. */
    fun highlights(source: Int, media: Footage, length: Double, count: Int): List<Clip> {
        val sound = media.sound
        val speech = sound?.let { soundRanges(it) }.orEmpty()
        val wanted = min(length, media.duration)
        val windows = (listOf(0.0) + speech.map { it.first })
            .filter { it + wanted <= media.duration + 0.01 }
            .map { start ->
                val end = start + wanted
                val covered = speech.sumOf { (a, b) -> max(0.0, min(b, end) - max(a, start)) }
                Clip(source, start, wanted, covered / wanted + (sound?.average(start, end) ?: 0.0) * 4)
            }
        val chosen = ArrayList<Clip>()
        for (window in windows.sortedByDescending { it.score }) {
            if (chosen.size >= count) break
            if (chosen.all { window.start + window.duration <= it.start || window.start >= it.start + it.duration }) chosen.add(window)
        }
        // Am Ende nicht mitten im Satz abschneiden.
        return chosen.map { w ->
            val end = speech.lastOrNull { it.second <= w.start + w.duration && it.second >= w.start + wanted * 0.7 }?.second
            if (end != null) w.copy(duration = end - w.start) else w
        }.sortedBy { it.start }
    }
}
