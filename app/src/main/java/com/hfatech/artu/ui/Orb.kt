package com.hfatech.artu.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.unit.Dp
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

/**
 * Artu's face (port of the desktop's face.py): a violet orb that smiles, listens, thinks, speaks, beams with stars when
 * a task worked and looks sad, with a tear, when it failed.
 */
private val BODY = mapOf(
    "idle" to listOf(0xFFCFC6FF, 0xFF9A8BFF, 0xFF6A57F0),
    "listening" to listOf(0xFFC4F6FF, 0xFF6FD9F7, 0xFF2AA6DD),
    "thinking" to listOf(0xFFF0D3FF, 0xFFC592FF, 0xFF8F58E6),
    "speaking" to listOf(0xFFCFC6FF, 0xFF9A8BFF, 0xFF6A57F0),
    "happy" to listOf(0xFFD8FFE2, 0xFF86ECAB, 0xFF3CC47C),
    "sad" to listOf(0xFFDBE6F7, 0xFFA3B8DC, 0xFF6C84B4),
    "sleeping" to listOf(0xFFD9D5EE, 0xFFA9A3CF, 0xFF7D76AD),
)
private val INK = Color(0xFF231A45)

@Composable
fun Orb(state: String, size: Dp, modifier: Modifier = Modifier, glow: Boolean = true) {
    val t by produceState(0f) {
        val start = withFrameNanos { it }
        while (true) withFrameNanos { value = (it - start) / 1_000_000_000f }
    }
    Canvas(modifier.size(size)) { paintFace(state, t, glow) }
}

fun DrawScope.paintFace(state0: String, t: Float, glow: Boolean = true) {
    val state = if (state0 in BODY) state0 else "idle"
    val s = min(size.width, size.height) / 100f
    val cx = size.width / 2
    val bounce = mapOf("happy" to 3.2f, "listening" to 1.2f, "sad" to 0.6f, "sleeping" to 0.8f)[state] ?: 1.8f
    val speed = mapOf("happy" to 5f, "sad" to 1f, "sleeping" to 0.9f)[state] ?: 1.7f
    val cy = size.height / 2 + sin(t * speed) * bounce * s + if (state == "sad") 2.5f * s else 0f
    val (light, mid, deep) = BODY[state]!!.map { Color(it) }
    val r = 33 * s
    val squish = if (state == "happy") 1 + 0.025f * sin(t * speed * 2) else 1f
    fun u(x: Float, y: Float) = Offset(cx + x * s, cy + y * s)

    if (glow) { // soft halo
        val pulse = 0.5f + 0.5f * sin(t * 2.2f)
        for ((k, alpha) in listOf(14 to 16, 9 to 28, 4 to 44)) {
            drawCircle(mid.copy(alpha = alpha * (0.7f + 0.3f * pulse) / 255f), r + (k + 2 * pulse) * s, Offset(cx, cy))
        }
    }
    if (state == "listening") { // sound ripples
        for (i in 0 until 2) {
            val ph = (t * 0.9f + i * 0.5f) % 1f
            drawCircle(Color.White.copy(alpha = 150 * (1 - ph) / 255f), r + (4 + 14 * ph) * s, Offset(cx, cy), style = Stroke(1.4f * s))
        }
    }
    // body
    drawOval(Brush.radialGradient(0f to light, 0.55f to mid, 1f to deep, center = u(-11f, -14f), radius = r * 1.55f),
        topLeft = Offset(cx - r * squish, cy - r / squish), size = Size(2 * r * squish, 2 * r / squish))
    rotate(-28f, pivot = u(-13f, -17f)) {
        drawOval(Color.White.copy(alpha = 105 / 255f), topLeft = u(-13f - 9.5f, -17f - 5.2f), size = Size(19f * s, 10.4f * s))
    }
    drawCircle(Color.White.copy(alpha = 150 / 255f), 1.9f * s, u(-21.5f, -8.5f))
    // cheeks
    val blush = Color(0xFFFF8FC0).copy(alpha = (mapOf("happy" to 190, "sad" to 70, "sleeping" to 110)[state] ?: 135) / 255f)
    for (sx in listOf(-1f, 1f)) drawOval(blush, topLeft = u(sx * 18.5f - 5.4f, 7.5f - 3.3f), size = Size(10.8f * s, 6.6f * s))
    // eyes
    val ex = 11.5f
    val ey = -3f
    val ox = if (state == "thinking") 2.2f * cos(t * 1.4f) else 0f
    val oy = if (state == "thinking") -2.4f + 0.8f * sin(t * 1.4f) else 0f
    val blink = (t % 4.2f) < 0.13f && state in setOf("idle", "listening", "thinking", "speaking")
    val pen = Stroke(2.7f * s, cap = StrokeCap.Round)
    for (sx in listOf(-1f, 1f)) {
        val x = sx * ex + ox
        val y = ey + oy
        when {
            state == "happy" -> drawPath(Path().apply {
                moveTo(u(x - 4.6f, y + 2.2f).x, u(x - 4.6f, y + 2.2f).y)
                quadraticBezierTo(u(x, y - 5.2f).x, u(x, y - 5.2f).y, u(x + 4.6f, y + 2.2f).x, u(x + 4.6f, y + 2.2f).y)
            }, INK, style = pen)
            state == "sleeping" || blink -> drawPath(Path().apply {
                moveTo(u(x - 4.2f, y).x, u(x - 4.2f, y).y)
                val dy = if (state == "sleeping") 3.2f else 0.6f
                quadraticBezierTo(u(x, y + dy).x, u(x, y + dy).y, u(x + 4.2f, y).x, u(x + 4.2f, y).y)
            }, INK, style = pen)
            else -> {
                val h = mapOf("listening" to 5.6f, "sad" to 4.3f)[state] ?: 5f
                drawOval(INK, topLeft = u(x - 3.5f, y - h), size = Size(7f * s, 2 * h * s))
                drawCircle(Color.White, 1.35f * s, u(x + 1.2f, y - 1.9f))
                drawCircle(Color.White.copy(alpha = 170 / 255f), 0.7f * s, u(x - 1.3f, y + 1.8f))
                if (state == "sad") drawLine(INK, u(x - sx * 4.4f, y - 9.4f), u(x + sx * 3.8f, y - 6.6f), 2f * s, StrokeCap.Round)
            }
        }
    }
    if (state == "sad") { // tear
        val ph = (t * 0.55f) % 1f
        val tx = -ex - 1.5f
        val ty = ey + 6 + ph * 11
        drawPath(Path().apply {
            moveTo(u(tx, ty - 3.2f).x, u(tx, ty - 3.2f).y)
            cubicTo(u(tx + 2.9f, ty + 0.4f).x, u(tx + 2.9f, ty + 0.4f).y, u(tx + 1.9f, ty + 2.9f).x, u(tx + 1.9f, ty + 2.9f).y, u(tx, ty + 2.9f).x, u(tx, ty + 2.9f).y)
            cubicTo(u(tx - 1.9f, ty + 2.9f).x, u(tx - 1.9f, ty + 2.9f).y, u(tx - 2.9f, ty + 0.4f).x, u(tx - 2.9f, ty + 0.4f).y, u(tx, ty - 3.2f).x, u(tx, ty - 3.2f).y)
        }, Color(0xFF7FD4FF).copy(alpha = (230 * (1 - ph * 0.8f)) / 255f))
    }
    // mouth
    val my = 9.5f
    when (state) {
        "happy" -> {
            val mouth = Path().apply {
                moveTo(u(-7.5f, my - 1.5f).x, u(-7.5f, my - 1.5f).y)
                cubicTo(u(-6.5f, my + 9.5f).x, u(-6.5f, my + 9.5f).y, u(6.5f, my + 9.5f).x, u(6.5f, my + 9.5f).y, u(7.5f, my - 1.5f).x, u(7.5f, my - 1.5f).y)
                close()
            }
            drawPath(mouth, INK)
            clipPath(mouth) { drawOval(Color(0xFFFF7FA8), topLeft = u(-4.6f, my + 8.2f - 3.4f), size = Size(9.2f * s, 6.8f * s)) }
        }
        "sad" -> drawPath(Path().apply {
            moveTo(u(-5.2f, my + 4.2f).x, u(-5.2f, my + 4.2f).y)
            quadraticBezierTo(u(0f, my - 1.6f).x, u(0f, my - 1.6f).y, u(5.2f, my + 4.2f).x, u(5.2f, my + 4.2f).y)
        }, INK, style = pen)
        "listening" -> drawOval(INK, topLeft = u(-2.6f, my + 1.6f - 3.1f), size = Size(5.2f * s, 6.2f * s))
        "speaking" -> {
            val o = 0.5f + 0.5f * sin(t * 13) * sin(t * 5.3f)
            val tl = u(-4.2f, my - 0.2f)
            drawRoundRect(INK, topLeft = tl, size = Size(8.4f * s, (1.8f + 5.2f * abs(o)) * s),
                cornerRadius = androidx.compose.ui.geometry.CornerRadius(3 * s, 3 * s))
        }
        "thinking" -> drawPath(Path().apply {
            moveTo(u(-3.6f, my + 2f).x, u(-3.6f, my + 2f).y)
            quadraticBezierTo(u(-1.2f, my + 0.2f).x, u(-1.2f, my + 0.2f).y, u(0.6f, my + 2f).x, u(0.6f, my + 2f).y)
            quadraticBezierTo(u(2.4f, my + 3.8f).x, u(2.4f, my + 3.8f).y, u(4.4f, my + 1.6f).x, u(4.4f, my + 1.6f).y)
        }, INK, style = pen)
        "sleeping" -> drawCircle(INK, 1.8f * s, u(0f, my + 1.8f))
        else -> drawPath(Path().apply {
            moveTo(u(-5f, my).x, u(-5f, my).y)
            quadraticBezierTo(u(0f, my + 5.6f).x, u(0f, my + 5.6f).y, u(5f, my).x, u(5f, my).y)
        }, INK, style = pen)
    }
    // extras
    if (state == "thinking") {
        for (i in 0 until 3) {
            val ang = t * 2.6f + i * 0.55f
            drawCircle(Color.White.copy(alpha = (230 - i * 70) / 255f), (2.6f - i * 0.6f) * s, u(41.5f * cos(ang), 41.5f * sin(ang)))
        }
    } else if (state == "happy") {
        listOf(-2.4f to 43f, -0.75f to 44f, 0.5f to 42f, 2.6f to 43f).forEachIndexed { i, (ang, dist) ->
            val tw = 0.5f + 0.5f * sin(t * 6 + i * 1.7f)
            val c = Color(0xFFFFE27A).copy(alpha = (90 + 165 * tw) / 255f)
            val sx = cx + dist * s * cos(ang)
            val sy = cy + dist * s * sin(ang)
            val rr = (2.4f + 3.2f * tw) * s
            drawPath(Path().apply {
                for (k in 0 until 8) {
                    val a = (PI / 4 * k - PI / 2).toFloat()
                    val rad = if (k % 2 == 0) rr else rr * 0.36f
                    val px = sx + rad * cos(a)
                    val py = sy + rad * sin(a)
                    if (k == 0) moveTo(px, py) else lineTo(px, py)
                }
                close()
            }, c)
        }
    }
}
