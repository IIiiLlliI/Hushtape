package com.example.hushtape.recording

import androidx.compose.ui.graphics.Path
import kotlin.math.*

// Symmetric seven-petal version from the supplied algorithm: centers and widths
// stay fixed; only amplitudes breathe, with staggered phases.
internal class FlowingBlob {
    private data class Bump(val angle: Double, val ampFreq: Double, val ampPhase: Double)
    private val bumps = List(7) { i -> Bump(i / 7.0 * PI * 2,
        10.4 + (i % 3) * .08, i / 7.0 * PI * 2) }
    private val angles = DoubleArray(201) { it / 200.0 * PI * 2 }
    private val cosines = DoubleArray(201) { cos(angles[it]) }
    private val sines = DoubleArray(201) { sin(angles[it]) }
    private val weights = Array(201) { i -> DoubleArray(7) { j ->
        val delta = angles[i] - bumps[j].angle
        val d = atan2(sin(delta), cos(delta))
        exp(-(d * d) / (2 * .30 * .30))
    } }
    private val amplitudes = DoubleArray(7)

    fun radiusAt(theta: Double, time: Double): Double {
        var radius = 110.0
        for (bump in bumps) {
            val delta = theta - bump.angle
            val d = atan2(sin(delta), cos(delta))
            val amp = 34 + 6 * sin(time * bump.ampFreq + bump.ampPhase)
            radius += amp * exp(-(d * d) / (2 * .30 * .30))
        }
        return radius
    }

    fun updatePath(path: Path, time: Double) {
        for (j in bumps.indices) amplitudes[j] = 34 + 6 * sin(time * bumps[j].ampFreq + bumps[j].ampPhase)
        path.reset()
        for (i in 0..200) {
            var radius = 110.0
            for (j in bumps.indices) radius += amplitudes[j] * weights[i][j]
            val x = (round((200 + radius * cosines[i]) * 10) / 10).toFloat()
            val y = (round((200 + radius * sines[i]) * 10) / 10).toFloat()
            if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
        }
        path.close()
    }
}
