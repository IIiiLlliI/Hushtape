package com.example.hushtape.feature.home

import androidx.activity.compose.BackHandler
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.rememberScrollableState
import androidx.compose.foundation.gestures.scrollable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.example.hushtape.R
import com.example.hushtape.feature.recordingDate
import com.example.hushtape.feature.recordingStatus
import com.example.hushtape.feature.shortDuration
import com.example.hushtape.offline.TranscriptionQueue
import com.example.hushtape.offline.TranscriptionStatus
import com.example.hushtape.recording.session.RecordingRuntime
import com.example.hushtape.recording.session.RecordingState
import com.example.hushtape.recording.storage.RecordingFolder
import com.example.hushtape.recording.storage.SavedRecording
import com.example.hushtape.ui.components.AppBottomSheet
import com.example.hushtape.ui.components.AppIcon
import com.example.hushtape.ui.components.AppSnackbar
import com.example.hushtape.ui.components.ConfirmationContent
import com.example.hushtape.ui.components.EmptyState
import com.example.hushtape.ui.components.ListRow
import com.example.hushtape.ui.components.SectionTitle
import com.example.hushtape.ui.components.expandedListViewport
import com.example.hushtape.ui.components.pageInsets
import com.example.hushtape.ui.components.rememberHeaderScroll
import com.example.hushtape.ui.theme.HushtapeMotion
import kotlin.math.roundToInt
import kotlinx.coroutines.launch

/**
 * 录音库容器。分类栏与分页列表共享分类状态，拖动浮层由 ClassificationEditor 协调。
 *
 * 头部由首页注入的录音区和 CategoryFlow 组成。HorizontalPager 为每个分类保留独立列表，
 * 拖动期间由 RecordingGatherOverlay 在两者上方绘制选中的录音。
 * @param active 录音标签处于顶层时为 true，控制编辑模式和返回事件。
 * @param bottomClearance 主页导航栏占用的高度，计入列表末尾留白。
 */
@Composable
internal fun RecordingList(
    state: RecordingState, folder: String?, onFolderSelected: (String?) -> Unit,
    onOpen: (SavedRecording, Boolean) -> Unit, bottomClearance: Dp = 0.dp,
    onRecordingActions: (SavedRecording) -> Unit = {},
    active: Boolean = true,
    header: @Composable ColumnScope.() -> Unit
) {
    // 列表只显示状态，不跟随每个识别窗口的进度刷新。
    val queue = TranscriptionQueue.state.collectAsState()
    val jobs by remember {
        derivedStateOf { queue.value.jobs.associate { it.recordingId to it.status } }
    }
    val categories = remember(state.folderCatalog.folders) {
        listOf<String?>(null) + state.folderCatalog.folders.map { it.id }
    }
    val selectedIndex = categories.indexOf(folder).coerceAtLeast(0)
    val pager = rememberPagerState(initialPage = selectedIndex) { categories.size }
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val headerOffset = rememberSaveable { mutableFloatStateOf(0f) }
    val editor = remember { ClassificationEditor(headerOffset) }
    val currentRecordings by rememberUpdatedState(state.recordings)
    val notices = remember { SnackbarHostState() }
    var adding by rememberSaveable { mutableStateOf(false) }
    var addError by remember { mutableStateOf<String?>(null) }
    var deleting by remember { mutableStateOf<RecordingFolder?>(null) }
    var deleteError by remember { mutableStateOf<String?>(null) }
    // 返回键只在录音库位于顶层时退出编辑模式，避免后台列表拦截详情页返回。
    BackHandler(enabled = active && editor.editing && !adding && !editor.busy) { editor.exit() }
    LaunchedEffect(active) { if (!active) editor.cancelDrag() }
    // 录音被删除后主动剔除失效选择。批量归类仅接收当前仍存在的录音 ID。
    LaunchedEffect(state.recordings) {
        editor.selected = editor.selected.intersect(state.recordings.mapTo(hashSetOf()) { it.id })
    }
    fun editFolders(operation: suspend () -> Unit) {
        if (editor.busy) return
        editor.busy = true
        scope.launch {
            try {
                operation()
            } finally {
                editor.busy = false
            }
        }
    }

    fun drop(ids: Set<String>, target: String?) = editFolders {
        val moved = RecordingRuntime.moveRecordingsToFolder(context, ids, target)
        editor.cancelDrag()
        if (moved) editor.selected -= ids
        scope.launch {
            notices.showSnackbar(
                if (moved) "已移动 ${ids.size} 条录音" else "移动失败，录音仍保留在原分类",
                duration = SnackbarDuration.Short
            )
        }
    }

    // 分页监听持续到分类或目标变化，通过最新回调提交稳定页，避免捕获旧页面状态。
    val commitSelection by rememberUpdatedState(onFolderSelected)
    // 分类增删会改变页码，按稳定的分类标识重新定位分页器。
    LaunchedEffect(categories, folder) {
        if (pager.settledPage != selectedIndex) pager.scrollToPage(selectedIndex)
        // 只提交已经停稳的分类，滑动中经过的页可参与动画，但不立即改变最终分类。
        snapshotFlow { pager.settledPage }.collect { index ->
            val settledFolder = categories.getOrNull(index)
            if (index in categories.indices && settledFolder != folder) commitSelection(
                settledFolder
            )
        }
    }
    val groups = remember(state.recordings, state.folderCatalog.assignments) {
        state.recordings.groupBy { state.folderCatalog.assignments[it.id] }
    }
    val count = groups[folder].orEmpty().size
    val density = LocalDensity.current
    // 估算当前分类的正文高度，用于限制短列表的头部折叠量。行高随系统字体缩放调整。
    val bodyExtent = with(density) {
        val row = maxOf(61f, 36f * fontScale + 18f).dp
        if (count > 0) (row * count + 8.dp * (count - 1) + 13.dp + bottomClearance).toPx()
        else (64.dp + (24f * fontScale).dp + 13.dp + bottomClearance).toPx()
    }
    var collapseLimit by remember { mutableFloatStateOf(0f) }
    fun moveHeader(delta: Float): Float {
        val previous = headerOffset.floatValue
        headerOffset.floatValue = (previous + delta).coerceIn(-collapseLimit, 0f)
        return headerOffset.floatValue - previous
    }

    val connection = rememberHeaderScroll(::moveHeader)
    val headerScroll = rememberScrollableState(::moveHeader)
    // 聚合录音后同时滚动来源列表和展开头部，使分类投放区域回到视口。
    LaunchedEffect(editor.gathered.isNotEmpty(), editor.returning) {
        if (editor.gathered.isNotEmpty() && !editor.returning) kotlinx.coroutines.coroutineScope {
            launch { withFrameNanos { }; editor.animateListTo(0, 0) }
            launch { editor.animateHeader(0f) }
        }
    }
    Box(Modifier.fillMaxSize().onGloballyPositioned { editor.origin = it.boundsInRoot().topLeft }
        // 手势挂在共同父容器上，来源行从列表移除后仍能接收跨越分类栏的拖动事件。
        .recordingClassificationDrag(editor, { currentRecordings }, ::drop)) {
        Layout(
            modifier = Modifier.fillMaxSize().clipToBounds().pageInsets()
                .nestedScroll(connection), content = {
                Column(
                    Modifier.fillMaxWidth().scrollable(headerScroll, Orientation.Vertical),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(3.dp), content = header)
                    Column(
                        Modifier.padding(top = 8.dp),
                        verticalArrangement = Arrangement.spacedBy(3.dp)
                    ) {
                        SectionTitle("录音库")
                        Crossfade(
                            count,
                            animationSpec = tween(HushtapeMotion.SelectionMillis),
                            label = "recording count"
                        ) { value ->
                            Text(
                                if (editor.editing) "长按可以拖拽录音文件进行分类" else "${value} 条录音",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                    // 分类背景跟随分页器的连续进度，实际切页由分类点击或页面滑动触发。
                    CategoryFlow(
                        state.folderCatalog.folders, folder, editor,
                        progress = { pager.currentPage + pager.currentPageOffsetFraction },
                        onEdit = { if (editor.editing) editor.exit() else editor.editing = true },
                        onAdd = { addError = null; adding = true },
                        onDelete = { deleteError = null; deleting = it },
                        onSelect = { target ->
                            val index = categories.indexOf(target)
                            if (index >= 0 && editor.gathered.isEmpty()) {
                                scope.launch { pager.animateScrollToPage(index, animationSpec = tween(240)) }
                            }
                        })
                }
                // 页面的稳定键来自分类标识。增删分类会改变页码，但不应将旧列表状态转给相邻分类。
                HorizontalPager(
                    state = pager,
                    modifier = Modifier.fillMaxSize().expandedListViewport(),
                    key = { index -> categories[index] ?: "uncategorized" },
                    verticalAlignment = Alignment.Top,
                    pageSpacing = 20.dp,
                    beyondViewportPageCount = 1,
                ) { page ->
                    RecordingCategoryPage(
                        groups[categories[page]].orEmpty(),
                        state.phase.allowsAudioProcessing,
                        bottomClearance,
                        jobs,
                        onOpen,
                        onRecordingActions,
                        editor
                    )
                }
            }) { children, constraints ->
            // 头部按完整内容高度测量，分类换行后重新计算可折叠范围。正文单独占据列表视口。
            val top = children[0].measure(
                constraints.copy(
                    minHeight = 0,
                    maxHeight = Constraints.Infinity
                )
            )
            val headerHeight = top.height.toFloat()
            collapseLimit =
                (headerHeight + bodyExtent + 8.dp.toPx() - constraints.maxHeight).coerceIn(
                    0f,
                    headerHeight
                )
            val body = children[1].measure(constraints)
            val gap = 8.dp.roundToPx()
            layout(constraints.maxWidth, constraints.maxHeight) {
                // 偏移在放置阶段读取，滚动时不重复测量正文。
                val y = headerOffset.floatValue.coerceIn(-collapseLimit, 0f).roundToInt()
                top.placeRelativeWithLayer(0, y)
                body.placeRelativeWithLayer(0, top.height + y + gap)
            }
        }
        // 聚合浮层最后绘制，卡片从正文移向头部时不受分页列表的裁剪边界限制。
        RecordingGatherOverlay(editor)
        AppSnackbar(
            notices,
            Modifier.align(Alignment.BottomCenter).padding(bottom = bottomClearance)
        )
    }
    if (adding) AddRecordingCategorySheet(
        state.folderCatalog, editor.busy, addError,
        onDismiss = { if (!editor.busy) adding = false },
        onAdd = { name ->
            editFolders {
                val added = RecordingRuntime.addFolder(context, name)
                if (added == null) addError = "无法添加分类，请检查名称或存储后重试"
                else {
                    adding = false
                    onFolderSelected(added.id)
                }
            }
        }
    )

    deleting?.let { category ->
        AppBottomSheet(
            onDismiss = { if (!editor.busy) deleting = null },
            busy = editor.busy,
            showHandle = false
        ) {
            ConfirmationContent(
                "删除分类“${category.title}”？",
                "分类中的录音会回到未分类，录音文件不会删除。",
                "删除分类",
                R.drawable.ms_delete,
                busy = editor.busy,
                error = deleteError,
                onDismiss = { deleting = null },
                onConfirm = {
                    editFolders {
                        if (RecordingRuntime.removeFolder(context, category.id)) {
                            if (folder == category.id) onFolderSelected(null)
                            deleting = null
                        } else deleteError = "无法删除分类，请重试"
                    }
                })
        }
    }

}

/** 单个分类的录音列表。空状态、普通操作与编辑选择共用当前分类的数据集。 */
@Composable
private fun RecordingCategoryPage(
    recordings: List<SavedRecording>, playbackAllowed: Boolean, bottomClearance: Dp,
    jobs: Map<String, TranscriptionStatus>,
    onOpen: (SavedRecording, Boolean) -> Unit,
    onRecordingActions: (SavedRecording) -> Unit,
    editor: ClassificationEditor,
) {
    val contextForPlayback = LocalContext.current
    val dragging = editor.draggingIds
    // 聚合中的录音改由浮层绘制，列表暂时排除对应行，避免拖动时出现重复卡片。
    val visible = remember(recordings, dragging) {
        if (dragging.isEmpty()) recordings else recordings.filterNot { it.id in dragging }
    }
    val list = rememberLazyListState()
    LazyColumn(
        Modifier.fillMaxSize(), state = list,
        contentPadding = PaddingValues(
            start = 16.dp,
            end = 16.dp,
            top = 4.dp,
            bottom = 9.dp + bottomClearance
        ),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        // 拖动导致的临时空列表不显示空状态，避免浮层移动时正文突然换成占位图。
        if (visible.isEmpty() && editor.gathered.isEmpty()) item(key = "empty category") {
            EmptyState("当前分类下没有录音")
        }
        items(visible, key = { it.id }) { recording ->
            // 行离开组合时注销坐标和列表引用，防止回收后的不可见行参与命中检测。
            DisposableEffect(recording.id) {
                onDispose {
                    if (editor.rows[recording.id]?.list === list) editor.rows.remove(recording.id)
                }
            }
            val job = jobs[recording.id]
            ListRow(
                recording.title,
                "${recordingDate(recording.createdAt)}  ·  ${shortDuration(recording.durationMillis)}",
                art = R.drawable.ms_play_arrow, status = recordingStatus(recording, job),
                modifier = Modifier.graphicsLayer {
                    // 取消拖动时卡片由浮层飞回原位，列表归位动画不能与浮层同时移动同一条录音。
                    alpha =
                        if (editor.returning && editor.gathered.any { it.recording.id == recording.id }) 0f else 1f
                }.animateItem(
                    fadeOutSpec = null,
                    placementSpec = if (editor.returning) null else spring(
                        dampingRatio = .8f,
                        stiffness = 420f
                    )
                )
                    .onGloballyPositioned {
                        val bottomRight = Offset(it.size.width.toFloat(), it.size.height.toFloat())
                        editor.rows[recording.id] = ClassificationEditor.RowPosition(
                            Rect(it.localToRoot(Offset.Zero), it.localToRoot(bottomRight)), it.boundsInRoot(), list
                        )
                    },
                onLongClick = if (!editor.editing) ({ onRecordingActions(recording) }) else null,
                // 行首图标是独立的音频入口。编辑模式改为切换选择，普通模式检查录音占用后打开音频页。
                artModifier = Modifier
                    .clickable(
                        interactionSource = null,
                        indication = null,
                        role = Role.Button,
                        onClickLabel = "播放录音"
                    ) {
                        if (editor.editing) editor.toggle(recording.id)
                        else if (!playbackAllowed)
                            android.widget.Toast.makeText(
                                contextForPlayback,
                                "请先暂停当前录音",
                                android.widget.Toast.LENGTH_SHORT
                            ).show()
                        else onOpen(recording, false)
                    },
                // 编辑时以复选框替换尾部箭头，复选框与整行共用 editor.selected。
                trailing = {
                    if (editor.editing) Checkbox(
                        recording.id in editor.selected,
                        onCheckedChange = { editor.toggle(recording.id) },
                        enabled = !editor.busy,
                        modifier = Modifier.size(40.dp)
                    )
                    else AppIcon(R.drawable.ms_chevron_right, 19.dp)
                },
                onClick = {
                    if (editor.editing) {
                        editor.toggle(recording.id)
                    } else {
                        val text = job?.pending == true || !recording.hasTranscriptResult
                        onOpen(recording, text)
                    }
                })
        }
    }
}
