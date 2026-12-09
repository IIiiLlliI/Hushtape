package com.example.hushtape.recording

import androidx.compose.animation.Crossfade
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.spring
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.delay
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import kotlinx.coroutines.launch
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.scrollable
import androidx.compose.foundation.gestures.rememberScrollableState
import androidx.compose.runtime.saveable.rememberSaveable
import kotlin.math.roundToInt
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import kotlin.math.floor
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import com.example.hushtape.ui.theme.HushtapeMotion
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.example.hushtape.R
import com.example.hushtape.offline.*
import com.example.hushtape.ui.*
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

@Composable
internal fun RecordingHistory(state: RecordingState, folder: String?, onFolderSelected: (String?) -> Unit,
    onOpen: (SavedRecording, Boolean) -> Unit, bottomClearance: Dp = 0.dp,
    onRecordingActions: (SavedRecording) -> Unit = {},
    active: Boolean = true,
    onOpenFromIcon: ((SavedRecording, Boolean, Rect) -> Unit)? = null,
    header: @Composable ColumnScope.() -> Unit) {
    val queue by TranscriptionQueue.state.collectAsState()
    val jobs = remember(queue.jobs) { queue.jobs.associateBy { it.recordingId } }
    val categories = remember(state.folderCatalog.folders) {
        listOf<String?>(null) + state.folderCatalog.folders.map { it.id }
    }
    val selectedIndex = categories.indexOf(folder).coerceAtLeast(0)
    val pager = rememberPagerState(initialPage = selectedIndex) { categories.size }
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val editor = remember { RecordingClassification() }
    val currentRecordings by rememberUpdatedState(state.recordings)
    val notices = remember { SnackbarHostState() }
    var adding by rememberSaveable { mutableStateOf(false) }
    var addError by remember { mutableStateOf<String?>(null) }
    var deleting by remember { mutableStateOf<RecordingFolder?>(null) }
    var deleteError by remember { mutableStateOf<String?>(null) }
    BackHandler(enabled = active && editor.editing && !adding && !editor.busy) { editor.exit() }
    LaunchedEffect(active) { if (!active) editor.cancelDrag() }
    LaunchedEffect(state.recordings) { editor.selected = editor.selected.intersect(state.recordings.mapTo(hashSetOf()) { it.id }) }
    val drop: (Set<String>, String?) -> Unit = { ids, target ->
        if (!editor.busy) {
            editor.busy = true
            scope.launch {
                try {
                    val moved = RecordingRuntime.moveRecordingsToFolder(context, ids, target)
                    if (moved) editor.selected = editor.selected - ids
                    editor.cancelDrag()
                    editor.busy = false
                    notices.showSnackbar(if (moved) "已移动 ${ids.size} 条录音" else "移动失败，录音仍保留在原分类", duration = SnackbarDuration.Short)
                } finally { editor.busy = false; editor.cancelDrag() }
            }
        }
    }
    val commitSelection by rememberUpdatedState(onFolderSelected)
    LaunchedEffect(categories, folder) {
        if (pager.settledPage != selectedIndex) pager.scrollToPage(selectedIndex)
        snapshotFlow { pager.settledPage }.collect { index ->
            val settledFolder = categories.getOrNull(index)
            if (index in categories.indices && settledFolder != folder) commitSelection(settledFolder)
        }
    }
    val count = remember(state.recordings, state.folderCatalog, folder) {
        state.recordings.count { state.folderCatalog.assignments[it.id] == folder }
    }
    val density = LocalDensity.current
    val bodyExtent = with(density) {
        val row = maxOf(61f, 36f * fontScale + 18f).dp
        if (count > 0) (row * count + 8.dp * (count - 1) + 13.dp + bottomClearance).toPx()
        else (64.dp + (24f * fontScale).dp + 13.dp + bottomClearance).toPx()
    }
    var collapseLimit by remember { mutableFloatStateOf(0f) }
    var headerHeight by remember { mutableFloatStateOf(0f) }
    var headerOffset by rememberSaveable { mutableFloatStateOf(0f) }
    fun moveHeader(delta: Float): Float {
        val previous = headerOffset
        headerOffset = (previous + delta).coerceIn(-collapseLimit, 0f)
        return headerOffset - previous
    }
    val connection = remember {
        object : NestedScrollConnection {
            override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset =
                if (available.y < 0f) Offset(0f, moveHeader(available.y)) else Offset.Zero
            override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset =
                if (available.y > 0f) Offset(0f, moveHeader(available.y)) else Offset.Zero
        }
    }
    val headerScroll = rememberScrollableState { delta -> moveHeader(delta) }
    SideEffect {
        editor.readHeader = { headerOffset }
        editor.writeHeader = { headerOffset = it }
        editor.animateHeader = { target ->
            if (kotlin.math.abs(headerOffset - target) > .5f)
                androidx.compose.animation.core.Animatable(headerOffset).animateTo(target,
                    tween(320, easing = androidx.compose.animation.core.FastOutSlowInEasing)) { headerOffset = value }
        }
    }
    LaunchedEffect(editor.gathered.isNotEmpty(), editor.returning) {
        if (editor.gathered.isNotEmpty() && !editor.returning) kotlinx.coroutines.coroutineScope {
            launch { withFrameNanos { }; editor.animateListTo(0, 0) }
            launch { editor.animateHeader(0f) }
        }
    }
    Box(Modifier.fillMaxSize().onGloballyPositioned { editor.origin = it.boundsInRoot().topLeft }
        .recordingClassificationDrag(editor, { currentRecordings }, drop)) {
    Layout(modifier = Modifier.fillMaxSize().clipToBounds().designPageInsets().nestedScroll(connection), content = {
        Column(Modifier.fillMaxWidth().scrollable(headerScroll, Orientation.Vertical),
            verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Column(verticalArrangement = Arrangement.spacedBy(3.dp), content = header)
        Column(Modifier.padding(top = 8.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            DesignSection("录音库")
            Crossfade(count, animationSpec = tween(HushtapeMotion.SelectionMillis), label = "recording count") { value ->
                Text(if (editor.editing) "长按可以拖拽录音文件进行分类" else "${value} 条录音", style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        RecordingCategoryFlow(state.folderCatalog.folders, folder, editor,
            progress = { pager.currentPage + pager.currentPageOffsetFraction },
            onEdit = { if (editor.editing) editor.exit() else editor.editing = true },
            onAdd = { addError = null; adding = true },
            onDelete = { deleteError = null; deleting = it },
            onSelect = { target ->
                val index = categories.indexOf(target)
                if (index >= 0 && editor.gathered.isEmpty() && (index != pager.currentPage || kotlin.math.abs(pager.currentPageOffsetFraction) > .001f))
                    scope.launch { pager.animateScrollToPage(index, animationSpec = tween(240)) }
            })
        }
        HorizontalPager(
            state = pager,
            modifier = Modifier.fillMaxSize().expandedListViewport(),
            key = { index -> categories[index] ?: "uncategorized" },
            verticalAlignment = Alignment.Top,
            pageSpacing = 20.dp,
            beyondViewportPageCount = 1,
        ) { page ->
            RecordingCategoryPage(state, categories[page], bottomClearance, jobs, onOpen, onOpenFromIcon, onRecordingActions, editor)
        }
    }) { children, constraints ->
        val top = children[0].measure(constraints.copy(minHeight = 0, maxHeight = Constraints.Infinity))
        headerHeight = top.height.toFloat()
        collapseLimit = (headerHeight + bodyExtent + 8.dp.toPx() - constraints.maxHeight).coerceIn(0f, headerHeight)
        val body = children[1].measure(constraints)
        val gap = 8.dp.roundToPx()
        layout(constraints.maxWidth, constraints.maxHeight) {
            // Offset is read only during placement: no per-pixel body remeasurement.
            val y = headerOffset.coerceIn(-collapseLimit, 0f).roundToInt()
            top.placeRelativeWithLayer(0, y)
            body.placeRelativeWithLayer(0, top.height + y + gap)
        }
    }
    RecordingGatherOverlay(editor)
    PrototypeToast(notices, Modifier.align(Alignment.BottomCenter).padding(bottom = bottomClearance))
    }
    if (adding) AddRecordingCategorySheet(state.folderCatalog, editor.busy, addError,
        onDismiss = { if (!editor.busy) adding = false }, onAdd = { name ->
            editor.busy = true
            scope.launch {
                try {
                    val added = RecordingRuntime.addFolder(context, name)
                    if (added != null) { adding = false; onFolderSelected(added.id) }
                    else addError = "无法添加分类，请检查名称或存储后重试"
                } finally { editor.busy = false }
            }
        })

    deleting?.let { category ->
        DesignSheet(onDismiss = { if (!editor.busy) deleting = null }, busy = editor.busy, showHandle = false) {
            DesignConfirmationContent("删除分类“${category.title}”？", "分类中的录音会回到未分类，录音文件不会删除。",
                "删除分类", R.drawable.ms_delete, busy = editor.busy, error = deleteError,
                onDismiss = { deleting = null }, onConfirm = {
                    editor.busy = true
                    scope.launch {
                        try {
                            if (RecordingRuntime.removeFolder(context, category.id)) {
                                if (folder == category.id) onFolderSelected(null)
                                deleting = null
                            } else deleteError = "无法删除分类，请重试"
                        } finally { editor.busy = false }
                    }
                })
        }
    }

}

@Composable
private fun RecordingCategoryPage(
    state: RecordingState, pageFolder: String?, bottomClearance: Dp,
    jobs: Map<String, TranscriptionJob>,
    onOpen: (SavedRecording, Boolean) -> Unit,
    onOpenFromIcon: ((SavedRecording, Boolean, Rect) -> Unit)?,
    onRecordingActions: (SavedRecording) -> Unit,
    editor: RecordingClassification,
) {
    val contextForPlayback = LocalContext.current
    val recordings = remember(state.recordings, state.folderCatalog, pageFolder) {
        state.recordings.filter { state.folderCatalog.assignments[it.id] == pageFolder }
    }
    val dragging = editor.draggingIds
    val visible = remember(recordings, dragging) { recordings.filterNot { it.id in dragging } }
    val list = rememberLazyListState()
    LazyColumn(Modifier.fillMaxSize(), state = list,
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 9.dp + bottomClearance),
        verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (visible.isEmpty() && editor.gathered.isEmpty()) item(key = "empty category") {
            DesignEmptyState("当前分类下没有录音")
        }
        items(visible, key = { it.id }) { recording ->
            DisposableEffect(recording.id) { onDispose { editor.rowBounds.remove(recording.id); editor.rowHitBounds.remove(recording.id); editor.rowLists.remove(recording.id) } }
            val job = jobs[recording.id]
            var iconBounds by remember { mutableStateOf<Rect?>(null) }
            DesignRow(recording.title,
                "${recordingDate(recording.createdAt)}  ·  ${shortDuration(recording.durationMillis)}",
                art = R.drawable.ms_play_arrow, status = recordingStatus(recording, job),
                modifier = Modifier.graphicsLayer { alpha = if (editor.returning && editor.gathered.any { it.recording.id == recording.id }) 0f else 1f }.animateItem(fadeOutSpec = null, placementSpec = if (editor.returning) null else spring(dampingRatio = .8f, stiffness = 420f))
                    .onGloballyPositioned {
                        editor.rowHitBounds[recording.id] = it.boundsInRoot()
                        editor.rowBounds[recording.id] = Rect(it.localToRoot(Offset.Zero), it.localToRoot(Offset(it.size.width.toFloat(), it.size.height.toFloat())))
                        editor.rowLists[recording.id] = list
                    },
                onLongClick = if (!editor.editing) ({ onRecordingActions(recording) }) else null,
                artModifier = Modifier.onGloballyPositioned { iconBounds = it.boundsInRoot() }
                    .clickable(interactionSource = null, indication = null, role = Role.Button, onClickLabel = "播放录音") {
                        if (editor.editing) editor.toggle(recording.id)
                        else if (state.phase != RecordingPhase.IDLE && state.phase != RecordingPhase.PAUSED)
                            android.widget.Toast.makeText(contextForPlayback, "请先暂停当前录音", android.widget.Toast.LENGTH_SHORT).show()
                        else onOpen(recording, false)
                    },
                trailing = {
                    if (editor.editing) Checkbox(recording.id in editor.selected,
                        onCheckedChange = { if (!editor.busy) editor.toggle(recording.id) }, enabled = !editor.busy,
                        modifier = Modifier.size(40.dp))
                    else DesignArt(R.drawable.ms_chevron_right, 19.dp)
                },
                onClick = {
                    if (editor.editing) { if (!editor.busy) editor.toggle(recording.id) } else {
                    val text = job?.pending == true || !hasRecordingTranscript(recording)
                    val bounds = iconBounds?.takeIf { it.width > 0f && it.height > 0f }
                    if (bounds != null && onOpenFromIcon != null) onOpenFromIcon(recording, text, bounds)
                    else onOpen(recording, text)
                    }
                })
        }
    }
}

@Composable
internal fun ExportSelection(recordings: List<SavedRecording>, selected: List<String>, onSelection: (List<String>) -> Unit, onBack: () -> Unit, onExport: (List<String>) -> Unit) {
    val queue by TranscriptionQueue.state.collectAsState()
    val jobs = queue.jobs.associateBy { it.recordingId }
    val existing = recordings.mapTo(hashSetOf()) { it.id }
    val valid = selected.filter { it in existing }
    DesignPage {
        DesignHeader(if (valid.isEmpty()) "选择录音" else "已选 ${valid.size} 条", onBack) {
            DesignHeaderAction(R.drawable.ms_done_all, "全选", enabled = recordings.isNotEmpty()) {
                onSelection(recordings.map { it.id })
            }
        }
        DesignSection("全部录音")
        LazyColumn(Modifier.weight(1f).expandedListViewport(), contentPadding = PaddingValues(horizontal = 16.dp, vertical = 4.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            items(recordings, key = { it.id }) { recording ->
                DesignCheckRow(recording.title, "${shortDuration(recording.durationMillis)}  ·  ${recordingStatus(recording, jobs[recording.id])}",
                    R.drawable.ms_play_arrow, checked = recording.id in valid) { checked ->
                    onSelection(if (checked) valid + recording.id else valid - recording.id)
                }
            }
            if (recordings.isEmpty()) item { Text("还没有保存的录音") }
        }
        DesignSelectionBar(
            count = valid.size,
            actionLabel = "导出所选 ${valid.size} 条",
            onClear = { onSelection(emptyList()) },
            onConfirm = { onExport(valid) },
        )
    }
}

internal fun hasRecordingTranscript(recording: SavedRecording) =
    recording.transcriptRevision != 0L || recording.transcriptPreview.isNotBlank()

internal fun recordingStatus(recording: SavedRecording, job: TranscriptionJob?): String = when (job?.status) {
    TranscriptionStatus.Running -> "转写中"
    TranscriptionStatus.Waiting -> "等待转写"
    TranscriptionStatus.Paused -> "转写已暂停"
    TranscriptionStatus.Done -> "已转写"
    else -> if (hasRecordingTranscript(recording)) "已转写" else "未转写"
}

internal fun recordingDate(millis: Long): String {
    val date = Calendar.getInstance().apply { timeInMillis = millis }
    val now = Calendar.getInstance()
    val yesterday = (now.clone() as Calendar).apply { add(Calendar.DAY_OF_YEAR, -1) }
    fun Calendar.sameDay(other: Calendar) = get(Calendar.YEAR) == other.get(Calendar.YEAR) &&
        get(Calendar.DAY_OF_YEAR) == other.get(Calendar.DAY_OF_YEAR)
    val time = SimpleDateFormat("HH:mm", Locale.ROOT).format(Date(millis))
    return when {
        date.sameDay(now) -> "今天 $time"
        date.sameDay(yesterday) -> "昨天 $time"
        else -> SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.ROOT).format(Date(millis))
    }
}
