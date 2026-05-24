package com.studio71.drone_nav.ui.telemetry

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.unit.dp
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

private val SkyColor = Color(0xFF3A7BD5)
private val GroundColor = Color(0xFF7A5230)
private val PlaneColor = Color(0xFFFFC400)

/**
 * A simple artificial horizon ("attitude indicator"): the sky/ground line banks with **roll** and
 * shifts with **pitch**, while a fixed aircraft symbol sits in the centre. Not avionics-grade — just
 * enough to make attitude readable at a glance.
 */
@androidx.compose.runtime.Composable
fun ArtificialHorizon(
    pitchDegrees: Double,
    rollDegrees: Double,
    modifier: Modifier = Modifier,
    sizeDp: Int = 120,
) {
    Canvas(modifier = modifier.size(sizeDp.dp)) {
        val radius = min(size.width, size.height) / 2f
        val center = Offset(size.width / 2f, size.height / 2f)
        val circle = Path().apply { addOval(androidx.compose.ui.geometry.Rect(center - Offset(radius, radius), center + Offset(radius, radius))) }

        clipPath(circle) {
            // Roll rotates the whole sky/ground; pitch translates it (px per degree).
            rotate(degrees = -rollDegrees.toFloat(), pivot = center) {
                val pitchPx = (pitchDegrees.toFloat()) * (radius / 45f)
                translate(top = pitchPx) {
                    drawRect(SkyColor, topLeft = Offset(center.x - radius * 2, center.y - radius * 4), size = androidx.compose.ui.geometry.Size(radius * 4, radius * 4))
                    drawRect(GroundColor, topLeft = Offset(center.x - radius * 2, center.y), size = androidx.compose.ui.geometry.Size(radius * 4, radius * 4))
                    // Horizon line.
                    drawLine(Color.White, Offset(center.x - radius * 2, center.y), Offset(center.x + radius * 2, center.y), strokeWidth = 2f)
                }
            }
        }
        // Rim.
        drawCircle(Color.White, radius = radius, center = center, style = Stroke(width = 3f))
        // Fixed aircraft symbol (wings + dot).
        drawLine(PlaneColor, Offset(center.x - radius * 0.5f, center.y), Offset(center.x - radius * 0.15f, center.y), strokeWidth = 5f)
        drawLine(PlaneColor, Offset(center.x + radius * 0.15f, center.y), Offset(center.x + radius * 0.5f, center.y), strokeWidth = 5f)
        drawCircle(PlaneColor, radius = 3f, center = center)
    }
}

/**
 * A compass rose that rotates with **yaw/heading**: the cardinal letters turn under a fixed nose
 * marker, so the letter at the top is the current heading.
 */
@androidx.compose.runtime.Composable
fun Compass(
    headingDegrees: Double,
    modifier: Modifier = Modifier,
    sizeDp: Int = 120,
) {
    val letters = listOf("N" to 0f, "E" to 90f, "S" to 180f, "W" to 270f)
    Canvas(modifier = modifier.size(sizeDp.dp)) {
        val radius = min(size.width, size.height) / 2f
        val center = Offset(size.width / 2f, size.height / 2f)
        drawCircle(Color(0xFF263238), radius = radius, center = center)
        drawCircle(Color.White, radius = radius, center = center, style = Stroke(width = 3f))

        rotate(degrees = -headingDegrees.toFloat(), pivot = center) {
            letters.forEach { (label, angle) ->
                val rad = Math.toRadians(angle.toDouble() - 90.0)
                val lx = center.x + (radius * 0.72f) * cos(rad).toFloat()
                val ly = center.y + (radius * 0.72f) * sin(rad).toFloat()
                val color = if (label == "N") Color(0xFFE53935) else Color.White
                drawTick(center, radius, angle, color)
                drawLetter(label, lx, ly, color)
            }
        }
        // Fixed nose marker at the top.
        val nose = Path().apply {
            moveTo(center.x, center.y - radius)
            lineTo(center.x - 8f, center.y - radius + 16f)
            lineTo(center.x + 8f, center.y - radius + 16f)
            close()
        }
        drawPath(nose, PlaneColor)
    }
}

private fun DrawScope.drawTick(center: Offset, radius: Float, angleDeg: Float, color: Color) {
    val rad = Math.toRadians(angleDeg.toDouble() - 90.0)
    val outer = Offset(center.x + radius * 0.95f * cos(rad).toFloat(), center.y + radius * 0.95f * sin(rad).toFloat())
    val inner = Offset(center.x + radius * 0.82f * cos(rad).toFloat(), center.y + radius * 0.82f * sin(rad).toFloat())
    drawLine(color, inner, outer, strokeWidth = 3f)
}

private fun DrawScope.drawLetter(label: String, x: Float, y: Float, color: Color) {
    val paint = android.graphics.Paint().apply {
        this.color = android.graphics.Color.argb(
            (color.alpha * 255).toInt(),
            (color.red * 255).toInt(),
            (color.green * 255).toInt(),
            (color.blue * 255).toInt(),
        )
        textSize = 28f
        textAlign = android.graphics.Paint.Align.CENTER
        isAntiAlias = true
    }
    drawContext.canvas.nativeCanvas.drawText(label, x, y + 10f, paint)
}

