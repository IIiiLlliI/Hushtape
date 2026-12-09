package com.example.hushtape.recording

import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.unit.dp
import com.example.hushtape.R
import com.example.hushtape.ui.DesignArt
import kotlinx.coroutines.isActive

// CSS `ease` is cubic-bezier(.25,.1,.25,1), not a linear rotation.
private val BlobSpinEase = CubicBezierEasing(.25f, .1f, .25f, 1f)
internal fun blobRotation(seconds: Double, period: Double = 10.0, eased: Boolean = true): Float {
    val fraction = ((seconds % period) / period).toFloat()
    return (if (eased) BlobSpinEase.transform(fraction) else fraction) * 360f
}

@Composable
internal fun rememberBlobTime(running: Boolean): State<Double> {
    val time = remember { mutableDoubleStateOf(0.0) }
    LaunchedEffect(running) {
        if (running) {
            var previous = withFrameNanos { it }
            while (isActive) {
                val frame = withFrameNanos { it }
                time.doubleValue += (frame - previous) / 1_000_000_000.0
                previous = frame
            }
        }
    }
    return time
}

@Composable
internal fun LiveRecorderArtwork(recording: Boolean, paused: Boolean, visible: Boolean) {
    val blob = remember { FlowingBlob() }
    val inner = remember { Path() }
    val outer = remember { Path() }
    val bars = remember { List(11) { i ->
        val distance = kotlin.math.abs(i - 5) / 5.0
        Triple(.6 + kotlin.random.Random.nextDouble() * .6,
            kotlin.random.Random.nextDouble() * 1.2, 1.0 - distance * .65)
    } }
    val time = rememberBlobTime(recording && visible)
    val opacity = animateFloatAsState(if (paused) .45f else .9f, tween(240), label = "live blob opacity")
    Box(Modifier.size(268.dp, 243.dp)) {
        Canvas(Modifier.fillMaxSize()) {
            val t = time.value
            blob.updatePath(outer, t * .67 + .16)
            blob.updatePath(inner, t)
            val outerRotation = blobRotation(t, period = 14.0, eased = false) + 16f
            val innerRotation = blobRotation(t, period = 9.0)
            scale(size.width / 268f, size.height / 243f, pivot = Offset.Zero) {
                translate(134f, 121.5f) {
                    scale(.78f, .78f, pivot = Offset.Zero) {
                        rotate(outerRotation, pivot = Offset.Zero) {
                            translate(-200f, -200f) { drawPath(outer, Color(0xFFF0E6E3).copy(alpha = opacity.value)) }
                        }
                    }
                    scale(.58f, .58f, pivot = Offset.Zero) {
                        rotate(innerRotation, pivot = Offset.Zero) {
                            translate(-200f, -200f) { drawPath(inner, Color(0xFF916047).copy(alpha = opacity.value)) }
                        }
                    }
                    // Independent phases and durations; center bars have a larger height range.
                    for (i in bars.indices) {
                        val (duration, phase, maxHeight) = bars[i]
                        val cycle = ((t + phase) / duration) % 1.0
                        val pulse = .5 - .5 * kotlin.math.cos(cycle * kotlin.math.PI * 2)
                        val height = (34 * (.15 + (maxHeight - .15) * pulse)).toFloat()
                        val x = (i - 5) * 6f
                        drawLine(Color.White.copy(alpha = if (paused) .7f else 1f), Offset(x, -height / 2),
                            Offset(x, height / 2), 3f, StrokeCap.Round)
                    }
                }
            }
        }
    }
}
