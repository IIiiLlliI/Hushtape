// 将拖拽会话、选中的录音和命中的分类集中维护。拖动时可绘制选中条目覆盖层；释放后由调用方提交分类归属。

package com.example.hushtape.feature.home

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.dp
import com.example.hushtape.R
import com.example.hushtape.feature.shortDuration
import com.example.hushtape.recording.storage.FolderCatalog
import com.example.hushtape.recording.storage.SavedRecording
import com.example.hushtape.ui.components.AppBottomSheet
import com.example.hushtape.ui.components.ConfirmationContent
import com.example.hushtape.ui.components.LayoutMetrics
import com.example.hushtape.ui.components.ListRow

/** 拖动浮层使用的录音快照，保留来源位置以支持取消归位。 */
internal data class GatheredRecording(val recording: SavedRecording, val bounds: Rect)

/**
 * 分类编辑会话。录音列表登记可见行，分类栏登记目标区域，浮层消费当前拖动快照。
 *
 * selected 保存跨行选择，gathered 仅在拖动或归位期间保留卡片快照。
 * 来源列表位置和头部偏移共同决定归位终点，分类命中使用根布局坐标。
 */
@Stable
internal class ClassificationEditor(private val headerOffset: MutableFloatState) {
    var editing by mutableStateOf(false)
    var selected by mutableStateOf(setOf<String>())
    var gathered by mutableStateOf<List<GatheredRecording>>(emptyList())
    var pointer by mutableStateOf(Offset.Zero)
    var origin by mutableStateOf(Offset.Zero)
    var gatheredOrigin = Offset.Zero
    var hovered by mutableStateOf<String?>(null)
    var categoryViewport by mutableStateOf(Rect.Zero)

    var returning by mutableStateOf(false)
    var busy by mutableStateOf(false)

    // 整行几何用于绘制浮层，只有未被列表裁掉的部分能够发起拖动。
    data class RowPosition(val full: Rect, val visible: Rect, val list: LazyListState)
    val rows = mutableMapOf<String, RowPosition>()
    val categoryBounds = mutableMapOf<String, Rect>()
    val draggingIds get() = if (returning) emptySet() else gathered.mapTo(hashSetOf()) { it.recording.id }

    private var sourceList: LazyListState? = null
    private var rowStride = 0f
    var savedFirst = 0
    var savedScroll = 0
    var savedHeader = 0f

    fun beginDrag(local: Offset, recordings: List<SavedRecording>, gap: Float) {
        if (busy || returning) return
        val point = local + origin
        val (id, row) = rows.entries.firstOrNull { it.value.visible.contains(point) } ?: return
        sourceList = row.list
        savedFirst = row.list.firstVisibleItemIndex
        savedScroll = row.list.firstVisibleItemScrollOffset
        savedHeader = headerOffset.floatValue
        gatheredOrigin = origin
        rowStride = row.full.height + gap

        // 已选但滚出屏幕的录音，从手指按住的那一行汇入浮层。
        val ids = if (id in selected) selected else setOf(id)
        gathered = recordings.filter { it.id in ids }.map { GatheredRecording(it, rows[it.id]?.full ?: row.full) }
        updatePointer(point)
    }

    suspend fun animateHeader(target: Float) {
        if (target == headerOffset.floatValue) return
        Animatable(headerOffset.floatValue).animateTo(target, tween(320, easing = FastOutSlowInEasing)) {
            headerOffset.floatValue = value
        }
    }

    // 恢复位置先估算条目距离再平滑滚动；条目高度或布局变化会让估算有误差，最后再用索引和偏移收敛。
    suspend fun animateListTo(index: Int, scroll: Int, duration: Int = 320) {
        val list = sourceList ?: return
        val distance =
            (index - list.firstVisibleItemIndex) * rowStride + scroll - list.firstVisibleItemScrollOffset
        if (kotlin.math.abs(distance) > .5f)
            list.animateScrollBy(distance, tween(duration, easing = FastOutSlowInEasing))
        // 剩余误差仍通过动画修正，避免恢复视口时跳变。
        if (list.firstVisibleItemIndex != index || kotlin.math.abs(list.firstVisibleItemScrollOffset - scroll) > 1)
            list.animateScrollToItem(index, scroll)
    }

    fun toggle(id: String) {
        if (busy) return
        selected = if (id in selected) selected - id else selected + id
    }

    /** 取消拖动只清空浮层和悬停信息，保留编辑模式下已选的录音。 */
    fun cancelDrag() {
        gathered = emptyList()
        sourceList = null
        hovered = null
        returning = false
    }

    /** 归位动画需要继续读取聚合快照，待浮层回到来源后再清理拖动数据。 */
    fun returnDrag() {
        if (gathered.isNotEmpty()) {
            returning = true
            hovered = null
        }
    }

    /** 退出编辑模式时同时清空多选与拖动状态，避免切换页面后残留悬停目标。 */
    fun exit() {
        editing = false
        selected = emptySet()
        cancelDrag()
    }

    /** 更新指针和悬停分类，分类视口外的目标不参与提交。 */
    fun updatePointer(point: Offset) {
        pointer = point
        // 分类项可能存在于被裁切的布局范围内。先判断指针落在分类区可见范围，再用项的根坐标进行命中。
        hovered = if (categoryViewport.contains(point))
            categoryBounds.entries.firstOrNull { it.value.width > 0f && it.value.contains(point) }?.key else null
    }
}

/** 录音行拖动入口，编辑模式下接管长按并关联来源列表。 */
internal fun Modifier.recordingClassificationDrag(
    editor: ClassificationEditor,
    recordings: () -> List<SavedRecording>, onDrop: (Set<String>, String?) -> Unit
): Modifier =
    pointerInput(editor.editing) {
        if (!editor.editing) return@pointerInput
        detectDragGesturesAfterLongPress(
            onDragStart = { local -> editor.beginDrag(local, recordings(), 8.dp.toPx()) },
            onDrag = { change, delta ->
                if (editor.gathered.isNotEmpty() && !editor.returning && !editor.busy) {
                    change.consume()
                    editor.updatePointer(editor.pointer + delta)
                }
            },
            onDragCancel = editor::returnDrag,
            onDragEnd = {
                if (editor.returning || editor.busy) return@detectDragGesturesAfterLongPress
                // 空字符串代表有效的「未分类」目标，在提交时转成 null 分类 ID；真正未命中目标才启动回弹。
                val target = editor.hovered
                if (editor.gathered.isNotEmpty() && target != null) onDrop(
                    editor.draggingIds,
                    target.ifEmpty { null })
                else editor.returnDrag()
            })
    }

/** 在列表之外绘制聚合录音，避免被来源行或分页视口裁剪。 */
@Composable
internal fun RecordingGatherOverlay(editor: ClassificationEditor) {
    val cards = editor.gathered
    if (cards.isEmpty()) return
    val gather = remember { Animatable(0f) }
    LaunchedEffect(cards, editor.returning) {
        if (editor.returning) {
            // 插入、视口恢复与卡片位移动画分帧执行。
            withFrameNanos { }; withFrameNanos { }
            editor.animateHeader(editor.savedHeader)
            editor.animateListTo(editor.savedFirst, editor.savedScroll, duration = 200)
            withFrameNanos { }
            gather.animateTo(0f, tween(200, easing = FastOutSlowInEasing))
            editor.cancelDrag()
        } else {
            gather.snapTo(0f)
            gather.animateTo(1f, tween(320, easing = FastOutSlowInEasing))
        }
    }
    val density = LocalDensity.current
    Box(Modifier.fillMaxSize().clearAndSetSemantics { }) {
        // 只绘制最前面三张叠卡保持拖动流畅，卡片上的数量仍等于全部选中的录音数。
        for (index in cards.take(3).indices.reversed()) {
            val card = cards[index]
            val width = with(density) { card.bounds.width.toDp() }
            Box(Modifier.width(width).graphicsLayer {
                val initial = card.bounds.topLeft - editor.gatheredOrigin
                val target = editor.pointer - editor.origin + Offset(
                    -card.bounds.width * .65f + index * 7.dp.toPx(),
                    -42.dp.toPx() + index * 6.dp.toPx()
                )
                val p = gather.value
                val point = initial + (target - initial) * p
                translationX = point.x
                translationY = point.y
                scaleX = 1f - .12f * p
                scaleY = scaleX
                rotationZ = index * 2f * p
            }) {
                Surface(shape = LayoutMetrics.CardShape, shadowElevation = 2.dp) {
                    ListRow(
                        card.recording.title,
                        shortDuration(card.recording.durationMillis),
                        R.drawable.ms_play_arrow,
                        highlighted = false,
                        trailing = {
                            if (index == 0) Text(
                                "${cards.size} 条",
                                style = MaterialTheme.typography.labelMedium
                            )
                        })
                }
            }
        }
    }
}

/** 新建分类弹窗，提交结果由录音库页面回传。 */
@Composable
internal fun AddRecordingCategorySheet(
    catalog: FolderCatalog, busy: Boolean, error: String?,
    onDismiss: () -> Unit, onAdd: (String) -> Unit
) {
    var name by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf("") }
    val valid = catalog.canAdd(name.trim(), "未分类")
    AppBottomSheet(onDismiss, busy = busy, showHandle = false) {
        ConfirmationContent(
            stringResource(R.string.recording_folder_add),
            "输入分类名称，之后可将录音拖到这个分类。",
            "添加分类",
            R.drawable.ms_add,
            busy = busy,
            error = error,
            confirmEnabled = valid,
            onDismiss = onDismiss,
            onConfirm = { onAdd(name.trim()) },
            busyLabel = "正在添加…",
            input = {
                OutlinedTextField(
                    name,
                    { name = it.take(FolderCatalog.MAX_TITLE_LENGTH) },
                    label = { Text(stringResource(R.string.recording_folder_name)) },
                    singleLine = true,
                    enabled = !busy,
                    isError = name.isNotBlank() && !valid,
                    supportingText = if (name.isNotBlank() && !valid) ({ Text("分类名称已存在或不可用") }) else null,
                    shape = MaterialTheme.shapes.large,
                    modifier = Modifier.fillMaxWidth()
                )
            })
    }
}
