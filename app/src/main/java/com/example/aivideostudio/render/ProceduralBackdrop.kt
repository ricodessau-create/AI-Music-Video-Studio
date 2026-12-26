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
 * Prozeduraler Hintergrund für Szenen ohne Bild. Das Motiv richtet sich nach dem
 * Szenentext; ohne passendes Wort wechseln Berge, Tunnel und Bühnenlicht.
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

    fun draw(
        canvas: Canvas,
        paletteKey: String,
        sceneIndex: Int,
        seed: Long,
        beat: BeatState,
        motif: BackdropMotif?
    ) {
        val hue = baseHue(paletteKey) + (sceneIndex % 4) * 14f
        drawSky(canvas, hue, beat)
        when (motif) {
            BackdropMotif.MOUNTAINS -> drawLandscape(canvas, hue, seed, beat)
            BackdropMotif.FOREST -> drawForest(canvas, hue, seed, beat)
            BackdropMotif.FORTRESS -> drawFortress(canvas, hue, seed, beat)
            BackdropMotif.COAST -> drawCoast(canvas, hue, beat)
            BackdropMotif.SHIELDWALL -> drawShieldwall(canvas, hue, seed, beat)
            null -> when (sceneIndex % 3) {
                0 -> drawLandscape(canvas, hue, seed, beat)
                1 -> drawTunnel(canvas, hue, beat)
                else -> drawStage(canvas, hue, beat)
            }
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

    private fun drawMoon(canvas: Canvas, hue: Float, beat: BeatState) {
        val x = w * 0.72f
        val y = h * 0.24f
        val radius = unit * (8f + beat.beatPulse)
        glow(canvas, x, y, radius * 4f, hsv(hue, 0.35f, 1f, (100 + 90 * beat.beatPulse).toInt()))
        fill.color = hsv(hue, 0.12f, 0.95f)
        canvas.drawCircle(x, y, radius, fill)
    }

    private fun drawForest(canvas: Canvas, hue: Float, seed: Long, beat: BeatState) {
        drawMoon(canvas, hue, beat)
        // Drei Reihen Tannen, die vorderen sind dunkler und ziehen schneller vorbei.
        for (layer in 0 until 3) {
            val random = Random(seed + 20 + layer)
            val count = 16 - layer * 3
            val step = w * 1.2f / count
            val scroll = beat.time * unit * (1f + layer * 2.5f)
            val ground = h * (0.72f + layer * 0.12f)
            fill.color = hsv(hue - 15f, 0.55f, 0.20f - layer * 0.07f)
            for (i in 0 until count) {
                val treeHeight = h * (0.20f + layer * 0.09f) * (0.7f + random.nextFloat() * 0.6f)
                val x = Math.floorMod((i * step - scroll).toInt(), (w * 1.2f).toInt()) - w * 0.1f
                drawPine(canvas, x, ground, treeHeight)
            }
            canvas.drawRect(0f, ground - unit, w, h, fill)
            glow(canvas, w / 2f, ground, w * 0.45f, hsv(hue, 0.15f, 0.8f, 30))
        }
    }

    private fun drawPine(canvas: Canvas, x: Float, ground: Float, treeHeight: Float) {
        for (tier in 0 until 4) {
            val bottom = ground - treeHeight * tier * 0.2f
            val halfWidth = treeHeight * (0.24f - tier * 0.045f)
            path.reset()
            path.moveTo(x - halfWidth, bottom)
            path.lineTo(x, bottom - treeHeight * 0.4f)
            path.lineTo(x + halfWidth, bottom)
            path.close()
            canvas.drawPath(path, fill)
        }
    }

    private fun drawFortress(canvas: Canvas, hue: Float, seed: Long, beat: BeatState) {
        drawMoon(canvas, hue, beat)
        val base = h * 0.82f
        val cx = w / 2f
        glow(canvas, cx, base, w * (0.35f + 0.08f * beat.beatPulse), Color.argb(170, 255, 110, 30))
        val random = Random(seed + 40)
        val post = w / 36f
        fill.color = hsv(25f, 0.45f, 0.09f)
        for (i in 0 until 36) {
            val x = i * post
            if (x + post > w * 0.40f && x < w * 0.60f) continue
            val top = h * (0.50f + random.nextFloat() * 0.04f)
            path.reset()
            path.moveTo(x, base)
            path.lineTo(x, top)
            path.lineTo(x + post * 0.45f, top - post)
            path.lineTo(x + post * 0.9f, top)
            path.lineTo(x + post * 0.9f, base)
            path.close()
            canvas.drawPath(path, fill)
        }
        for (side in floatArrayOf(w * 0.34f, w * 0.60f)) {
            canvas.drawRect(side, h * 0.32f, side + w * 0.06f, base, fill)
            path.reset()
            path.moveTo(side - w * 0.015f, h * 0.32f)
            path.lineTo(side + w * 0.03f, h * 0.22f)
            path.lineTo(side + w * 0.075f, h * 0.32f)
            path.close()
            canvas.drawPath(path, fill)
            drawFlame(canvas, side + w * 0.03f, h * 0.48f, unit * 4f, beat)
        }
        canvas.drawRect(w * 0.40f, h * 0.44f, w * 0.60f, h * 0.48f, fill)
        canvas.drawRect(0f, base, w, h, fill)
    }

    private fun drawCoast(canvas: Canvas, hue: Float, beat: BeatState) {
        drawMoon(canvas, hue, beat)
        for (layer in 0 until 5) {
            val base = h * (0.58f + layer * 0.09f)
            val amplitude = unit * (1.5f + layer * 1.2f) * (1f + beat.level)
            path.reset()
            path.moveTo(0f, h)
            for (i in 0..48) {
                val x = w * i / 48f
                val y = base + sin(i * 0.45f + beat.time * (1.2f + layer * 0.4f) + layer) * amplitude
                path.lineTo(x, y)
            }
            path.lineTo(w, h)
            path.close()
            fill.color = hsv(hue + 5f, 0.6f, 0.26f - layer * 0.045f)
            canvas.drawPath(path, fill)
            stroke.color = Color.argb(70 + layer * 20, 215, 230, 245)
            stroke.strokeWidth = unit * 0.3f
            canvas.drawPath(path, stroke)
        }
    }

    private fun drawShieldwall(canvas: Canvas, hue: Float, seed: Long, beat: BeatState) {
        drawLandscape(canvas, hue, seed, beat)
        val random = Random(seed + 60)
        for (row in 0 until 2) {
            val count = 11 - row * 2
            val radius = w / count * 0.48f
            val y = h * (0.80f + row * 0.13f) - unit * 1.5f * beat.beatPulse
            for (i in 0 until count) {
                val x = w * (i + 0.5f) / count
                // Speer und Helm hinter jedem Schild
                stroke.color = hsv(hue, 0.3f, 0.35f)
                stroke.strokeWidth = unit * 0.5f
                canvas.drawLine(x + radius * 0.6f, y, x + radius * 0.8f, y - radius * 2.6f, stroke)
                fill.color = hsv(hue, 0.35f, 0.10f)
                canvas.drawCircle(x, y - radius * 1.05f, radius * 0.42f, fill)
                fill.color = hsv(if (random.nextBoolean()) 2f else 215f, 0.6f, 0.22f + row * 0.05f)
                canvas.drawCircle(x, y, radius, fill)
                stroke.color = hsv(30f, 0.25f, 0.45f)
                canvas.drawCircle(x, y, radius, stroke)
                fill.color = hsv(30f, 0.1f, 0.55f)
                canvas.drawCircle(x, y, radius * 0.22f, fill)
            }
        }
        for (x in floatArrayOf(w * 0.08f, w * 0.92f)) {
            stroke.color = hsv(25f, 0.4f, 0.2f)
            stroke.strokeWidth = unit
            canvas.drawLine(x, h, x, h * 0.52f, stroke)
            drawFlame(canvas, x, h * 0.52f, unit * 5f, beat)
        }
    }

    private fun drawFlame(canvas: Canvas, x: Float, y: Float, size: Float, beat: BeatState) {
        val flicker = 1f + 0.18f * sin(beat.time * 13f + x) + 0.3f * beat.beatPulse
        glow(canvas, x, y - size, size * 4f * flicker, Color.argb(150, 255, 120, 30))
        for ((scale, color) in listOf(1f to Color.rgb(235, 90, 20), 0.55f to Color.rgb(255, 200, 70))) {
            path.reset()
            path.moveTo(x - size * scale * 0.6f, y)
            path.quadTo(x - size * scale * 0.7f, y - size * scale, x, y - size * 2.4f * scale * flicker)
            path.quadTo(x + size * scale * 0.7f, y - size * scale, x + size * scale * 0.6f, y)
            path.close()
            fill.color = color
            canvas.drawPath(path, fill)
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
