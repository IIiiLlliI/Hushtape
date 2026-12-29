// Compose Material 3 Expressive 主题入口。主题提供页面共享的颜色、排版与形状上下文。

package com.example.hushtape.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.unit.dp

internal val SurfaceGray = Color(0xFFEBEBEB)
private val Paper = Color(0xFFFFFFFF)
private val Fog = Color(0xFFF5F3F2)
private val Walnut = Color(0xFF7B4935)
private val Clay = Color(0xFFF1DDD3)
private val Charcoal = Color(0xFF251D19)

/** 页面与公共控件使用的 Material 配色，背景、容器和前景色按角色配对。 */
private val RecorderColors = lightColorScheme(
    primary = Walnut,
    onPrimary = Paper,
    primaryContainer = Clay,
    onPrimaryContainer = Color(0xFF613626),
    secondary = Color(0xFF70594D),
    onSecondary = Paper,
    secondaryContainer = Color(0xFFF9ECE6),
    onSecondaryContainer = Color(0xFF39291F),
    tertiary = Color(0xFF665849),
    tertiaryContainer = Color(0xFFF2E7DA),
    background = Fog,
    surface = Paper,
    surfaceContainerLowest = Paper,
    surfaceContainerLow = Paper,
    surfaceContainer = Fog,
    surfaceContainerHigh = Color(0xFFEEEAE8),
    surfaceContainerHighest = Color(0xFFE1D9D5),
    surfaceVariant = Color(0xFFEEEAE8),
    onBackground = Charcoal,
    onSurface = Charcoal,
    onSurfaceVariant = Color(0xFF6C5E57),
    outline = Color(0xFF817771),
    outlineVariant = Color(0xFFE1D9D5),
    surfaceTint = Walnut,
)

/** 应用主题入口。将配色、排版和形状作用于整个页面树。 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun HushtapeTheme(content: @Composable () -> Unit) {
    val shapes = Shapes(
        medium = RoundedCornerShape(16.dp), large = RoundedCornerShape(24.dp),
        extraLarge = RoundedCornerShape(32.dp)
    )
    // Studio 预览加载的 Material 3 可能缺少 MotionScheme.expressive()。
    // 预览环境使用普通 MaterialTheme，运行时使用 Expressive 主题。
    if (LocalInspectionMode.current) {
        MaterialTheme(
            colorScheme = RecorderColors,
            shapes = shapes,
            typography = Typography,
            content = content
        )
    } else {
        MaterialExpressiveTheme(
            colorScheme = RecorderColors,
            motionScheme = MotionScheme.expressive(),
            shapes = shapes,
            typography = Typography,
            content = content,
        )
    }
}
