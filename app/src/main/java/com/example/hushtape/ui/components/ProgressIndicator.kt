// 封装 Material 3 波浪进度条。有确定进度和等待两种入口，数值和任务结果由调用方提供。

package com.example.hushtape.ui.components

import androidx.compose.foundation.layout.height
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp

/** 确定进度的波形进度条。进度来自调用方，组件统一设置轨道和波形笔触。 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun AppProgressIndicator(progress: () -> Float, modifier: Modifier = Modifier) {
    val stroke = with(LocalDensity.current) { Stroke(width = 2.dp.toPx(), cap = StrokeCap.Round) }
    LinearWavyProgressIndicator(
        progress = { progress().coerceIn(0f, 1f) },
        modifier = modifier.height(16.dp),
        stroke = stroke,
        trackStroke = stroke,
        amplitude = { 0.45f },
        wavelength = 12.dp,
        stopSize = 0.dp,
        color = MaterialTheme.colorScheme.primary,
        trackColor = MaterialTheme.colorScheme.outlineVariant
    )
}

/** 等待状态使用不定进度动画，与确定进度版本共用笔触尺寸。 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun AppProgressIndicator(modifier: Modifier = Modifier) {
    val stroke = with(LocalDensity.current) { Stroke(width = 2.dp.toPx(), cap = StrokeCap.Round) }
    LinearWavyProgressIndicator(
        modifier = modifier.height(16.dp), stroke = stroke, trackStroke = stroke,
        amplitude = 0.45f, wavelength = 12.dp, color = MaterialTheme.colorScheme.primary,
        trackColor = MaterialTheme.colorScheme.outlineVariant
    )
}
