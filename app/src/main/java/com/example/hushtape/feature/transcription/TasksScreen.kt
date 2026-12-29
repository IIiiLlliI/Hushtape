// 转写任务页。观察实际队列，显示执行、等候和结果；拖拽提交的是任务 token 顺序，由队列检查任务集合是否已变化。

package com.example.hushtape.feature.transcription

import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.hushtape.R
import com.example.hushtape.offline.TranscriptionQueue
import com.example.hushtape.offline.TranscriptionStage
import com.example.hushtape.offline.TranscriptionStatus
import com.example.hushtape.recording.session.RecordingState
import com.example.hushtape.ui.components.AppProgressIndicator
import com.example.hushtape.ui.components.AppSnackbar
import com.example.hushtape.ui.components.EmptyState
import com.example.hushtape.ui.components.IconAction
import com.example.hushtape.ui.components.InlineMessage
import com.example.hushtape.ui.components.ListRow
import com.example.hushtape.ui.components.PageHeader
import com.example.hushtape.ui.components.SectionTitle
import com.example.hushtape.ui.motion.elasticVerticalOverscroll
import kotlinx.coroutines.launch

/**
 * 任务列表组合待处理任务与近期结果。行内进度和尾部操作取自同一任务快照。
 *
 * 同一组件在主页任务标签和详情页的独立任务层中复用。
 * @param focusId 需要定位和高亮的录音 ID，与用于拖动排序的任务 token 分开。
 */
@Composable
internal fun TasksScreen(
    state: RecordingState,
    focusId: String? = null,
    onBack: (() -> Unit)? = null,
    bottomClearance: Dp = 0.dp,
    active: Boolean,
    onBatch: () -> Unit,
    onOpen: (String) -> Unit
) {
    val queue by TranscriptionQueue.state.collectAsState()
    val speakers by TranscriptionStage.speakers.collectAsState()
    val list = rememberLazyListState()
    val toast = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    var cancelId by remember { mutableStateOf<String?>(null) }
    // 记录任务行在根布局中的边界，拖动释放时按同一坐标系命中目标。
    val bounds = remember { mutableMapOf<String, Rect>() }
    fun message(text: String) {
        scope.launch { toast.showSnackbar(text, duration = SnackbarDuration.Short) }
    }

    // 界面先呈现活跃任务，再按相反顺序呈现近期结果。初始仅展开 5 条历史，继续向下回弹才追加。
    val (pending, completed) = remember(queue.jobs) { queue.jobs.partition { it.pending } }
    val allRecent = completed.asReversed()
    var recentLimit by rememberSaveable { mutableIntStateOf(5) }
    val recent = allRecent.take(recentLimit)
    fun loadMore() {
        val added = (allRecent.size - recentLimit).coerceIn(0, 5)
        if (added == 0) return
        recentLimit += added
        message("已加载 $added 条近期结果")
    }

    val jobs = pending + recent
    // 可移动集合由队列规则提供，页面只维护当前手势的临时顺序。
    val movable = queue.movableJobs().mapTo(hashSetOf()) { it.token }
    val byId = remember(state.recordings) { state.recordings.associateBy { it.id } }
    val currentJobs by rememberUpdatedState(jobs)
    // 从详情跳入时目标可能在折叠的历史里，先扩展到包含目标的分页，再定位；lazy list 前面还有标题等固定项。
    LaunchedEffect(focusId) {
        if (focusId == null) return@LaunchedEffect
        val recentIndex = allRecent.indexOfFirst { it.recordingId == focusId }
        if (recentIndex >= recentLimit) recentLimit = (recentIndex / 5 + 1) * 5
        withFrameNanos { }
        val index = currentJobs.indexOfFirst { it.recordingId == focusId }
        if (index >= 0) list.scrollToItem(index + 2)
    }

    Box(Modifier.fillMaxSize().elasticVerticalOverscroll(active, ::loadMore)) {
        LazyColumn(
            Modifier.fillMaxSize(), state = list,
            contentPadding = PaddingValues(
                start = 16.dp,
                end = 16.dp,
                bottom = 12.dp + bottomClearance
            ),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            // 主页内嵌模式由底部导航切换，独立模式额外提供返回按钮。两者共用批量入口。
            item(key = "task header") {
                PageHeader("转写任务", onBack) {
                    TextButton(onClick = onBatch) { Text("批量转写") }
                }
            }
            item(key = "task messages") {
                if (queue.storageFailed) InlineMessage("队列保存失败，已保留原顺序", error = true)
                if (queue.serviceFailed) TextButton(onClick = TranscriptionQueue::resumeFromVisibleScreen) {
                    Text(
                        "重试启动转写服务"
                    )
                }
            }
            if (jobs.isEmpty()) item(key = "empty queue") {
                SectionTitle("等待中")
                EmptyState("队列为空", R.drawable.proto_task_empty)
            }
            // 列表项按任务 token 保留身份，同一录音重新提交时不沿用旧任务的拖动状态。
            items(jobs, key = { it.token }) { job ->
                val recording = byId[job.recordingId]
                DisposableEffect(job.token) {
                    onDispose { bounds.remove(job.token) }
                }
                val status = when (job.status) {
                    TranscriptionStatus.Paused -> if (job.pausedByRecording) "因录音暂停" else "已暂停"
                    TranscriptionStatus.Running -> if (speakers) "正在识别说话人" else stringResource(R.string.transcription_running)
                    TranscriptionStatus.Waiting -> stringResource(R.string.transcription_waiting)
                    TranscriptionStatus.Done -> "已完成"
                    TranscriptionStatus.Cancelled -> "已取消"
                    TranscriptionStatus.Failed -> "失败"
                }
                val art = when {
                    job.pending -> R.drawable.ms_alarm
                    job.status == TranscriptionStatus.Done -> R.drawable.ms_check
                    else -> R.drawable.ms_warning
                }
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    // 分组标题附在组内第一条任务上，不额外占用滚动索引。
                    if (job.token == pending.firstOrNull()?.token) SectionTitle("等待中")
                    if (job.token == recent.firstOrNull()?.token) Box(
                        Modifier.padding(
                            top = 8.dp,
                            bottom = 4.dp
                        )
                    ) { SectionTitle("近期结果") }
                    val showProgress =
                        job.pending && (job.status == TranscriptionStatus.Running || job.processedMillis > 0)
                    ListRow(
                        recording?.title ?: "录音已删除",
                        subtitle = if (showProgress) null else status,
                        art = art,
                        highlighted = focusId == job.recordingId,
                        // 任务行和拖动手柄统一使用根布局坐标，避免列表滚动后用行内偏移命中错误目标。
                        modifier = Modifier.onGloballyPositioned {
                            bounds[job.token] = it.boundsInRoot()
                        },
                        onClick = if (recording != null) ({ onOpen(job.recordingId) }) else null,
                        onLongClick = if (job.pending) ({ cancelId = job.recordingId }) else null,
                        onLongClickLabel = "取消任务",
                        // 进度区替换 ListRow 的默认说明，百分比与进度条共用一次计算结果。
                        supportingContent = if (showProgress) ({
                            val percent = job.percent(recording?.durationMillis ?: 0)
                            Row(
                                Modifier.height(16.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(5.dp)
                            ) {
                                AppProgressIndicator(
                                    progress = { percent / 100f },
                                    modifier = Modifier.weight(1f)
                                )
                                Text("$percent%", fontSize = 11.sp, lineHeight = 16.sp)
                            }
                        }) else null
                    ) {
                        Box(Modifier.height(45.dp), contentAlignment = Alignment.Center) {
                            when {
                                job.pending -> TaskControl(
                                    token = job.token,
                                    paused = job.status == TranscriptionStatus.Paused,
                                    movable = job.token in movable,
                                    bounds = bounds,
                                    message = ::message
                                )
                                job.status == TranscriptionStatus.Failed || job.status == TranscriptionStatus.Cancelled ->
                                    TextButton(
                                        onClick = { TranscriptionQueue.enqueue(job.recordingId) },
                                        enabled = recording != null && !queue.storageFailed
                                    ) { Text("重试") }
                            }
                        }
                    }
                }
            }
        }
        AppSnackbar(toast, Modifier.align(Alignment.BottomCenter))
    }
    // 主页与独立任务页可能同时存在，只有活动实例可以弹出取消确认。
    cancelId?.takeIf { active }?.let { id ->
        CancelTranscriptionSheet(onDismiss = { cancelId = null }) {
            cancelId = null; TranscriptionQueue.cancel(id)
        }
    }
}

/** 坐标与排序快照只在一次手势期间有效，手指移动无需触发重组。 */
@Composable
private fun TaskControl(
    token: String, paused: Boolean, movable: Boolean,
    bounds: Map<String, Rect>, message: (String) -> Unit
) {
    var origin by remember { mutableStateOf(Offset.Zero) }
    Box(
        Modifier.onGloballyPositioned { origin = it.boundsInRoot().topLeft }
            .pointerInput(token, movable) {
                if (!movable) return@pointerInput
                var point = Offset.Zero
                var snapshot = emptyList<String>()
                detectDragGesturesAfterLongPress(
                    onDragStart = {
                        snapshot = TranscriptionQueue.state.value.movableJobs().map { it.token }
                        point = origin + it
                    },
                    onDrag = { change, delta ->
                        change.consume()
                        point += delta
                    },
                    onDragEnd = {
                        val target = snapshot.indexOfFirst { bounds[it]?.contains(point) == true }
                        val from = snapshot.indexOf(token)
                        if (from >= 0 && target >= 0 && target != from) {
                            val order = snapshot.toMutableList()
                            order.add(target, order.removeAt(from))
                            if (!TranscriptionQueue.reorderWaiting(order)) message("队列已变化，请重试")
                        }
                    }
                )
            }
    ) {
        IconAction(
            if (paused) R.drawable.ms_play_arrow else R.drawable.ms_pause,
            if (paused) stringResource(R.string.transcription_retry_service) else "暂停转写"
        ) {
            if (!paused) TranscriptionQueue.pause(token)
            else if (!TranscriptionQueue.resume(token)) message("请先暂停当前录音任务")
        }
    }
}
