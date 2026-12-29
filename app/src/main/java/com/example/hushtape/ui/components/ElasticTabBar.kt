package com.example.hushtape.ui.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * 主页导航和录音详情页共用的等宽标签栏。
 *
 * BoxWithConstraints 根据可用宽度分配等宽标签，内部按绘制顺序叠放三层。
 * - 胶囊背景层负责位移和缩放。
 * - 普通标签层提供完整内容、点击区域和选中语义。
 * - 高亮标签层复用 [item]，按胶囊轮廓裁剪，只覆盖选中区域的文字和图标。
 *
 * 胶囊位置按逻辑索引连续变化，每个单位对应一个标签宽度。
 * 按压预览、拖动和页面滑动仅影响绘制位置，无障碍选中状态始终取自 [selected]。
 *
 * @param selected 调用方确认的选中索引，范围为 0 until count。
 * @param count 标签数量，必须大于 0。
 * @param onSelect 点击成立或拖动结束时提交目标索引，目标未变化时不回调。
 * @param followPosition 提供分页器的连续索引，返回 null 表示停止跟随。
 * @param item 普通层与高亮层分别调用，布局必须一致，以保证遮罩边缘对齐。
 */
@Composable
internal fun ElasticTabBar(
    selected: Int, count: Int, onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier, height: Dp, containerColor: Color, indicatorColor: Color,
    followPosition: () -> Float? = { null }, shadowElevation: Dp = 0.dp,
    item: @Composable (Int, Color, Modifier) -> Unit
) {
    val dark = MaterialTheme.colorScheme.onSurface
    val accent = MaterialTheme.colorScheme.primary
    // pressedTab 控制预览目标，tapPulse 在松手后延长放大反馈。
    var pressedTab by remember { mutableStateOf<Int?>(null) }
    var tapPulse by remember { mutableStateOf(false) }
    var pulseJob by remember { mutableStateOf<Job?>(null) }
    val scope = rememberCoroutineScope()
    var dragActive by remember { mutableStateOf(false) }
    // 导航容器和胶囊共享展开条件，分别使用独立的缩放幅度与弹簧参数。
    val expanded = pressedTab != null || tapPulse || dragActive
    val barScale by animateFloatAsState(
        if (expanded) 1.025f else 1f,
        spring(dampingRatio = 0.65f, stiffness = 550f), label = "navigation press"
    )
    val indicatorScale by animateFloatAsState(
        if (expanded) 1.22f else 1f,
        spring(dampingRatio = 0.57f, stiffness = 500f), label = "indicator press"
    )
    Box(
        modifier
            .fillMaxWidth()
            .graphicsLayer { scaleX = barScale; scaleY = barScale }
            .shadow(shadowElevation, CircleShape, clip = false)
            .background(containerColor, CircleShape)) {
        BoxWithConstraints(Modifier
            .padding(3.dp)
            .fillMaxWidth()) {
            // 槽宽基于扣除内边距后的可用宽度。布局使用 dp，指针位移使用 px。
            val slotWidth = maxWidth / count
            val slotPixels = with(LocalDensity.current) { slotWidth.toPx() }
            val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
            // RTL 布局下，像素位移与逻辑索引增量方向相反。
            val direction = if (rtl) -1 else 1
            // 拖动位置保留至动画起点同步完成。
            var dragPosition by remember { mutableStateOf<Float?>(null) }
            val position = remember { Animatable(selected.toFloat()) }
            // 按压目标仅用于预览。手势取消后若页面未切换，动画目标恢复为已选项。
            val target = (pressedTab ?: selected).toFloat()
            // 跟随协程与标签栏同生命周期，通过最新回调读取页面进度，避免重组时重启收集。
            val follower by rememberUpdatedState(followPosition)
            // 跟随分页器时同步动画位置，防止跟随结束后跳回旧值。直接操作标签栏期间暂停同步。
            LaunchedEffect(Unit) {
                androidx.compose.runtime.snapshotFlow { follower() }.collect { external ->
                    if (!dragActive && pressedTab == null && !tapPulse) {
                        if (external != null) position.snapTo(external)
                    }
                }
            }
            // 背景与高亮遮罩共用绘制位置，优先级为拖动、页面跟随、内部动画。
            val visualPosition = {
                dragPosition
                    ?: (if (!dragActive && pressedTab == null && !tapPulse) follower() else null)
                    ?: position.value
            }
            // 松手时的连续索引，仅用于恢复动画起点。
            var releasedFrom by remember { mutableStateOf<Float?>(null) }
            LaunchedEffect(target, releasedFrom) {
                val release = releasedFrom
                if (release != null) {
                    // snapTo 完成前保留 dragPosition，避免绘制出旧的动画位置。
                    position.snapTo(release)
                    dragPosition = null
                    dragActive = false
                    // 清空 releasedFrom 后重新触发 LaunchedEffect，向最新目标回弹。
                    releasedFrom = null
                    return@LaunchedEffect
                }
                position.animateTo(target, spring(dampingRatio = 0.62f, stiffness = 410f))
            }
            // dx 为本次拖动的像素增量，按单个标签的实际宽度换算为索引增量。
            val dragState = rememberDraggableState { dx ->
                if (slotPixels > 0f) {
                    dragPosition = ((dragPosition ?: position.value) + direction * dx / slotPixels)
                        .coerceIn(0f, (count - 1).toFloat())
                }
            }
            Box(
                Modifier
                    .fillMaxWidth()
                    // 按下预览与横向拖动共用容器。此处只记录落点，点击提交由各标签的 selectable 处理。
                    .pointerInput(rtl, slotPixels) {
                        awaitEachGesture {
                            val down = awaitFirstDown(
                                requireUnconsumed = false,
                                pass = PointerEventPass.Initial
                            )
                            // 触点横坐标以左边缘为原点，RTL 下需反转标签索引。
                            val slot = (down.position.x / (size.width.toFloat() / count))
                                .toInt().coerceIn((0 until count))
                            pressedTab = if (rtl) (count - 1) - slot else slot
                            try {
                                do {
                                    val event = awaitPointerEvent(PointerEventPass.Final)
                                } while (event.changes.any { it.id == down.id && it.pressed })
                            } finally {
                                pressedTab = null
                            }
                        }
                    }
                    .draggable(
                        state = dragState,
                        orientation = Orientation.Horizontal,
                        onDragStarted = {
                            // 连续拖动优先沿用尚未交接的拖动位置，并撤销上次松手留下的动画起点。
                            val start = dragPosition ?: position.value
                            releasedFrom = null
                            dragPosition = start
                            dragActive = true
                        },
                        onDragStopped = {
                            // 仅对提交给页面的索引取整，动画起点保留小数精度。
                            val destination =
                                dragPosition?.roundToInt()?.coerceIn((0 until count)) ?: selected
                            releasedFrom = dragPosition ?: position.value
                            if (destination != selected) onSelect(destination)
                        },
                    )
            ) {
                // 胶囊背景只占一个标签宽度，图层平移不会改变上层标签的命中区域。
                Box(
                    Modifier
                        .width(slotWidth)
                        .height(height)
                        .graphicsLayer {
                            translationX = slotWidth.toPx() * visualPosition() * direction
                            scaleX = indicatorScale
                            scaleY = indicatorScale
                        }
                        .background(indicatorColor, CircleShape))
                // 普通标签层是唯一的选择组，每项接收等宽布局约束和独立的 Tab 语义。
                Row(Modifier
                    .fillMaxWidth()
                    .selectableGroup()) {
                    repeat(count) { index ->
                        item(
                            index, dark,
                            Modifier
                                .weight(1f)
                                .height(height)
                                .selectable(
                                    selected = index == selected,
                                    interactionSource = null,
                                    indication = null,
                                    role = Role.Tab,
                                    onClick = {
                                        if (index != selected) onSelect(index)
                                        // 连续点击时由最后一次点击决定回弹时机，避免旧任务提前结束反馈。
                                        pulseJob?.cancel()
                                        tapPulse = true
                                        pulseJob = scope.launch {
                                            delay(if (index == selected) 110 else 180)
                                            tapPulse = false
                                        }
                                    },
                                )
                        )
                    }
                }
                // 交互与无障碍语义由底层承载，高亮层仅参与绘制，避免重复朗读。
                Box(Modifier
                    .matchParentSize()
                    .clearAndSetSemantics { }
                    .drawWithCache {
                        val width = size.width / count
                        val height = size.height
                        // 缓存遮罩路径对象。位置和缩放在绘制阶段读取，每帧复用路径并更新轮廓。
                        val mask = Path()
                        onDrawWithContent {
                            val offset = visualPosition() * width
                            // 裁剪路径使用画布左上角坐标，RTL 布局以最右侧标签的左边界为起点。
                            val left = if (rtl) size.width - width - offset else offset
                            val scale = indicatorScale
                            // 遮罩与胶囊共用中心缩放原点，边界按宽高增量的一半向两侧扩展。
                            val horizontalGrowth = width * (scale - 1f) / 2f
                            val verticalGrowth = height * (scale - 1f) / 2f
                            mask.rewind()
                            mask.addRoundRect(
                                RoundRect(
                                    Rect(
                                        left - horizontalGrowth, -verticalGrowth,
                                        left + width + horizontalGrowth, height + verticalGrowth
                                    ),
                                    CornerRadius(height * scale / 2f),
                                )
                            )
                            clipPath(mask) { this@onDrawWithContent.drawContent() }
                        }
                    }) {
                    // 单独记录高亮标签的绘制指令，移动遮罩时可复用，也无需强制创建离屏缓冲区。
                    Row(Modifier
                        .matchParentSize()
                        .graphicsLayer()) {
                        repeat(count) { index ->
                            item(index, accent, Modifier
                                .weight(1f)
                                .fillMaxHeight())
                        }
                    }
                }
            }
        }
    }
}
