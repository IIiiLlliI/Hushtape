package com.example.hushtape.offline

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.combinedClickable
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
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.hushtape.R
import com.example.hushtape.recording.CancelTranscriptionSheet
import com.example.hushtape.recording.RecordingState
import com.example.hushtape.recording.shortDuration
import com.example.hushtape.ui.*
import kotlinx.coroutines.launch

@Composable
internal fun TranscriptionTasksPage(recordings: RecordingState, focusId: String?, standalone: Boolean, onBack: () -> Unit, bottomClearance: Dp = 0.dp, active: Boolean = true,
    loadMoreEvents: kotlinx.coroutines.flow.Flow<Unit>? = null, onBatch: () -> Unit = {}, onOpen: (String) -> Unit) {
    val queue by TranscriptionQueue.state.collectAsState()
    val speakers by TranscriptionStage.speakers.collectAsState()
    val list = rememberLazyListState()
    val toast = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    var cancelId by remember { mutableStateOf<String?>(null) }
    val bounds = remember { mutableStateMapOf<String, Rect>() }
    var dragging by remember { mutableStateOf<String?>(null) }
    var point by remember { mutableStateOf(Offset.Zero) }
    var snapshot by remember { mutableStateOf(emptyList<String>()) }
    val pending = queue.jobs.filter { it.pending }
    val allRecent = queue.jobs.filterNot { it.pending }.asReversed()
    var recentLimit by rememberSaveable { mutableIntStateOf(5) }
    val recent = allRecent.take(recentLimit)
    val recentCount by rememberUpdatedState(allRecent.size)
    LaunchedEffect(loadMoreEvents, active) {
        if (active) loadMoreEvents?.collect {
            val added = (recentCount - recentLimit).coerceIn(0, 5)
            if (added > 0) {
                recentLimit += added
                scope.launch { toast.showSnackbar("已加载 $added 条近期结果", duration = SnackbarDuration.Short) }
            }
        }
    }
    val jobs = pending + recent
    val movable = queue.movableJobs().map { it.token }
    val byId = recordings.recordings.associateBy { it.id }
    val currentJobs by rememberUpdatedState(jobs)
    LaunchedEffect(focusId) {
        val recentIndex = allRecent.indexOfFirst { it.recordingId == focusId }
        if (recentIndex >= recentLimit) recentLimit = (recentIndex / 5 + 1) * 5
        withFrameNanos { }
        val index = currentJobs.indexOfFirst { it.recordingId == focusId }
        if (index >= 0) list.scrollToItem(index + 2)
    }

    Box(Modifier.fillMaxSize()) {
    LazyColumn(Modifier.fillMaxSize(), state = list,
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 12.dp + bottomClearance),
        verticalArrangement = Arrangement.spacedBy(8.dp)) {
        item(key = "task header") {
            DesignHeader("转写任务", if (standalone) onBack else null) {
                TextButton(onClick = onBatch) { Text("批量转写") }
            }
        }
        item(key = "task messages") {
            if (queue.storageFailed) DesignMessage("队列保存失败，已保留原顺序", error = true)
            if (queue.serviceFailed) TextButton(onClick = TranscriptionQueue::resumeFromVisibleScreen) { Text("重试启动转写服务") }
        }
        if (jobs.isEmpty()) item(key = "empty queue") {
            DesignSection("等待中")
            DesignEmptyState("队列为空", R.drawable.proto_task_empty)
        }
                items(jobs, key = { it.token }) { job ->
                    val recording = byId[job.recordingId]
                    val head = queue.next?.token == job.token
                    val micPaused = job.pausedByRecording
                    val status = when {
                        micPaused -> "因录音暂停"
                        job.status == TranscriptionStatus.Paused -> "已暂停"
                        job.status == TranscriptionStatus.Running && speakers -> "正在识别说话人"
                        job.status == TranscriptionStatus.Running -> "正在转写"
                        job.status == TranscriptionStatus.Waiting -> "等待转写"
                        job.status == TranscriptionStatus.Done -> "已完成"
                        job.status == TranscriptionStatus.Cancelled -> "已取消"
                        else -> "失败"
                    }
                    val art = when {
                        micPaused || job.status == TranscriptionStatus.Paused -> R.drawable.ms_alarm
                        job.status == TranscriptionStatus.Running -> R.drawable.ms_alarm
                        job.status == TranscriptionStatus.Done -> R.drawable.ms_check
                        !job.pending -> R.drawable.ms_warning
                        else -> R.drawable.ms_alarm
                    }
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (job.token == pending.firstOrNull()?.token) DesignSection("等待中")
                        if (job.token == recent.firstOrNull()?.token) Box(Modifier.padding(top = 8.dp, bottom = 4.dp)) { DesignSection("近期结果") }
                        val showProgress = job.pending && (job.status == TranscriptionStatus.Running || job.processedMillis > 0)
                        DesignRow(recording?.title ?: "录音已删除", subtitle = if (showProgress) null else status,
                            art = art, highlighted = focusId == job.recordingId,
                            modifier = Modifier.onGloballyPositioned { bounds[job.token] = it.boundsInRoot() },
                            onClick = if (recording != null) ({ onOpen(job.recordingId) }) else null,
                            onLongClick = if (job.pending) ({ cancelId = job.recordingId }) else null,
                            onLongClickLabel = "取消任务",
                            supportingContent = if (showProgress) ({
                                val percent = job.percent(recording?.durationMillis ?: 0)
                                Row(Modifier.height(16.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                                    DesignProgressIndicator(progress = { percent / 100f }, modifier = Modifier.weight(1f))
                                    Text("$percent%", fontSize = 11.sp, lineHeight = 16.sp)
                                }
                            }) else null) {
                            Box(Modifier.height(45.dp), contentAlignment = Alignment.Center) {
                                when {
                                    job.pending -> {
                                        var origin by remember { mutableStateOf(Offset.Zero) }
                                        Box(Modifier.onGloballyPositioned { origin = it.boundsInRoot().topLeft }.pointerInput(job.token, job.token in movable) {
                                            if (job.token !in movable) return@pointerInput
                                            detectDragGesturesAfterLongPress(
                                                onDragStart = {
                                                    snapshot = TranscriptionQueue.state.value.movableJobs().map { it.token }
                                                    dragging = job.token
                                                    point = origin + it
                                                },
                                                onDrag = { change, delta -> change.consume(); point += delta },
                                                onDragCancel = { dragging = null },
                                                onDragEnd = {
                                                    val target = snapshot.firstOrNull { bounds[it]?.contains(point) == true }
                                                    if (dragging == job.token && target != null && job.token in snapshot) {
                                                        val order = snapshot.toMutableList()
                                                        val index = order.indexOf(target)
                                                        order.remove(job.token)
                                                        order.add(index, job.token)
                                                        if (!TranscriptionQueue.reorderWaiting(order)) scope.launch {
                                                            toast.showSnackbar("队列已变化，请重试", duration = SnackbarDuration.Short)
                                                        }
                                                    }
                                                    dragging = null
                                                })
                                        }) {
                                            val paused = job.status == TranscriptionStatus.Paused
                                            DesignAction(if (paused) R.drawable.ms_play_arrow else R.drawable.ms_pause,
                                                if (paused) "继续转写" else "暂停转写") {
                                                if (paused && recordings.phase != com.example.hushtape.recording.RecordingPhase.IDLE &&
                                                    recordings.phase != com.example.hushtape.recording.RecordingPhase.PAUSED) {
                                                    scope.launch { toast.showSnackbar("请先暂停当前录音任务", duration = SnackbarDuration.Short) }
                                                } else if (paused) TranscriptionQueue.resume(job.token) else TranscriptionQueue.pause(job.token)
                                            }
                                        }
                                    }
                                    job.status == TranscriptionStatus.Failed || job.status == TranscriptionStatus.Cancelled ->
                                        TextButton(onClick = { TranscriptionQueue.enqueue(job.recordingId) },
                                            enabled = recording != null && !queue.storageFailed) { Text("重试") }
                                }
                            }
                        }
                    }
                }
    }
    PrototypeToast(toast, Modifier.align(Alignment.BottomCenter))
    }
    cancelId?.takeIf { active }?.let { id ->
        CancelTranscriptionSheet(onDismiss = { cancelId = null }) { cancelId = null; TranscriptionQueue.cancel(id) }
    }
}
