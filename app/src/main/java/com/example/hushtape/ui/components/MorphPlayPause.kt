// 播放／暂停图标的几何过渡。由播放器或录音状态选择目标字形，Canvas 绘图随插值结果更新。

package com.example.hushtape.ui.components

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path

/**
 * 播放和暂停共用的矢量图标。两套轮廓按顶点索引配对，切换状态时连续插值。
 * 进度两端分别对应三角形与双竖条，中途反向时沿用当前插值顶点。
 */
@Composable
internal fun MorphPlayPause(pausedGlyph: Boolean, color: Color, modifier: Modifier = Modifier) {
    val progress by animateFloatAsState(
        if (pausedGlyph) 1f else 0f,
        spring(dampingRatio = 0.85f, stiffness = 550f), label = "play pause morph"
    )
    Canvas(modifier) {
        // 两种字形都定义成两块四顶点多边形。三角形中的重复顶点用于和暂停字形一一对应，方便中途反向插值。
        val play = arrayOf(
            arrayOf(Offset(7f, 5f), Offset(18f, 12f), Offset(18f, 12f), Offset(7f, 12f)),
            arrayOf(Offset(7f, 12f), Offset(18f, 12f), Offset(7f, 19f), Offset(7f, 19f))
        )
        val pause = arrayOf(
            arrayOf(Offset(6f, 5f), Offset(10f, 5f), Offset(10f, 19f), Offset(6f, 19f)),
            arrayOf(Offset(14f, 5f), Offset(18f, 5f), Offset(18f, 19f), Offset(14f, 19f))
        )

        fun mix(a: Offset, b: Offset, fraction: Float) = a + (b - a) * fraction
        // 两块轮廓分别过渡到暂停图标的左右竖条，顶点绕序必须对应。
        for (part in 0..1) {
            val vertices = Array(4) { i ->
                val point = mix(play[part][i], pause[part][i], progress.coerceIn(0f, 1f))
                Offset(point.x * size.width / 24f, point.y * size.height / 24f)
            }
            val path = Path()
            val start = mix(vertices[0], vertices[3], .10f)
            path.moveTo(start.x, start.y)
            // 圆角由相邻两条边的切入点和切出点构造，随当前轮廓同步变化。
            for (i in 0..3) {
                val corner = vertices[i]
                val exit = mix(corner, vertices[(i + 1) % 4], .10f)
                // 每个角沿两侧边各取约 10% 留给二次贝塞尔曲线，使轮廓过渡时仍带圆角。
                path.quadraticTo(corner.x, corner.y, exit.x, exit.y)
                val next = mix(vertices[(i + 1) % 4], corner, .10f)
                path.lineTo(next.x, next.y)
            }
            path.close()
            drawPath(path, color)
        }
    }
}
