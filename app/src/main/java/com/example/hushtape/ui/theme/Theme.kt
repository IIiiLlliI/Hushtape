package com.example.hushtape.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

private val Paper = Color(0xFFFFFFFF)
private val Fog = Color(0xFFF5F3F2)
private val Walnut = Color(0xFF7B4935)
private val Clay = Color(0xFFF1DDD3)
private val Charcoal = Color(0xFF251D19)

private val RecorderColors = lightColorScheme(
    primary = Walnut, onPrimary = Paper, primaryContainer = Clay, onPrimaryContainer = Color(0xFF613626),
    secondary = Color(0xFF70594D), onSecondary = Paper, secondaryContainer = Color(0xFFF9ECE6),
    onSecondaryContainer = Color(0xFF39291F), tertiary = Color(0xFF665849), tertiaryContainer = Color(0xFFF2E7DA),
    background = Fog, surface = Paper, surfaceContainerLowest = Paper,
    surfaceContainerLow = Paper, surfaceContainer = Fog, surfaceContainerHigh = Color(0xFFEEEAE8),
    surfaceContainerHighest = Color(0xFFE1D9D5), surfaceVariant = Color(0xFFEEEAE8),
    onBackground = Charcoal, onSurface = Charcoal, onSurfaceVariant = Color(0xFF6C5E57),
    outline = Color(0xFF817771), outlineVariant = Color(0xFFE1D9D5), surfaceTint = Walnut,
)

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun HushtapeTheme(content: @Composable () -> Unit) {
    MaterialExpressiveTheme(
        colorScheme = RecorderColors,
        motionScheme = MotionScheme.expressive(),
        shapes = Shapes(medium = RoundedCornerShape(16.dp), large = RoundedCornerShape(24.dp),
            extraLarge = RoundedCornerShape(32.dp)),
        typography = Typography,
        content = content,
    )
}
