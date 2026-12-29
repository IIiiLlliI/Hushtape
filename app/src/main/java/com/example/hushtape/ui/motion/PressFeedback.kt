package com.example.hushtape.ui.motion

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import com.example.hushtape.ui.theme.HushtapeMotion
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest

/**
 * 根据交互源的按压状态生成缩放动画，禁用时恢复原尺寸。
 *
 * @param interactions 与可点击控件共用的交互源。
 * @param pressedScale 按下时相对原尺寸的目标倍率。
 */
@Composable
internal fun rememberPressScale(
    interactions: MutableInteractionSource,
    pressedScale: Float,
    enabled: Boolean = true,
): State<Float> {
    // MenuRow 的 clickable 同时负责点击和按压状态，禁用时忽略尚未结束的按压。
    val pressed by interactions.collectIsPressedAsState()
    val compress = enabled && pressed
    return animateFloatAsState(
        targetValue = if (compress) pressedScale else 1f,
        animationSpec = if (compress) HushtapeMotion.Press else HushtapeMotion.Release,
        label = "press scale",
    )
}

/** 在图层中等比缩放，保留原有布局占位。 */
internal fun Modifier.pressScale(scale: State<Float>) = graphicsLayer {
    scaleX = scale.value
    scaleY = scale.value
}

/**
 * 将弹性缩放映射为卡片的横向和纵向拉伸，不改变布局占位。
 *
 * 归一化分母 0.22 与 [rememberElasticPressScale] 的目标倍率 1.22 绑定。
 * 保留超出目标范围的进度，避免截断弹簧动画的回弹。
 */
internal fun Modifier.cardStretch(scale: State<Float>) = graphicsLayer {
    val stretch = (scale.value - 1f) / .22f
    scaleX = 1f + stretch * .035f
    scaleY = 1f + stretch * .09f
}

/**
 * 在 Initial 阶段观察按压，不消费触摸事件，允许子控件独立处理点击。
 *
 * 每个 Press 对应一次 Release 或 Cancel。位移超过系统 touchSlop 或手势中断时取消反馈。
 * Release 仅结束按压状态，点击判定由调用方的手势修饰符负责。
 *
 * @param source 接收按下及对应的释放或取消事件。
 * @param enabled 是否响应新的按压。
 * @param includeDown 根据落点和组件尺寸决定是否响应。坐标相对于组件左上角，单位均为像素。
 */
internal fun Modifier.immediateCardPress(
    source: MutableInteractionSource, enabled: Boolean = true,
    includeDown: (Offset, androidx.compose.ui.unit.IntSize) -> Boolean = { _, _ -> true }
) = pointerInput(source, enabled) {
    awaitEachGesture {
        // 子控件可能已消费按下事件，外层卡片仍需收到同一次按压反馈。
        val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
        if (!enabled || !includeDown(down.position, size)) return@awaitEachGesture
        val press = PressInteraction.Press(down.position)
        source.tryEmit(press)
        // 默认按取消处理，仅在收到初始触点的抬起事件后标记为正常释放。
        var released = false
        try {
            while (true) {
                // 仅跟踪初始触点。触点丢失时由 finally 补发 Cancel。
                val change =
                    awaitPointerEvent(PointerEventPass.Final).changes.firstOrNull { it.id == down.id }
                        ?: break
                if (!change.pressed) {
                    released = true; break
                }
                if ((change.position - down.position).getDistance() > viewConfiguration.touchSlop) break
            }
        } finally {
            source.tryEmit(
                if (released) PressInteraction.Release(press) else PressInteraction.Cancel(
                    press
                )
            )
        }
    }
}

/**
 * 合并同一交互源上的活动按压，最后一次释放或取消后延迟 110 ms 回弹。
 *
 * 目标倍率同时用于 [Modifier.cardStretch] 的拉伸进度换算。
 */
@Composable
internal fun rememberElasticPressScale(
    interactions: MutableInteractionSource,
    enabled: Boolean = true
): State<Float> {
    var expanded by remember { mutableStateOf(false) }
    // 交互源变更时取消旧的事件收集与延迟回弹，活动按压集合只属于当前交互源。
    LaunchedEffect(interactions, enabled) {
        if (!enabled) {
            expanded = false; return@LaunchedEffect
        }
        // 按 Press 实例配对，避免单个触点释放时重置其他按压。
        val presses = mutableSetOf<PressInteraction.Press>()
        interactions.interactions.collectLatest { interaction ->
            when (interaction) {
                is PressInteraction.Press -> presses.add(interaction)
                is PressInteraction.Release -> presses.remove(interaction.press)
                is PressInteraction.Cancel -> presses.remove(interaction.press)
            }
            // 新事件通过 collectLatest 取消待执行的回弹。
            if (presses.isNotEmpty()) expanded = true
            else {
                delay(110); expanded = false
            }
        }
    }
    return animateFloatAsState(
        if (enabled && expanded) 1.22f else 1f,
        spring(dampingRatio = 0.57f, stiffness = 500f), label = "elastic button"
    )
}
