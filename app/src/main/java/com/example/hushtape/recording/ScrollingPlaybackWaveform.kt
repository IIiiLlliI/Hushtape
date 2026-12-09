package com.example.hushtape.recording

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.unit.dp
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.sqrt

@Composable
internal fun ScrollingPlaybackWaveform(peaks: List<Float>, positionMillis: Long, durationMillis: Long,
    playing: Boolean, modifier: Modifier = Modifier) {
    val accent = MaterialTheme.colorScheme.primary
    val track = MaterialTheme.colorScheme.outlineVariant
    var previous by remember { mutableLongStateOf(positionMillis) }
    val cursor = animateFloatAsState(positionMillis.toFloat(),
        tween(if (playing && abs(positionMillis - previous) < 500) 110 else 0, easing = LinearEasing), label = "waveform time")
    SideEffect { previous = positionMillis }
    Canvas(modifier) {
        val center = cursor.value.coerceIn(0f, durationMillis.toFloat())
        val left = center - 3500f
        val step = 200f
        val first = floor(left / step).toInt()
        val middle = size.height / 2
        val duration = durationMillis.coerceAtLeast(1)
        clipRect {
            for (bar in first..first + 36) {
                val start = bar * step
                if (start < 0 || start >= durationMillis) continue
                val x = (start + step / 2 - left) / 7000f * size.width
                val from = (start / duration * peaks.size).toInt().coerceIn(0, peaks.size)
                val until = (((start + step) / duration * peaks.size).toInt().coerceAtLeast(from + 1)).coerceAtMost(peaks.size)
                var peak = 0f
                for (i in from until until) peak = maxOf(peak, peaks[i])
                val height = maxOf(2.dp.toPx(), sqrt(peak.coerceIn(0f, 1f)) * middle * .82f)
                val color = if (x > size.width / 2) track else if (bar % 3 == 1) Color(0xFFD6AA94) else accent
                drawLine(color, Offset(x, middle - height), Offset(x, middle + height),
                    minOf(6.dp.toPx(), size.width / 35 * .7f), StrokeCap.Round)
            }
        }
        drawLine(accent, Offset(size.width / 2, 0f), Offset(size.width / 2, size.height), 2.dp.toPx(), StrokeCap.Round)
    }
}
