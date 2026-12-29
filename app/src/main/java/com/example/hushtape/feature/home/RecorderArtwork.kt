// 首页录音卡的装饰路径与运动。复用预解析轮廓，根据录音状态和页面可见性驱动移动及呼吸。

package com.example.hushtape.feature.home

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.unit.dp
import com.example.hushtape.R
import com.example.hushtape.ui.components.AppIcon
import com.example.hushtape.ui.motion.FlowingBlob
import com.example.hushtape.ui.motion.blobRotation
import com.example.hushtape.ui.motion.rememberBlobTime

/**
 * 首页录音插画的静态路径数据，绘制时按容器尺寸变换。
 * 路径与填充色取自 SVG 01 至 04，白色层由程序绘制。
 * 图层原点沿用 342 × 210 的设计坐标。
 */
private object RecorderHeroPaths {
    val hillPaint = androidx.compose.ui.graphics.Paint().apply {
        color = Color(0xFFB7907F)
        // SVG 04 的黑色投影透明度为 25%，偏移 (0, 4)，高斯标准差为 2。
        asFrameworkPaint().setShadowLayer(
            2.598076f,
            0f,
            4f,
            android.graphics.Color.argb(64, 0, 0, 0)
        )
    }
    // 原始矢量路径在对象初始化时解析，帧绘制只改变图层位置和裁剪范围。
    val layer1 =
        PathParser().parsePathString("M3 87.1188C0 39.1188 38 2.11879 85 16.1188C111 22.1188 123 -1.88121 155 0.118787C196 0.118787 221 36.1188 221 74.1188V127.119H0L3 87.1188Z")
            .toPath()
    val color1 = Color(0xFFF0E6E3)
    val layer2 =
        PathParser().parsePathString("M4.71513 76.2123C-9.28487 45.2123 9.71513 10.2123 37.7151 2.21228C71.7151 -7.78772 89.7151 18.2123 105.715 38.2123C118.715 56.2123 142.715 68.2123 147.715 97.2123H2.71513L4.71513 76.2123Z")
            .toPath()
    val color2 = Color(0xFFDBC4B9)
    val layer3 =
        PathParser().parsePathString("M0 25C0 8.33333 8.66667 0 26 0L131 2C172 3 174 26 202 26H316C333.333 26 342 35 342 53V146C342 163.333 333.333 172 316 172H26C8.66667 172 0 163.333 0 146V25Z")
            .toPath()
    val color3 = Color(0xFF916047)
    val layer4 =
        PathParser().parsePathString("M4 41.0315C37 16.0315 59 1.03151 86 0.0315079C116 -0.968492 141 22.0315 154 41.0315H4Z")
            .toPath()
    val color5 = Color(0xFFF9ECE6)
}

/** 首页录音主视觉。位移动画与路径绘制分离，容器约束决定缩放比例。 */
@Composable
internal fun RecorderArtwork(
    recording: Boolean,
    visible: Boolean,
    modifier: Modifier = Modifier
) {
    val blob = remember { FlowingBlob() }
    val blobPath = remember { androidx.compose.ui.graphics.Path() }
    val elapsed = rememberBlobTime(recording && visible)
    val translation = remember { Animatable(0f) }
    // 可见时播放状态切换动画，隐藏时直接对齐目标，避免返回首页后补播旧过渡。
    LaunchedEffect(recording, visible) {
        val target = if (recording) 1f else 0f
        if (visible) translation.animateTo(target, tween(320, easing = FastOutSlowInEasing))
        else translation.snapTo(target)
    }
    // 路径坐标以设计画布为基准，布局尺寸变化时统一换算。
    BoxWithConstraints(modifier) {
        val factor = maxWidth.value / 342f
        Canvas(Modifier.fillMaxSize()) {
            scale(size.width / 342f, size.height / 210f, pivot = Offset.Zero) {
                with(RecorderHeroPaths) {
                    translate(120f - 24f * translation.value, 12.881113f) {
                        drawPath(
                            layer1,
                            color1
                        )
                    }
                    translate(120.28487f - 16f * translation.value, 30.78772f) {
                        drawPath(
                            layer2,
                            color2
                        )
                    }
                    translate(0f, 38f) {
                        drawPath(layer3, color3)
                        clipPath(layer3) {
                            translate(
                                53f + 72f * translation.value,
                                130.96849f
                            ) { drawIntoCanvas { it.drawPath(layer4, hillPaint) } }
                        }
                    }
                    // 动态轮廓复用首页动画时钟，路径变形与静态图层平移分别计算。
                    blob.updatePath(blobPath, elapsed.value)
                    // Map the supplied 400x400 geometry around the fixed microphone.
                    translate(266.0658f - 66f, 133.30493f - 71.28f) {
                        scale(.33f, .3564f, pivot = Offset.Zero) {
                            rotate(blobRotation(elapsed.value), pivot = Offset(200f, 200f)) {
                                drawPath(blobPath, color5)
                            }
                        }
                    }
                }
            }
        }
        AppIcon(
            R.drawable.ms_mic, (38f * factor).dp,
            modifier = Modifier.offset((247.0658f * factor).dp, (114.30493f * factor).dp)
        )
    }
}
