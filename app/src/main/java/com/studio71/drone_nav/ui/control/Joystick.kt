package com.studio71.drone_nav.ui.control

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import kotlin.math.hypot
import kotlin.math.min

/**
 * A self-centring on-screen joystick. Reports normalised axes in [-1, 1] via [onMove]:
 * `x` = horizontal (right +), `y` = vertical (up +). On release it snaps back to centre and reports
 * (0, 0), so the caller can hold position.
 */
@Composable
fun Joystick(
    modifier: Modifier = Modifier,
    sizeDp: Int = 160,
    onMove: (x: Double, y: Double) -> Unit,
) {
    var knob by remember { mutableStateOf(Offset.Zero) } // pixels from centre

    Canvas(
        modifier = modifier
            .size(sizeDp.dp)
            .pointerInput(Unit) {
                val radius = min(size.width, size.height) / 2f
                detectDragGestures(
                    onDragEnd = {
                        knob = Offset.Zero
                        onMove(0.0, 0.0)
                    },
                    onDragCancel = {
                        knob = Offset.Zero
                        onMove(0.0, 0.0)
                    },
                ) { change, dragAmount ->
                    change.consume()
                    var next = knob + dragAmount
                    // Clamp to the base circle.
                    val dist = hypot(next.x, next.y)
                    if (dist > radius) next *= (radius / dist)
                    knob = next
                    // Normalise; screen-y is down-positive, so invert for "up = +".
                    onMove((next.x / radius).toDouble(), (-next.y / radius).toDouble())
                }
            },
    ) {
        val radius = min(size.width, size.height) / 2f
        val center = Offset(size.width / 2f, size.height / 2f)
        drawCircle(Color(0xFF37474F), radius = radius, center = center)
        drawCircle(Color(0xFF90A4AE), radius = radius, center = center, style = androidx.compose.ui.graphics.drawscope.Stroke(width = 3f))
        drawCircle(Color(0xFF00B0FF), radius = radius * 0.28f, center = center + knob)
    }
}

