// 录音详情的双层动效与装饰音柱。该动画表达录音状态，实际输入幅度取自独立的实时波形流。

package com.example.hushtape.feature.detail

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.unit.dp
import com.example.hushtape.ui.motion.FlowingBlob
import com.example.hushtape.ui.motion.blobRotation
import com.example.hushtape.ui.motion.rememberBlobTime

/** 实时录音插画。流动轮廓与中心图形共用绘制坐标，旋转和脉动分别计算。 */
@Composable
internal fun LiveRecorderArtwork(recording: Boolean, paused: Boolean, visible: Boolean) {
    val blob = remember { FlowingBlob() }
    val inner = remember { Path() }
    val outer = remember { Path() }
    // 随机相位和周期仅在图形进入组合时生成，帧更新与暂停恢复沿用同一组波形参数。
    val bars = remember {
        List(11) { i ->
            val distance = kotlin.math.abs(i - 5) / 5.0
            Triple(
                .6 + kotlin.random.Random.nextDouble() * .6,
                kotlin.random.Random.nextDouble() * 1.2, 1.0 - distance * .65
            )
        }
    }
    val time = rememberBlobTime(recording && visible)
    val opacity =
        animateFloatAsState(if (paused) .45f else .9f, tween(240), label = "live blob opacity")
    Box(Modifier.size(268.dp, 243.dp)) {
        Canvas(Modifier.fillMaxSize()) {
            val t = time.value
            // 两层轮廓共享时间源，但以不同速率更新路径，重复使用各自的 Path。
            blob.updatePath(outer, t * .67 + .16)
            blob.updatePath(inner, t)
            val outerRotation = blobRotation(t, period = 14.0, eased = false) + 16f
            val innerRotation = blobRotation(t, period = 9.0)
            scale(size.width / 268f, size.height / 243f, pivot = Offset.Zero) {
                translate(134f, 121.5f) {
                    scale(.78f, .78f, pivot = Offset.Zero) {
                        // 围绕局部原点旋转外层，避免改变中心图形的位置。
                        rotate(outerRotation, pivot = Offset.Zero) {
                            translate(-200f, -200f) {
                                drawPath(
                                    outer,
                                    Color(0xFFF0E6E3).copy(alpha = opacity.value)
                                )
                            }
                        }
                    }
                    scale(.58f, .58f, pivot = Offset.Zero) {
                        rotate(innerRotation, pivot = Offset.Zero) {
                            translate(-200f, -200f) {
                                drawPath(
                                    inner,
                                    Color(0xFF916047).copy(alpha = opacity.value)
                                )
                            }
                        }
                    }
                    // 各波形柱独立计时，中间柱的振幅范围较大。
                    // 中央波形为装饰动画，柱高取自周期和相位，与麦克风采集的实时电平分开绘制。
                    for (i in bars.indices) {
                        val (duration, phase, maxHeight) = bars[i]
                        val cycle = ((t + phase) / duration) % 1.0
                        val pulse = .5 - .5 * kotlin.math.cos(cycle * kotlin.math.PI * 2)
                        val height = (34 * (.15 + (maxHeight - .15) * pulse)).toFloat()
                        val x = (i - 5) * 6f
                        drawLine(
                            Color.White.copy(alpha = if (paused) .7f else 1f),
                            Offset(x, -height / 2),
                            Offset(x, height / 2),
                            3f,
                            StrokeCap.Round
                        )
                    }
                }
            }
        }
    }
}
