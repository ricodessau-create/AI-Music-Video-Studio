package com.example.aivideostudio.render

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.Shader
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.sin
import kotlin.random.Random

/** Audiowerte für genau einen Frame. Alle Werte außer time liegen zwischen 0 und 1. */
data class BeatState(
    val time: Float,
    val level: Float,
    val beatPulse: Float,
    val beatCount: Int,
    val history: FloatArray
)

/**
 * Prozeduraler Hintergrund für Szenen ohne Bild. Drei Motive wechseln sich
 * pro Szene ab: Berglandschaft, Tunnel und Bühnenlicht.
 */
class ProceduralBackdrop(
    private val width: Int,
    private val height: Int
) {
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val path = Path()
    private val w = width.toFloat()
    private val h = height.toFloat()
    private val unit = minOf(width, height) / 100f

    fun draw(canvas: Canvas, paletteKey: String, sceneIndex: Int, seed: Long, beat: BeatState) {
        val hue = baseHue(paletteKey) + (sceneIndex % 4) * 14f
        drawSky(canvas, hue, beat)
        when (sceneIndex % 3) {
            0 -> drawLandscape(canvas, hue, seed, beat)
            1 -> drawTunnel(canvas, hue, beat)
            else -> drawStage(canvas, hue, beat)
        }
        drawEqualizer(canvas, hue, beat)
    }

    fun drawRain(canvas: Canvas, time: Float) {
        val random = Random(7)
        stroke.shader = null
        stroke.color = Color.argb(110, 170, 200, 240)
        stroke.strokeWidth = unit * 0.2f
        repeat(160) {
            val x = random.nextFloat() * w * 1.2f
            val speed = h * (1.2f + random.nextFloat())
            val y = (random.nextFloat() * h + time * speed) % h
            canvas.drawLine(x, y, x - unit, y + unit * 5f, stroke)
        }
    }

    fun drawLightning(canvas: Canvas, beat: BeatState) {
        // Nur auf jedem achten Beat und nur ganz kurz.
        if (beat.beatCount % 8 != 0 || beat.beatPulse < 0.55f) return
        val random = Random(beat.beatCount)
        var x = w * (0.15f + random.nextFloat() * 0.7f)
        var y = 0f
        path.reset()
        path.moveTo(x, y)
        while (y < h * 0.65f) {
            x += (random.nextFloat() - 0.5f) * unit * 14f
            y += unit * (4f + random.nextFloat() * 6f)
            path.lineTo(x, y)
        }
        stroke.color = Color.argb((220 * beat.beatPulse).toInt(), 220, 230, 255)
        stroke.strokeWidth = unit * 0.6f
        canvas.drawPath(path, stroke)
        canvas.drawColor(Color.argb((50 * beat.beatPulse).toInt(), 200, 215, 255))
    }

    private fun baseHue(paletteKey: String): Float = when {
        paletteKey.startsWith("frozen") -> 200f
        paletteKey.startsWith("infernal") -> 8f
        paletteKey.startsWith("gothic") -> 275f
        else -> 235f
    }

    private fun hsv(hue: Float, saturation: Float, value: Float, alpha: Int = 255): Int =
        Color.HSVToColor(
            alpha.coerceIn(0, 255),
            floatArrayOf((hue + 360f) % 360f, saturation.coerceIn(0f, 1f), value.coerceIn(0f, 1f))
        )

    private fun glow(canvas: Canvas, x: Float, y: Float, radius: Float, color: Int) {
        if (radius <= 0f) return
        fill.shader = RadialGradient(x, y, radius, color, color and 0x00FFFFFF, Shader.TileMode.CLAMP)
        canvas.drawCircle(x, y, radius, fill)
        fill.shader = null
    }

    private fun drawSky(canvas: Canvas, hue: Float, beat: BeatState) {
        fill.color = Color.BLACK
        fill.shader = LinearGradient(
            0f, 0f, 0f, h,
            intArrayOf(
                hsv(hue + 25f, 0.8f, 0.10f),
                hsv(hue, 0.75f, 0.22f + 0.18f * beat.level),
                hsv(hue - 30f, 0.7f, 0.08f)
            ),
            floatArrayOf(0f, 0.65f, 1f),
            Shader.TileMode.CLAMP
        )
        canvas.drawRect(0f, 0f, w, h, fill)
        fill.shader = null
    }

    private fun drawLandscape(canvas: Canvas, hue: Float, seed: Long, beat: BeatState) {
        val sunX = w * 0.5f
        val sunY = h * 0.42f
        val radius = unit * (14f + 3f * beat.beatPulse)
        glow(canvas, sunX, sunY, radius * 3f, hsv(hue - 20f, 0.6f, 1f, (90 + 120 * beat.beatPulse).toInt()))
        fill.color = hsv(hue - 20f, 0.25f, 1f)
        canvas.drawCircle(sunX, sunY, radius, fill)

        // Drei Bergketten, die vorderen ziehen schneller vorbei.
        for (layer in 0 until 3) {
            val random = Random(seed + layer)
            val points = FloatArray(12) { random.nextFloat() }
            val step = w / 8f
            val scroll = beat.time * unit * (1.5f + layer * 2f)
            val first = (scroll / step).toInt()
            val offset = scroll % step
            val base = h * (0.62f + layer * 0.11f)
            path.reset()
            path.moveTo(0f, h)
            for (i in -1..10) {
                val peak = points[Math.floorMod(first + i, points.size)]
                path.lineTo(i * step - offset, base - peak * h * (0.24f - layer * 0.05f))
            }
            path.lineTo(w, h)
            path.close()
            fill.color = hsv(hue, 0.7f, 0.17f - layer * 0.05f)
            canvas.drawPath(path, fill)
            stroke.color = hsv(hue - 20f, 0.6f, 1f, (40 + 130 * beat.beatPulse).toInt() / (3 - layer))
            stroke.strokeWidth = unit * 0.35f
            canvas.drawPath(path, stroke)
        }
    }

    private fun drawTunnel(canvas: Canvas, hue: Float, beat: BeatState) {
        val cx = w / 2f + sin(beat.time * 0.6f) * unit * 6f
        val cy = h / 2f + cos(beat.time * 0.45f) * unit * 4f
        val maxRadius = maxOf(w, h) * 0.8f
        val rings = 14
        for (i in 0 until rings) {
            val depth = ((i + beat.time * 1.6f) % rings) / rings
            val radius = maxRadius * depth * depth
            stroke.color = hsv(hue + i * 9f, 0.75f, 1f, (depth * 200 + 55 * beat.beatPulse).toInt())
            stroke.strokeWidth = unit * (0.2f + depth * (1.2f + 1.8f * beat.beatPulse))
            val corners = 6
            path.reset()
            for (c in 0..corners) {
                val angle = c * 2.0 * PI / corners + beat.time * 0.25 + i * 0.12
                val x = cx + cos(angle).toFloat() * radius
                val y = cy + sin(angle).toFloat() * radius
                if (c == 0) path.moveTo(x, y) else path.lineTo(x, y)
            }
            canvas.drawPath(path, stroke)
        }
        glow(canvas, cx, cy, unit * (16f + 20f * beat.beatPulse), hsv(hue, 0.3f, 1f, 190))
    }

    private fun drawStage(canvas: Canvas, hue: Float, beat: BeatState) {
        val beams = 6
        for (i in 0 until beams) {
            val originX = w * (i + 0.5f) / beams
            val swing = sin(beat.time * (0.7f + i * 0.13f) + i) * w * 0.22f
            val spread = unit * (5f + 5f * beat.beatPulse)
            path.reset()
            path.moveTo(originX, -unit * 2f)
            path.lineTo(originX + swing - spread, h)
            path.lineTo(originX + swing + spread, h)
            path.close()
            val color = hsv(hue + (i + beat.beatCount) % 3 * 45f, 0.7f, 1f, (70 + 80 * beat.level).toInt())
            fill.color = Color.BLACK
            fill.shader = LinearGradient(0f, 0f, 0f, h, color, color and 0x00FFFFFF, Shader.TileMode.CLAMP)
            canvas.drawPath(path, fill)
            fill.shader = null
        }
        glow(canvas, w / 2f, h, w * (0.3f + 0.2f * beat.beatPulse), hsv(hue, 0.7f, 1f, 150))
    }

    private fun drawEqualizer(canvas: Canvas, hue: Float, beat: BeatState) {
        val bars = beat.history.size
        if (bars == 0) return
        val half = w / 2f
        val slot = half / bars
        fill.shader = null
        for (i in 0 until bars) {
            val value = beat.history[i]
            val barHeight = unit * (1f + 22f * value * value)
            fill.color = hsv(hue - 40f + i * 2f, 0.65f, 1f, 210)
            for (x in floatArrayOf(half + i * slot, half - (i + 1) * slot)) {
                canvas.drawRect(x + slot * 0.15f, h - barHeight, x + slot * 0.85f, h, fill)
            }
        }
    }
}
