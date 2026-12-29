// 录音装饰形状的数学生成器。复用角度、权重等预计算结果，随相位改变轮廓，避免动画每帧重建固定数据。

package com.example.hushtape.ui.motion

import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.runtime.*
import androidx.compose.ui.graphics.Path
import kotlin.math.*
import kotlinx.coroutines.isActive

/**
 * 录音装饰轮廓。每个凸起保存独立参数，绘制阶段按时间和采样角度计算半径。
 * 七个凸起的中心和宽度固定，振幅按不同相位变化。
 */
internal class FlowingBlob {
    private data class Bump(val angle: Double, val ampFreq: Double, val ampPhase: Double)

    private val bumps = List(7) { i ->
        Bump(
            i / 7.0 * PI * 2,
            10.4 + (i % 3) * .08, i / 7.0 * PI * 2
        )
    }
    private val angles = DoubleArray(201) { it / 200.0 * PI * 2 }
    private val cosines = DoubleArray(201) { cos(angles[it]) }
    private val sines = DoubleArray(201) { sin(angles[it]) }

    // 每个采样角度缓存 7 个凸起的影响。atan2(sin Δ, cos Δ) 把角差归到一圈内，避免经过 0/2π 时轮廓出现接缝。
    private val weights = Array(201) { i ->
        DoubleArray(7) { j ->
            val delta = angles[i] - bumps[j].angle
            val d = atan2(sin(delta), cos(delta))
            exp(-(d * d) / (2 * .30 * .30))
        }
    }
    private val amplitudes = DoubleArray(7)

    /** 更新已有路径，避免每帧为同一轮廓分配新的 Path。 */
    fun updatePath(path: Path, time: Double) {
        // 各凸起随时间只改变振幅，宽度和中心固定。在绘制循环中叠加固定权重，避免每帧重复求高斯指数。
        for (j in bumps.indices) amplitudes[j] =
            34 + 6 * sin(time * bumps[j].ampFreq + bumps[j].ampPhase)
        path.reset()
        for (i in 0..200) {
            var radius = 110.0
            for (j in bumps.indices) radius += amplitudes[j] * weights[i][j]
            // 把极坐标变成相对 (200, 200) 的画布坐标，四舍五入到 0.1 像素单位后组成闭合路径。
            val x = (round((200 + radius * cosines[i]) * 10) / 10).toFloat()
            val y = (round((200 + radius * sines[i]) * 10) / 10).toFloat()
            if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
        }
        path.close()
    }
}

// 旋转采用 CSS ease 曲线 cubic-bezier(.25,.1,.25,1)。
private val BlobSpinEase = CubicBezierEasing(.25f, .1f, .25f, 1f)

/** 将动画时间转换为装饰层的旋转角度。 */
internal fun blobRotation(seconds: Double, period: Double = 10.0, eased: Boolean = true): Float {
    val fraction = ((seconds % period) / period).toFloat()
    return (if (eased) BlobSpinEase.transform(fraction) else fraction) * 360f
}

/** 维护录音装饰的帧时间，供各轮廓和中心动画共享。 */
@Composable
internal fun rememberBlobTime(running: Boolean): State<Double> {
    val time = remember { mutableDoubleStateOf(0.0) }
    LaunchedEffect(running) {
        if (running) {
            // 按相邻帧时间差推进，动画速度不依赖屏幕刷新率。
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
