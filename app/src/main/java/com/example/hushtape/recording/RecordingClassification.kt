package com.example.hushtape.recording

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.foundation.gestures.animateScrollBy
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.dp
import com.example.hushtape.R
import com.example.hushtape.ui.*

internal data class GatheredRecording(val recording: SavedRecording, val bounds: Rect)

@Stable
internal class RecordingClassification {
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
    val rowBounds = mutableMapOf<String, Rect>()
    val rowHitBounds = mutableMapOf<String, Rect>()
    val rowLists = mutableMapOf<String, androidx.compose.foundation.lazy.LazyListState>()
    var sourceList: androidx.compose.foundation.lazy.LazyListState? = null
    var savedFirst = 0
    var savedScroll = 0
    var savedHeader = 0f
    var rowStride = 1f
    var animateHeader: suspend (Float) -> Unit = { writeHeader(it) }
    var readHeader: () -> Float = { 0f }
    var writeHeader: (Float) -> Unit = {}
    val categoryBounds = mutableMapOf<String, Rect>()
    val draggingIds get() = if (returning) emptySet() else gathered.mapTo(hashSetOf()) { it.recording.id }
    suspend fun animateListTo(index: Int, scroll: Int, duration: Int = 320) {
        val list = sourceList ?: return
        val distance = (index - list.firstVisibleItemIndex) * rowStride + scroll - list.firstVisibleItemScrollOffset
        if (kotlin.math.abs(distance) > .5f)
            list.animateScrollBy(distance, tween(duration, easing = FastOutSlowInEasing))
        // Any residual correction also animates; never snap the restored viewport.
        if (list.firstVisibleItemIndex != index || kotlin.math.abs(list.firstVisibleItemScrollOffset - scroll) > 1)
            list.animateScrollToItem(index, scroll)
    }
    fun toggle(id: String) { selected = if (id in selected) selected - id else selected + id }
    fun cancelDrag() { gathered = emptyList(); hovered = null; returning = false }
    fun returnDrag() { if (gathered.isNotEmpty()) { returning = true; hovered = null } }
    fun exit() { editing = false; selected = emptySet(); cancelDrag() }
    fun updatePointer(point: Offset) {
        pointer = point
        hovered = if (categoryViewport.contains(point))
            categoryBounds.entries.firstOrNull { it.value.width > 0f && it.value.contains(point) }?.key else null
    }
}

internal fun Modifier.recordingClassificationDrag(editor: RecordingClassification,
    recordings: () -> List<SavedRecording>, onDrop: (Set<String>, String?) -> Unit): Modifier =
    pointerInput(editor.editing) {
        if (!editor.editing) return@pointerInput
        detectDragGesturesAfterLongPress(
            onDragStart = { local ->
                if (!editor.busy && !editor.returning) {
                    val point = local + editor.origin
                    val source = editor.rowHitBounds.entries.firstOrNull { it.value.contains(point) }?.key
                    if (source != null) {
                        editor.sourceList = editor.rowLists[source]
                        editor.savedFirst = editor.sourceList?.firstVisibleItemIndex ?: 0
                        editor.savedScroll = editor.sourceList?.firstVisibleItemScrollOffset ?: 0
                        editor.savedHeader = editor.readHeader()
                        editor.gatheredOrigin = editor.origin
                        editor.rowStride = (editor.rowBounds[source]?.height ?: 61.dp.toPx()) + 8.dp.toPx()
                        val ids = if (source in editor.selected) editor.selected else setOf(source)
                        editor.gathered = recordings().filter { it.id in ids }.mapNotNull { recording ->
                            // Off-screen selected cards gather from the source card instead of disappearing.
                            (editor.rowBounds[recording.id] ?: editor.rowBounds[source])?.let { GatheredRecording(recording, it) }
                        }
                        editor.updatePointer(point)
                    }
                }
            },
            onDrag = { change, delta ->
                if (editor.gathered.isNotEmpty() && !editor.returning && !editor.busy) { change.consume(); editor.updatePointer(editor.pointer + delta) }
            },
            onDragCancel = editor::returnDrag,
            onDragEnd = {
                if (editor.returning || editor.busy) return@detectDragGesturesAfterLongPress
                val target = editor.hovered
                if (editor.gathered.isNotEmpty() && target != null) onDrop(editor.draggingIds, target.ifEmpty { null })
                else editor.returnDrag()
            })
    }

@Composable
internal fun RecordingGatherOverlay(editor: RecordingClassification) {
    val cards = editor.gathered
    if (cards.isEmpty()) return
    val gather = remember { Animatable(0f) }
    LaunchedEffect(cards, editor.returning) {
        if (editor.returning) {
            // Spread insertion, viewport restoration and card flight across frames.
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
        for (index in cards.take(3).indices.reversed()) {
            val card = cards[index]
            val width = with(density) { card.bounds.width.toDp() }
            Box(Modifier.width(width).graphicsLayer {
                val initial = card.bounds.topLeft - editor.gatheredOrigin
                val target = editor.pointer - editor.origin + Offset(-card.bounds.width * .65f + index * 7.dp.toPx(),
                    -42.dp.toPx() + index * 6.dp.toPx())
                val p = gather.value
                val point = initial + (target - initial) * p
                translationX = point.x
                translationY = point.y
                scaleX = 1f - .12f * p
                scaleY = scaleX
                rotationZ = index * 2f * p
            }) {
                Surface(shape = DesignMetrics.CardShape, shadowElevation = 2.dp) {
                    DesignRow(card.recording.title, shortDuration(card.recording.durationMillis), R.drawable.ms_play_arrow,
                        highlighted = false, trailing = {
                            if (index == 0) Text("${cards.size} 条", style = MaterialTheme.typography.labelMedium)
                        })
                }
            }
        }
    }
}

@Composable
internal fun AddRecordingCategorySheet(catalog: FolderCatalog, busy: Boolean, error: String?,
    onDismiss: () -> Unit, onAdd: (String) -> Unit) {
    var name by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf("") }
    val valid = catalog.canAdd(name.trim(), "未分类")
    DesignSheet(onDismiss, busy = busy, showHandle = false) {
        DesignConfirmationContent("新建分类", "输入分类名称，之后可将录音拖到这个分类。", "添加分类", R.drawable.ms_add,
            busy = busy, error = error, confirmEnabled = valid, onDismiss = onDismiss, onConfirm = { onAdd(name.trim()) },
            busyLabel = "正在添加…", input = {
                OutlinedTextField(name, { name = it.take(FolderCatalog.MAX_TITLE_LENGTH) }, label = { Text("分类名称") },
                    singleLine = true, enabled = !busy, isError = name.isNotBlank() && !valid,
                    supportingText = if (name.isNotBlank() && !valid) ({ Text("分类名称已存在或不可用") }) else null,
                    shape = MaterialTheme.shapes.large, modifier = Modifier.fillMaxWidth())
            })
    }
}
