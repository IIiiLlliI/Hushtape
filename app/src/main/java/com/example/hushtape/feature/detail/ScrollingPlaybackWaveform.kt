// 绘制已保存录音的可滚动／跳转波形，把播放器时间转为横向位置。移动播放位置和触摸选点使用相同的总时长口径。

package com.example.hushtape.feature.detail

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

internal const val WaveformWindowMillis = 7_000f

/** 回放波形。播放头固定在视口中部，音频时间映射到左右两侧的波形柱。 */
@Composable
internal fun ScrollingPlaybackWaveform(
    peaks: List<Float>, positionMillis: Long, durationMillis: Long,
    playing: Boolean, modifier: Modifier = Modifier
) {
    val accent = MaterialTheme.colorScheme.primary
    val track = MaterialTheme.colorScheme.outlineVariant
    var previous by remember { mutableLongStateOf(positionMillis) }
    // 常规播放的小步更新走 110 ms 平滑插值；较远跳转或暂停使用 0 ms，拖动时显示实际落点。
    val cursor = animateFloatAsState(
        positionMillis.toFloat(),
        tween(
            if (playing && abs(positionMillis - previous) < 500) 110 else 0,
            easing = LinearEasing
        ), label = "waveform time"
    )
    SideEffect { previous = positionMillis }
    Canvas(modifier) {
        val center = cursor.value.coerceIn(0f, durationMillis.toFloat())
        // 固定 7 秒视窗以播放头居中，左边可对应负时间。绘制时只显示录音范围内的柱，避免起点附近假造幅度。
        val left = center - WaveformWindowMillis / 2
        // 绘制步长决定每根柱覆盖的时间区间，拖动定位需保持相同的时间比例。
        val step = 200f
        val first = floor(left / step).toInt()
        val middle = size.height / 2
        clipRect {
            for (bar in first..first + 36) {
                val start = bar * step
                if (start < 0 || start >= durationMillis) continue
                val x = (start + step / 2 - left) / WaveformWindowMillis * size.width
                val from = (start / durationMillis * peaks.size).toInt().coerceIn(0, peaks.size)
                val until = (((start + step) / durationMillis * peaks.size).toInt()
                    .coerceAtLeast(from + 1)).coerceAtMost(peaks.size)
                // 区间内取最大峰值，避免缩小显示时遗漏短促的高幅度信号。
                var peak = 0f
                for (i in from until until) peak = maxOf(peak, peaks[i])
                // 平方根让较小峰值更容易看见。柱高只用于显示，原音不变。
                val height = maxOf(2.dp.toPx(), sqrt(peak.coerceIn(0f, 1f)) * middle * .82f)
                val color =
                    if (x > size.width / 2) track else if (bar % 3 == 1) Color(0xFFD6AA94) else accent
                drawLine(
                    color, Offset(x, middle - height), Offset(x, middle + height),
                    minOf(6.dp.toPx(), size.width / 35 * .7f), StrokeCap.Round
                )
            }
        }
        drawLine(
            accent,
            Offset(size.width / 2, 0f),
            Offset(size.width / 2, size.height),
            2.dp.toPx(),
            StrokeCap.Round
        )
    }
}
