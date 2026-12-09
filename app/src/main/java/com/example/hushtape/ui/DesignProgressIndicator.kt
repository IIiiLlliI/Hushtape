package com.example.hushtape.ui

import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.foundation.layout.height
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun DesignProgressIndicator(progress: () -> Float, modifier: Modifier = Modifier) {
    val stroke = with(LocalDensity.current) { Stroke(width = 2.dp.toPx(), cap = StrokeCap.Round) }
    LinearWavyProgressIndicator(progress = { progress().coerceIn(0f, 1f) }, modifier = modifier.height(16.dp),
        stroke = stroke, trackStroke = stroke, amplitude = { 0.45f }, wavelength = 12.dp, stopSize = 0.dp,
        color = MaterialTheme.colorScheme.primary, trackColor = MaterialTheme.colorScheme.outlineVariant)
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun DesignProgressIndicator(modifier: Modifier = Modifier) {
    val stroke = with(LocalDensity.current) { Stroke(width = 2.dp.toPx(), cap = StrokeCap.Round) }
    LinearWavyProgressIndicator(modifier = modifier.height(16.dp), stroke = stroke, trackStroke = stroke,
        amplitude = 0.45f, wavelength = 12.dp, color = MaterialTheme.colorScheme.primary,
        trackColor = MaterialTheme.colorScheme.outlineVariant)
}
