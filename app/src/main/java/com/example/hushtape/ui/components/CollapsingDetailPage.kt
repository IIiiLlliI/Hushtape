// 详情页滚动容器。分别布局头部和正文，把滚动位移用于放置阶段，避免每个像素都改变正文测量约束。

package com.example.hushtape.ui.components

import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.*
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.zIndex
import com.example.hushtape.ui.motion.LocalDetailContentExtent
import kotlin.math.roundToInt

/** 折叠详情布局。头部与正文分别测量，嵌套滚动连接协调头部偏移和正文滚动。 */
@Composable
internal fun CollapsingDetailPage(
    pageKey: Any? = null, header: @Composable ColumnScope.() -> Unit,
    content: @Composable ColumnScope.() -> Unit
) {
    var height by remember { mutableFloatStateOf(0f) }
    var offset by rememberSaveable { mutableFloatStateOf(0f) }
    var viewportHeight by remember { mutableFloatStateOf(0f) }
    var bodyHeight by remember(pageKey) { mutableStateOf<Int?>(null) }
    val gap = with(LocalDensity.current) { LayoutMetrics.Gap.toPx() }

    // 折叠距离同时受头部高度与内容溢出量约束，短内容不应在底部留下空白。
    fun collapseLimit(): Float = bodyHeight?.let {
        (height + it + gap - viewportHeight).coerceIn(0f, height)
    } ?: height

    fun move(delta: Float): Float {
        val old = offset
        offset = (offset + delta).coerceIn(-collapseLimit(), 0f)
        // 仅报告实际移动量，其余位移交给同一滚动链上的其他节点。
        return offset - old
    }

    val connection = rememberHeaderScroll(::move)
    // 两个直接子项的顺序与测量阶段的下标对应。
    Layout(
        modifier = Modifier.fillMaxSize().clipToBounds().pageInsets()
            .nestedScroll(connection), content = {
            Column(
                Modifier.fillMaxWidth().zIndex(1f),
                verticalArrangement = Arrangement.spacedBy(LayoutMetrics.Gap), content = header
            )
            CompositionLocalProvider(LocalDetailContentExtent provides { bodyHeight = it }) {
                Column(Modifier.fillMaxSize(), content = content)
            }
        }) { children, constraints ->
        viewportHeight = constraints.maxHeight.toFloat()
        val top =
            children[0].measure(constraints.copy(minHeight = 0, maxHeight = Constraints.Infinity))
        height = top.height.toFloat()
        val body = children[1].measure(constraints)
        layout(constraints.maxWidth, constraints.maxHeight) {
            // 调整的是两个已测量区域的放置位置。切换正文页或滚动时仍对最新可折叠范围做裁剪。
            val y = offset.coerceIn(-collapseLimit(), 0f).roundToInt()
            top.placeRelativeWithLayer(0, y, zIndex = 1f)
            body.placeRelativeWithLayer(0, top.height + y + gap.roundToInt())
        }
    }
}

@Composable
internal fun rememberHeaderScroll(move: (Float) -> Float): NestedScrollConnection {
    val currentMove by rememberUpdatedState(move)
    // 上滑先折叠头部，剩余交给正文；下滑先让正文回顶部，余量用于展开头部。
    return remember {
        object : NestedScrollConnection {
            override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset =
                if (available.y < 0) Offset(0f, currentMove(available.y)) else Offset.Zero

            override fun onPostScroll(
                consumed: Offset,
                available: Offset,
                source: NestedScrollSource
            ): Offset =
                if (available.y > 0) Offset(0f, currentMove(available.y)) else Offset.Zero
        }
    }
}
