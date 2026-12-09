package com.example.hushtape.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path

// Two matching polygons form a triangle at 0 and two bars at 1; both directions
// reuse the same interpolated vertices, including reversal halfway through a transition.
@Composable
internal fun MorphPlayPause(pausedGlyph: Boolean, color: Color, modifier: Modifier = Modifier) {
    val progress by animateFloatAsState(if (pausedGlyph) 1f else 0f,
        spring(dampingRatio = 0.85f, stiffness = 550f), label = "play pause morph")
    Canvas(modifier) {
        val play = arrayOf(
            arrayOf(Offset(7f, 5f), Offset(18f, 12f), Offset(18f, 12f), Offset(7f, 12f)),
            arrayOf(Offset(7f, 12f), Offset(18f, 12f), Offset(7f, 19f), Offset(7f, 19f)))
        val pause = arrayOf(
            arrayOf(Offset(6f, 5f), Offset(10f, 5f), Offset(10f, 19f), Offset(6f, 19f)),
            arrayOf(Offset(14f, 5f), Offset(18f, 5f), Offset(18f, 19f), Offset(14f, 19f)))
        fun mix(a: Offset, b: Offset, fraction: Float) = a + (b - a) * fraction
        for (part in 0..1) {
            val vertices = Array(4) { i ->
                val point = mix(play[part][i], pause[part][i], progress.coerceIn(0f, 1f))
                Offset(point.x * size.width / 24f, point.y * size.height / 24f)
            }
            val path = Path()
            val start = mix(vertices[0], vertices[3], .10f)
            path.moveTo(start.x, start.y)
            for (i in 0..3) {
                val corner = vertices[i]
                val exit = mix(corner, vertices[(i + 1) % 4], .10f)
                path.quadraticTo(corner.x, corner.y, exit.x, exit.y)
                val next = mix(vertices[(i + 1) % 4], corner, .10f)
                path.lineTo(next.x, next.y)
            }
            path.close()
            drawPath(path, color)
        }
    }
}
