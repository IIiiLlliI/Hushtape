// 展示新版结构化字幕和旧版纯文本；播放高亮、自动跟随与点选跳转以播放器的同一个毫秒位置为准。

package com.example.hushtape.feature.detail

import androidx.compose.foundation.interaction.DragInteraction
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.hushtape.R
import com.example.hushtape.feature.shortDuration
import com.example.hushtape.feature.transcription.TranscriptionControls
import com.example.hushtape.offline.OfflineModels
import com.example.hushtape.offline.TranscriptionQueue
import com.example.hushtape.offline.TranscriptionStage
import com.example.hushtape.offline.TranscriptionStatus
import com.example.hushtape.offline.pipeline.CaptionPlaybackIndex
import com.example.hushtape.offline.pipeline.cleanTranscriptText
import com.example.hushtape.recording.playback.RecordingPlayback
import com.example.hushtape.recording.storage.RecordingTranscript
import com.example.hushtape.recording.storage.SavedRecording
import com.example.hushtape.ui.components.SectionTitle

/** 文本页组合跟随控制与字幕列表，播放位置来自详情页共享的 RecordingPlayback。 */
@Composable
internal fun TranscriptPage(
    saved: SavedRecording, display: RecordingTranscript?, playback: RecordingPlayback,
    playbackAllowed: Boolean, visible: Boolean, initialPosition: Long?,
    onLocated: () -> Unit, onShowTasks: () -> Unit,
    onCancel: () -> Unit, onRetranscribe: () -> Unit
) {
    val context = LocalContext.current
    val queue by TranscriptionQueue.state.collectAsState()
    val job = queue.jobs.firstOrNull { it.recordingId == saved.id }
    val speakers by TranscriptionStage.speakers.collectAsState()
    val supported = remember(context) { OfflineModels(context).supported }
    val body = Modifier.fillMaxSize().padding(horizontal = 16.dp)
    if (display == null) {
        Box(body) {
            TranscriptionControls(
                saved, job, queue, supported, speakers, onShowTasks,
                onStart = { TranscriptionQueue.enqueue(saved.id) }, onCancel = onCancel
            )
        }
        return
    }

    val document = display.document
    val captions = document?.timeline?.captions.orEmpty()
    // 索引绑定当前字幕版本，播放头变化时仅查询活动片段。
    val index = remember(captions) { CaptionPlaybackIndex(captions) }
    val active = index.activeAt(playback.state.positionMillis)
    val list = rememberLazyListState()
    var follow by rememberSaveable(saved.id, initialPosition) { mutableStateOf(initialPosition == null) }
    var located by rememberSaveable(saved.id, initialPosition) { mutableStateOf(false) }
    // 搜索定位只在字幕和播放器都就绪后执行一次，换版或恢复页签时沿用用户的阅读位置。
    LaunchedEffect(initialPosition, playback.state.ready, captions) {
        val target = initialPosition ?: return@LaunchedEffect
        if (located || !playback.state.ready) return@LaunchedEffect
        playback.seek(target)
        val match = captions.indexOfFirst { it.startMillis == target }
        if (match >= 0) {
            list.scrollToItem(match)
            onLocated()
        }
        located = true
    }
    LaunchedEffect(list) {
        list.interactionSource.interactions.collect {
            if (it is DragInteraction.Start) follow = false
        }
    }
    LaunchedEffect(visible, follow, active, captions) {
        if (!visible || !follow || active < 0) return@LaunchedEffect
        val layout = list.layoutInfo
        // 只有活跃字幕滑出可见区时才滚动，连续播放时保留稳定的阅读位置。
        val fullyVisible = layout.visibleItemsInfo.any {
            it.index == active && it.offset >= layout.viewportStartOffset &&
                    it.offset + it.size <= layout.viewportEndOffset
        }
        if (!fullyVisible) list.scrollToItem(active)
    }
    Column(body, verticalArrangement = Arrangement.spacedBy(3.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.weight(1f)) { SectionTitle("转写文本") }
            if (!follow) TextButton(onClick = { follow = true }) { Text(stringResource(R.string.transcript_resume_follow)) }
            if (job?.pending != true) TextButton(
                enabled = supported && !queue.storageFailed, onClick = onRetranscribe
            ) { Text(stringResource(R.string.transcription_restart)) }
        }
        // 重转写时保留旧字幕的播放、滚动和定位，进度单独占一行。
        if (job?.pending == true) {
            val label = when (job.status) {
                TranscriptionStatus.Paused -> "已暂停"
                TranscriptionStatus.Running -> if (speakers) "正在识别说话人" else "转写中 ${job.percent(saved.durationMillis)}%"
                else -> "等待转写"
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(label, modifier = Modifier.weight(1f))
                TextButton(onClick = onShowTasks) { Text("查看队列") }
                TextButton(enabled = !queue.storageFailed, onClick = onCancel) { Text(stringResource(R.string.recording_cancel)) }
            }
        }
        Text(
            "自动转写和说话人识别可能有误",
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            fontSize = 11.sp
        )
        LazyColumn(
            state = list,
            modifier = Modifier.weight(1f),
            contentPadding = PaddingValues(top = 6.dp, bottom = 14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            // 旧版文本缺少时间边界，不提供逐句定位。
            if (captions.isEmpty()) item {
                Text(
                    display.legacy?.let(::cleanTranscriptText)?.takeUnless(String::isBlank) ?: stringResource(R.string.transcription_no_speech)
                )
            }
            // 每行对应一个时间片段。高亮由播放索引计算，点击只提交定位请求，不单独保存选中行。
            itemsIndexed(captions) { position, caption ->
                val highlighted = active == position
                Surface(
                    onClick = { playback.seek(caption.startMillis) },
                    enabled = playbackAllowed && playback.state.ready,
                    shape = androidx.compose.foundation.shape.RoundedCornerShape(31.dp),
                    color = if (highlighted) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surface,
                    modifier = Modifier.fillMaxWidth().semantics { selected = highlighted }) {
                    Column(
                        Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        // 时间与说话人共用片段头部。缺少说话人标签时仍保留时间和可定位正文。
                        Row(
                            Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                shortDuration(caption.startMillis),
                                color = MaterialTheme.colorScheme.primary,
                                fontSize = 11.sp
                            )
                            // 名称映射属于当前字幕文档，未改名时用说话人编号生成默认显示名。
                            caption.speaker?.let { speaker ->
                                Text(
                                    document?.names?.get(speaker) ?: stringResource(R.string.transcript_speaker_number, speaker + 1),
                                    fontSize = 11.sp,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                        Text(caption.text, fontSize = 14.sp, lineHeight = 20.sp)
                    }
                }
            }
        }
    }
}
