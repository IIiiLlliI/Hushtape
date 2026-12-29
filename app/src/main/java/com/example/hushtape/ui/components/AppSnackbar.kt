package com.example.hushtape.ui.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.example.hushtape.R
import com.example.hushtape.ui.theme.HushtapeMotion

/**
 * 在独立的 Popup 中展示 [host] 的当前消息，避免被页面滚动或父布局裁剪影响。
 *
 * Popup 控制窗口位置，SnackbarHost 承载消息生命周期，Surface 绘制带勾选图标的胶囊提示。
 * 录音、导出和转写页面各自提供消息状态，组件内部不维护额外队列。
 *
 * 消息的排队和显示时长由 SnackbarHost 管理。没有消息时不创建弹出窗口。
 */
@Composable
internal fun AppSnackbar(host: SnackbarHostState, modifier: Modifier = Modifier) {
    if (host.currentSnackbarData == null) return
    val density = LocalDensity.current
    // 窗口底部偏移量以像素计，包含系统导航栏和应用底部预留空间。
    val bottom =
        with(density) { 100.dp.roundToPx() } + WindowInsets.navigationBars.getBottom(density)
    // 提示相对窗口底部居中，与宿主 Box 的位置无关。导航栏高度变化时重建定位器。
    val position = remember(bottom) {
        object : androidx.compose.ui.window.PopupPositionProvider {
            override fun calculatePosition(
                anchorBounds: androidx.compose.ui.unit.IntRect,
                windowSize: androidx.compose.ui.unit.IntSize, layoutDirection: LayoutDirection,
                popupContentSize: androidx.compose.ui.unit.IntSize
            ): androidx.compose.ui.unit.IntOffset =
                androidx.compose.ui.unit.IntOffset(
                    (windowSize.width - popupContentSize.width) / 2,
                    (windowSize.height - popupContentSize.height - bottom).coerceAtLeast(0)
                )
        }
    }
    Box(modifier) {
        // 提示窗口不获取焦点，避免打断当前页面的输入。
        androidx.compose.ui.window.Popup(
            popupPositionProvider = position,
            properties = androidx.compose.ui.window.PopupProperties(
                focusable = false,
                clippingEnabled = false
            )
        ) {
            SnackbarHost(host) { data ->
                // 每条新消息从下方 6 dp 处上移，避免沿用上一条消息结束时的动画位置。
                val lift = remember(data) { Animatable(6f) }
                LaunchedEffect(data) { lift.animateTo(0f, tween(HushtapeMotion.SameLevelMillis)) }
                Surface(Modifier
                    .graphicsLayer { translationY = lift.value.dp.toPx() }
                    .padding(horizontal = 18.dp, vertical = 8.dp),
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.primary,
                    contentColor = MaterialTheme.colorScheme.onPrimary) {
                    Row(
                        Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(7.dp)
                    ) {
                        Image(
                            painterResource(R.drawable.ms_check_circle), null, Modifier.size(22.dp),
                            colorFilter = ColorFilter.tint(MaterialTheme.colorScheme.onPrimary)
                        )
                        Text(data.visuals.message, style = MaterialTheme.typography.labelLarge)
                    }
                }
            }
        }
    }
}
