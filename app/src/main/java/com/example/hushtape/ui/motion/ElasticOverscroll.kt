// 消费滚动边界后的剩余拖动，形成可回弹位移；位移只影响绘制位置，常规滚动仍交给内部滚动控件。

package com.example.hushtape.ui.motion

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.foundation.gestures.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import kotlin.math.abs
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/**
 * 列表边缘的弹性位移。拖动过程中累计剩余滚动量，释放时回弹并判断是否触发底部操作。
 * 父级只接收子项未消费的位移。
 * 独立观察抬起事件，无惯性或列表为空时也能触发回弹。
 */
@Composable
internal fun Modifier.elasticVerticalOverscroll(
    enabled: Boolean,
    onBottomRebound: () -> Unit = {}
): Modifier {
    var offset by remember { mutableFloatStateOf(0f) }
    var touching by remember { mutableStateOf(false) }
    var bounce by remember { mutableStateOf<Job?>(null) }
    val scope = rememberCoroutineScope()
    val limit = with(LocalDensity.current) { 140.dp.toPx() }
    val threshold = with(LocalDensity.current) { 48.dp.toPx() }
    val afterBottom by rememberUpdatedState(onBottomRebound)
    // 禁用时清理上次手势的动画状态，避免重新启用后保留偏移。
    LaunchedEffect(enabled) {
        if (!enabled) {
            bounce?.cancel(); offset = 0f; touching = false
        }
    }
    val scroll = rememberScrollableState { delta ->
        if (!enabled || !touching) 0f
        else {
            val previous = offset
            // 剩余拖动按当前拉伸量逐渐衰减，偏移越大，同样手指位移增加的拉伸越小；随后限制最大距离。
            offset = (offset + delta * .45f / (1f + abs(offset) / limit))
                .coerceIn(-limit, limit)
            if (previous != offset) delta else 0f
        }
    }
    val noFling = remember {
        object : FlingBehavior {
            override suspend fun ScrollScope.performFling(initialVelocity: Float): Float = 0f
        }
    }
    return this.pointerInput(enabled) {
        if (!enabled) return@pointerInput
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
            bounce?.cancel()
            touching = true
            try {
                do {
                    val event = awaitPointerEvent(PointerEventPass.Final)
                } while (event.changes.any { it.id == down.id && it.pressed })
            } finally {
                touching = false
                // 在松手前记录是否越过底部阈值。先回弹，再发加载请求，避免内容插入阻塞当前手势回弹。
                val loadMore = offset < -threshold
                if (offset != 0f) bounce = scope.launch {
                    Animatable(offset).animateTo(
                        0f,
                        spring(dampingRatio = .68f, stiffness = 350f)
                    ) { offset = value }
                    if (loadMore) afterBottom()
                }
            }
        }
    }.scrollable(scroll, Orientation.Vertical, enabled = enabled, flingBehavior = noFling)
        .graphicsLayer { translationY = offset }
}
