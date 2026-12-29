// 自定义垂直滚动测量与放置，让内部卡片弹性外扩时仍可见，同时保持真实内容决定滚动范围。

package com.example.hushtape.ui.motion

import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.rememberScrollableState
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.gestures.scrollable
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.layout
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.Constraints
import kotlin.math.roundToInt
import kotlinx.coroutines.launch

internal val LocalDetailContentExtent = staticCompositionLocalOf<(Int) -> Unit> { {} }

/**
 * 自定义滚动布局，允许子项阴影和按压形变越过视口边界。
 * 滚动层不附加矩形裁剪或底色，保留悬浮圆角卡片的外缘。
 */
@Composable
internal fun Modifier.unclippedVerticalScroll(): Modifier {
    var offset by rememberSaveable { mutableFloatStateOf(0f) }
    var maximum by remember { mutableFloatStateOf(0f) }
    val scope = rememberCoroutineScope()
    val report = LocalDetailContentExtent.current
    // 滚动回调只消费边界内的位移，剩余量可供父级折叠或回弹。
    val scroll = rememberScrollableState { delta ->
        val previous = offset
        offset = (offset - delta).coerceIn(0f, maximum)
        previous - offset
    }
    return this.scrollable(scroll, Orientation.Vertical).semantics {
        // 自定义滚动同样需要向无障碍暴露当前位置、上限与滚动动作，不能只处理手势事件。
        verticalScrollAxisRange = ScrollAxisRange({ offset }, { maximum })
        scrollBy { _, y -> scope.launch { scroll.scrollBy(y) }; true }
    }.layout { measurable, constraints ->
        // 子内容先在不限制高度的约束下测出完整长度，再减去视窗高度求可滚动上限；正文短于视窗时上限为零。
        // 子项按完整内容高度测量，视口高度仍受父约束限制。
        val content =
            measurable.measure(constraints.copy(minHeight = 0, maxHeight = Constraints.Infinity))
        report(content.height)
        val height = if (constraints.hasBoundedHeight) constraints.maxHeight else content.height
        maximum = (content.height - height).coerceAtLeast(0).toFloat()
        layout(content.width, height) {
            content.placeRelativeWithLayer(
                0,
                -offset.coerceIn(0f, maximum).roundToInt()
            )
        }
    }
}
