package com.example.hushtape.recording

import android.os.SystemClock
import androidx.activity.compose.BackHandler
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.ui.graphics.graphicsLayer
import kotlinx.coroutines.flow.collectLatest
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.togetherWith
import com.example.hushtape.ui.theme.HushtapeMotion
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.zIndex
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.hushtape.R
import com.example.hushtape.offline.*
import com.example.hushtape.ui.*
import kotlinx.coroutines.*
import java.io.IOException
import kotlin.math.roundToLong
import kotlin.math.sqrt

@Composable
internal fun RecordingDetails(state: RecordingState, saved: SavedRecording?, live: Boolean, visible: Boolean,
    playback: RecordingPlayback, recordingActions: RecordingControlsActions, onBack: () -> Unit,
    onExport: (SavedRecording) -> Unit, onShowTasks: () -> Unit = {}, initialText: Boolean = false,
    initialPosition: Long? = null) {
    if (live) {
        LiveRecording(state, visible, recordingActions, onBack)
        return
    }
    if (saved == null) return
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val pager = rememberPagerState(initialPage = if (initialText) 1 else 0) { 2 }
    val bookmarks = rememberBookmarkEditor(saved.id)
    var dialog by rememberSaveable(saved.id) { mutableStateOf<String?>(null) }
    var speed by remember { mutableStateOf(false) }
    val queue by TranscriptionQueue.state.collectAsState()
    val job = queue.jobs.firstOrNull { it.recordingId == saved.id }
    val speakers by TranscriptionStage.speakers.collectAsState()
    val supported = remember(context) { OfflineModels(context).supported }

    val playbackAllowed = state.phase == RecordingPhase.IDLE || state.phase == RecordingPhase.PAUSED
    DisposableEffect(saved.id, playback) {
        playback.open(saved)
        onDispose { playback.close() }
    }
    LaunchedEffect(visible, playbackAllowed, playback.state.playing) {
        if (!playbackAllowed || !visible) playback.pause()
        while (visible && playbackAllowed && playback.state.playing) {
            playback.refresh()
            delay(100)
        }
    }
    val envelope by produceState<List<Float>?>(null, saved.id, playbackAllowed) {
        value = null
        if (playbackAllowed) {
            value = withContext(Dispatchers.IO) {
                try {
                    readSavedWaveform(saved, initialPosition ?: playback.restoredPosition(saved)) { partial ->
                        withContext(Dispatchers.Main) { value = partial }
                    }
                } catch (error: CancellationException) {
                    throw error
                } catch (_: IOException) {
                    value ?: emptyList()
                } catch (_: RuntimeException) {
                    value ?: emptyList()
                }
            }
        }
    }
    val captionList = rememberLazyListState()
    var followCaptions by rememberSaveable(saved.id) { mutableStateOf(true) }
    val transcript by produceState<TranscriptDisplay?>(null, saved.id, saved.transcriptRevision) {
        value = withContext(Dispatchers.IO) {
            try {
                if (saved.timelineFile.isFile) TranscriptDisplay(saved.transcriptRevision, document = readTranscriptDocument(saved.timelineFile))
                else TranscriptDisplay(saved.transcriptRevision, legacy = cleanTranscriptText(saved.transcriptFile.readText()))
            } catch (_: IOException) {
                null
            } catch (_: IllegalStateException) {
                null
            }
        }
    }
    val searchNotice = remember { SnackbarHostState() }
    var searchLocated by rememberSaveable(saved.id, initialPosition) { mutableStateOf(false) }
    LaunchedEffect(initialPosition, transcript, playback.state.ready) {
        val target = initialPosition ?: return@LaunchedEffect
        val captions = transcript?.document?.timeline?.captions ?: return@LaunchedEffect
        if (searchLocated || !playback.state.ready) return@LaunchedEffect
        followCaptions = false
        playback.seek(target)
        val index = captions.indexOfFirst { it.startMillis == target }
        if (index >= 0) captionList.scrollToItem(index)
        searchLocated = true
        if (index >= 0) searchNotice.showSnackbar("已定位到搜索结果", duration = SnackbarDuration.Short)
    }

    fun addMark() {
        if (playbackAllowed && playback.state.ready) bookmarks.add(playback.state.positionMillis)
    }
    Box(Modifier.fillMaxSize()) {
    CollapsingDetailPage(pageKey = pager.currentPage, header = {
        DesignHeader(saved.title, onBack) {
            DesignHeaderAction(R.drawable.ms_more_vert, "录音操作") { dialog = "actions" }
        }
        AudioTextTabs(pager)
        val category = state.folderCatalog.folders.firstOrNull { it.id == state.folderCatalog.assignments[saved.id] }?.title ?: "未分类"
        Text("${recordingDate(saved.createdAt)}  ·  $category  ·  M4A",
            color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
        PlaybackPanel(playback, playbackAllowed, envelope, onSpeed = { speed = true }, onMark = ::addMark,
            canMark = bookmarks.ready && !bookmarks.busy,
            onBlocked = { scope.launch { searchNotice.showSnackbar("请先暂停当前录音", duration = SnackbarDuration.Short) } })
    }) {
        val contentExtent = LocalDetailContentExtent.current
        HorizontalPager(state = pager, modifier = Modifier.weight(1f).expandedListViewport(), pageSpacing = 20.dp, verticalAlignment = Alignment.Top) { page ->
            val pageExtent: (Int) -> Unit = if (page == pager.currentPage) contentExtent else { _ -> }
            CompositionLocalProvider(LocalDetailContentExtent provides pageExtent) {
            if (page == 0) {
                Column(Modifier.fillMaxSize().unclippedVerticalScroll().padding(start = 16.dp, end = 16.dp, top = 14.dp, bottom = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    DesignSection("时间标记")
                    BookmarkRows(bookmarks, live = false, seek = { if (playbackAllowed) playback.seek(it) })
                }
            } else if (transcript != null && job?.pending != true) {
                Box(Modifier.fillMaxSize().padding(horizontal = 16.dp)) {
                TranscriptPage(transcript, playback, playbackAllowed, visible && pager.currentPage == 1,
                    captionList, followCaptions, onFollow = { followCaptions = it }, onRetranscribe = { dialog = "retranscribe" })
                }
            } else {
                Box(Modifier.fillMaxSize().padding(horizontal = 16.dp)) {
                TranscriptionPrototypeState(saved, job, queue, supported, speakers, onShowTasks,
                    onStart = { TranscriptionQueue.enqueue(saved.id) }, onCancel = { dialog = "cancel" })
                }
            }
        }
        }
    }

    PrototypeToast(searchNotice, Modifier.align(Alignment.BottomCenter))
    }

    if (speed) DesignSingleChoiceSheet(
        title = "播放倍速",
        options = playbackSpeeds,
        selected = playback.state.speed,
        art = R.drawable.ms_speed,
        label = ::speedLabel,
        onDismiss = { speed = false },
        onSelect = playback::setSpeed,
    )
    if (dialog == "actions") RecordingActionsSheet(saved, onDismiss = { dialog = null }, onExport = onExport,
        onDeleted = onBack, onRenamed = { scope.launch { searchNotice.showSnackbar("已保存名称", duration = SnackbarDuration.Short) } })
    when (dialog) {
        "retranscribe" -> ConfirmationSheet("重新转写这条录音？",
            "完成后才替换旧字幕。取消或失败会保留旧字幕，时间标记也会保留。",
            "加入转写队列", art = R.drawable.ms_subtitles, onDismiss = { dialog = null }) {
            dialog = null
            TranscriptionQueue.enqueue(saved.id)
        }
        "cancel" -> CancelTranscriptionSheet(onDismiss = { dialog = null }) {
            dialog = null
            TranscriptionQueue.cancel(saved.id)
        }
    }
}

@Composable
private fun LiveRecording(state: RecordingState, visible: Boolean, actions: RecordingControlsActions, onBack: () -> Unit) {
    val id = state.sessionId ?: return
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val editor = rememberBookmarkEditor("$id.m4a")
    val paused = state.phase == RecordingPhase.PAUSED
    val recording = state.phase == RecordingPhase.RECORDING
    val peaks = produceState(emptyList<Float>(), visible, state.phase, id) {
        if (visible) {
            value = RecordingRuntime.liveWaveform.value
            if (recording) RecordingRuntime.liveWaveform.collect { value = it }
        }
    }
    val interactive = paused || state.phase == RecordingPhase.RECORDING
    val title = state.draftTitle ?: java.text.SimpleDateFormat("yyyy-MM-dd HH:mm", java.util.Locale.ROOT)
        .format(java.util.Date(id.substringBefore('-').toLongOrNull() ?: 0L))
    var editing by rememberSaveable(id) { mutableStateOf(false) }
    var saving by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf(false) }
    DesignPage {
        DesignHeader(if (paused) "录音已暂停" else if (interactive) "正在录音" else "正在保存录音", onBack)
        Box(Modifier.fillMaxWidth().weight(1f)) {
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(bottom = 112.dp),
            horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
            LiveRecorderArtwork(recording, paused, visible)
            LiveRecordingClock(state.clock, visible)
            AudioWaveform({ peaks.value }, null, Modifier.fillMaxWidth().padding(horizontal = 20.dp).height(58.dp), capacity = 60)
            AutoTranscriptionPrompt(visible && interactive && !editing)
            DesignEditableRow("$title.m4a", "AAC · 44.1 kHz · 96 kbps · 单声道", R.drawable.ms_audio_file,
                enabled = interactive, onEdit = { editing = true })
            BookmarkRows(editor, live = true)
            if (error) Text("无法保存录音名称", color = MaterialTheme.colorScheme.error)
        }
        Row(Modifier.fillMaxWidth().align(Alignment.BottomCenter).padding(bottom = 8.dp), horizontalArrangement = Arrangement.SpaceEvenly,
            verticalAlignment = Alignment.CenterVertically) {
            PlaybackButton("标记", R.drawable.ms_turned_in, enabled = interactive && editor.ready && !editor.busy,
                size = 54.dp, whiteBackground = true, shadowElevation = 3.dp) { editor.add(state.clock.elapsedAt(SystemClock.elapsedRealtime())) }
            PlaybackButton(if (paused) "继续录音" else "暂停录音", if (paused) R.drawable.ms_play_arrow else R.drawable.ms_pause,
                primary = true, size = 84.dp, enabled = interactive, shadowElevation = 3.dp, onClick = if (paused) actions.resume else actions.pause)
            PlaybackButton("结束并保存", R.drawable.ms_stop, size = 54.dp, enabled = interactive, shadowElevation = 3.dp, onClick = actions.end)
        }
    }
    }
    if (editing) RenameRecordingSheet(title, saving, { if (!saving) editing = false }) { next ->
        saving = true
        scope.launch {
            error = !RecordingRuntime.renameDraft(context, id, next)
            saving = false
            editing = false
        }
    }
}

@Composable
private fun LiveRecordingClock(clock: RecordingClock, visible: Boolean) {
    Text(recordingTimestamp(recordingElapsed(clock, visible)), fontSize = 44.sp,
        style = LocalTextStyle.current.copy(fontFeatureSettings = "tnum"))
}

@Composable
private fun RenameRecordingSheet(title: String, busy: Boolean, onDismiss: () -> Unit, onSave: (String) -> Unit) {
    DesignSheet(onDismiss, busy = busy, showHandle = false) { RenameRecordingContent(title, busy, onDismiss, onSave = onSave) }
}

@Composable
private fun RenameRecordingContent(title: String, busy: Boolean, onDismiss: () -> Unit, error: String? = null,
    onSave: (String) -> Unit) {
    var input by rememberSaveable(title) { mutableStateOf(title) }
    val name = input.trim().removeSuffix(".m4a").trim()
    DesignConfirmationContent("重命名当前文件", "保存后沿用此名称，文件后缀为 .m4a。", "保存名称",
        R.drawable.ms_edit, busy = busy, error = error, onDismiss = onDismiss, onConfirm = { onSave(name) },
        confirmEnabled = name.isNotBlank(), busyLabel = "正在保存名称…", input = {
        OutlinedTextField(input, { input = it.take(RecordingStore.MAX_TITLE_LENGTH) }, modifier = Modifier.fillMaxWidth(),
            singleLine = true, enabled = !busy, isError = error != null,
            label = { Text("新名称") }, shape = MaterialTheme.shapes.large)
    })
}

@Composable
internal fun ConfirmationSheet(title: String, description: String, action: String, busy: Boolean = false,
    dismiss: String = "取消", art: Int = R.drawable.ms_delete, onDismiss: () -> Unit, onConfirm: () -> Unit) {
    DesignSheet({ if (!busy) onDismiss() }, busy = busy, showHandle = false) {
        ConfirmationContent(title, description, action, busy, dismiss, art, onDismiss, onConfirm = onConfirm)
    }
}

@Composable
private fun ConfirmationContent(title: String, description: String, action: String, busy: Boolean,
    dismiss: String, art: Int, onDismiss: () -> Unit, error: String? = null, onConfirm: () -> Unit) {
    DesignConfirmationContent(title, description, action, art, busy, dismiss, error, onDismiss, onConfirm)
}

@Composable
internal fun CancelTranscriptionSheet(onDismiss: () -> Unit, onConfirm: () -> Unit) {
    ConfirmationSheet("取消转写？", "已保存的原音仍可正常播放。之后可从近期结果重试，任务会加入队尾。",
        "取消任务", dismiss = "继续转写", art = R.drawable.ms_cancel, onDismiss = onDismiss, onConfirm = onConfirm)
}

internal fun speedLabel(rate: Float): String = "${if (rate == rate.toInt().toFloat()) rate.toInt().toString() else rate.toString()}×"

@Composable
private fun PlaybackPanel(playback: RecordingPlayback, allowed: Boolean, envelope: List<Float>?, onSpeed: () -> Unit,
    onMark: () -> Unit, canMark: Boolean, onBlocked: () -> Unit) {
    val state = playback.state
    val duration = state.durationMillis.coerceAtLeast(1)
    val seekable = state.ready && allowed
    Surface(Modifier.fillMaxWidth().zIndex(1f), shadowElevation = 1.dp, shape = androidx.compose.foundation.shape.RoundedCornerShape(40.dp)) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 22.dp, vertical = 20.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)) {
            val seek = { fraction: Float -> playback.seek((fraction.coerceIn(0f, 1f) * duration).roundToLong()) }
            val seekAt = { x: Float, width: Int ->
                playback.seek((playback.state.positionMillis + (x / width.coerceAtLeast(1) - .5f) * 7000f)
                    .toLong().coerceIn(0L, duration))
            }
            val waveform = Modifier.fillMaxWidth().height(58.dp).then(if (seekable) Modifier
                .pointerInput(duration) {
                    detectTapGestures { seekAt(it.x, size.width) }
                }.pointerInput(duration) {
                    detectDragGestures { change, delta ->
                        change.consume()
                        playback.seek((playback.state.positionMillis - delta.x / size.width.coerceAtLeast(1) * 7000f)
                            .toLong().coerceIn(0L, duration))
                    }
                }.semantics {
                    contentDescription = "播放进度"
                    progressBarRangeInfo = ProgressBarRangeInfo(state.positionMillis.toFloat() / duration, 0f..1f)
                    setProgress { seek(it); true }
                } else Modifier)
            ScrollingPlaybackWaveform(envelope.orEmpty(), state.positionMillis, duration, state.playing, waveform)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text(shortDuration(state.positionMillis), color = MaterialTheme.colorScheme.primary)
                Text(shortDuration(state.durationMillis), color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            if (state.failed) Text("无法播放这条录音", color = MaterialTheme.colorScheme.error)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                PlaybackButton("播放倍速 ${speedLabel(state.speed)}", text = speedLabel(state.speed), size = 42.dp, enabled = seekable, onClick = onSpeed)
                PlaybackButton("后退 15 秒", R.drawable.ms_history, size = 42.dp, iconSize = 24.dp, enabled = seekable) { playback.skip(false) }
                PlaybackButton(if (state.playing) "暂停播放" else "播放",
                    if (state.playing) R.drawable.ms_pause else R.drawable.ms_play_arrow,
                    primary = true, enabled = state.ready, onClick = { if (allowed) playback.toggle() else onBlocked() })
                PlaybackButton("前进 15 秒", R.drawable.ms_history, mirrored = true, size = 42.dp, iconSize = 24.dp, enabled = seekable) { playback.skip(true) }
                PlaybackButton("添加时间标记", R.drawable.ms_turned_in, size = 42.dp, iconSize = 24.dp, enabled = seekable && canMark, onClick = onMark)
            }
        }
    }
}

@Composable
private fun AudioWaveform(peaks: () -> List<Float>, progress: Float?, modifier: Modifier, capacity: Int = 0) {
    val accent = MaterialTheme.colorScheme.primary
    val track = MaterialTheme.colorScheme.outlineVariant
    Canvas(modifier) {
        val values = peaks()
        // Aggregate real samples into wider rounded bars; keep playback position in time coordinates.
        val slots = maxOf(capacity, values.size, 1)
        val count = minOf(slots, (size.width / 9.dp.toPx()).toInt().coerceAtLeast(1))
        val leading = slots - values.size
        val spacing = size.width / count
        val middle = size.height / 2
        val marker = progress?.coerceIn(0f, 1f)?.times(size.width)
        for (index in 0 until count) {
            val from = index * slots / count
            val until = ((index + 1) * slots / count).coerceAtLeast(from + 1)
            var peak = 0f
            for (sample in from until until) peak = maxOf(peak, values.getOrNull(sample - leading) ?: 0f)
            val x = (index + 0.5f) * spacing
            val amplitude = maxOf(3.dp.toPx(), sqrt(peak.coerceIn(0f, 1f)) * middle * 0.82f)
            val color = when {
                marker != null && x > marker -> track
                index % 3 == 1 -> androidx.compose.ui.graphics.Color(0xFFD6AA94)
                else -> accent
            }
            drawLine(color, Offset(x, middle - amplitude), Offset(x, middle + amplitude),
                minOf(6.dp.toPx(), spacing * .7f), StrokeCap.Round)
        }
        if (marker != null) drawLine(accent, Offset(marker, 1.dp.toPx()), Offset(marker, size.height - 1.dp.toPx()),
            2.dp.toPx(), StrokeCap.Round)
    }
}

@Composable
internal fun RecordingActionsSheet(saved: SavedRecording, onDismiss: () -> Unit, onExport: (SavedRecording) -> Unit,
    onDeleted: () -> Unit = {}, onRenamed: () -> Unit = {}) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var dialog by rememberSaveable(saved.id) { mutableStateOf<String?>("actions") }
    var saving by remember { mutableStateOf(false) }
    var operationFailed by remember { mutableStateOf(false) }
    val actionPage = dialog
    if (actionPage == "actions" || actionPage == "rename" || actionPage == "delete") {
        fun returnToActions() {
            if (!saving) {
                operationFailed = false
                dialog = "actions"
            }
        }
        DesignSheet(onDismiss = { if (!saving) { operationFailed = false; dialog = null; onDismiss() } }, busy = saving, showHandle = false) {
            BackHandler(enabled = saving || actionPage != "actions") { returnToActions() }
            AnimatedContent(
                targetState = actionPage,
                transitionSpec = {
                    slideInVertically(tween(HushtapeMotion.PageMillis)) { height -> height } togetherWith
                        ExitTransition.None
                },
                label = "recording sheet panel",
            ) { page ->
                Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    when (page) {
                        "actions" -> {
                            DesignSheetTitle("录音操作")
                            DesignMenuRow("重命名", art = R.drawable.ms_edit, onClick = { dialog = "rename" })
                            DesignMenuRow("导出", art = R.drawable.ms_ios_share, onClick = { dialog = null; onDismiss(); onExport(saved) })
                            DesignMenuRow("删除录音", art = R.drawable.ms_delete, onClick = { dialog = "delete" })
                        }
                        "rename" -> RenameRecordingContent(saved.title, saving, ::returnToActions,
                            error = if (operationFailed) "无法保存名称，请检查存储后重试" else null) { title ->
                            operationFailed = false
                            saving = true
                            scope.launch {
                                val renamed = RecordingRuntime.rename(context, saved.id, title)
                                saving = false
                                if (renamed) {
                                    dialog = null
                                    onDismiss(); onRenamed()
                                } else operationFailed = true
                            }
                        }
                        "delete" -> ConfirmationContent("删除这条录音？", "将删除本机的录音、字幕和时间标记。",
                            "删除录音", saving, "取消", R.drawable.ms_delete, ::returnToActions,
                            error = if (operationFailed) "无法删除录音，请检查存储后重试" else null) {
                            operationFailed = false
                            saving = true
                            scope.launch {
                                val removed = RecordingRuntime.delete(context, saved.id)
                                saving = false
                                if (removed) {
                                    dialog = null
                                    TranscriptionQueue.cancel(saved.id)
                                    onDismiss(); onDeleted()
                                } else operationFailed = true
                            }
                        }
                    }
                }
            }
        }
    }
}
