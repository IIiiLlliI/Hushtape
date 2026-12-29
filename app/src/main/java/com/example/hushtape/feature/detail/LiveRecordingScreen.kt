package com.example.hushtape.feature.detail

import android.os.SystemClock
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.hushtape.R
import com.example.hushtape.feature.RecordingControls
import com.example.hushtape.feature.RenameRecordingSheet
import com.example.hushtape.feature.recordingTime
import com.example.hushtape.feature.transcription.AutoTranscriptionPrompt
import com.example.hushtape.recording.session.RecordingClock
import com.example.hushtape.recording.session.RecordingPhase
import com.example.hushtape.recording.session.RecordingRuntime
import com.example.hushtape.recording.session.RecordingState
import com.example.hushtape.ui.components.EditableRow
import com.example.hushtape.ui.components.PageHeader
import com.example.hushtape.ui.components.PageLayout
import com.example.hushtape.ui.components.PlaybackButton
import kotlin.math.sqrt
import kotlinx.coroutines.*

/**
 * 录制中的详情页。草稿标题、实时波形和标记绑定当前会话，暂停期间保留编辑入口。
 *
 * LiveRecorderArtwork 表示录音阶段，AudioWaveform 显示真实电平，两者的数据源独立。
 * 草稿与标记共享会话标识，底部操作通过 RecordingControls 交给前台服务。
 */
@Composable
internal fun LiveRecordingScreen(
    id: String,
    state: RecordingState,
    visible: Boolean,
    actions: RecordingControls,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    // 编辑器按会话标识绑定草稿，后续发布录音时沿用相同的标记关联。
    val editor = rememberBookmarkEditor("$id.m4a")
    val paused = state.phase == RecordingPhase.PAUSED
    val recording = state.phase == RecordingPhase.RECORDING
    // 页面重新可见时先显示最近一次峰值快照，仅录制期间持续订阅高频更新。
    val peaks = produceState(emptyList<Float>(), visible, state.phase, id) {
        if (visible) {
            value = RecordingRuntime.liveWaveform.value
            if (recording) RecordingRuntime.liveWaveform.collect { value = it }
        }
    }
    // 暂停时仍允许标记和改名。进入保存阶段后禁止再次操作当前会话。
    val interactive = state.phase.hasActiveSession
    val title =
        state.draftTitle ?: java.text.SimpleDateFormat("yyyy-MM-dd HH:mm", java.util.Locale.ROOT)
            .format(java.util.Date(id.substringBefore('-').toLongOrNull() ?: 0L))
    var editing by rememberSaveable(id) { mutableStateOf(false) }
    var saving by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf(false) }
    PageLayout {
        PageHeader(
            if (paused) stringResource(R.string.recording_paused) else if (interactive) "正在录音" else stringResource(R.string.recording_saving),
            onBack
        )
        Box(Modifier.fillMaxWidth().weight(1f)) {
            // 滚动内容为底部固定操作行预留空间，书签较多时末项仍可滚动到按钮上方。
            Column(
                Modifier.fillMaxSize().verticalScroll(rememberScrollState())
                    .padding(bottom = 112.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                LiveRecorderArtwork(recording, paused, visible)
                LiveRecordingClock(state.clock, visible)
                AudioWaveform(
                    { peaks.value },
                    Modifier.fillMaxWidth().padding(horizontal = 20.dp).height(58.dp),
                    capacity = 60
                )
                // 自动转写提示与标记列表共用正文滚动区，提示的显示条件独立于书签加载状态。
                AutoTranscriptionPrompt(visible && interactive && !editing)
                EditableRow(
                    "$title.m4a", "AAC · 44.1 kHz · 96 kbps · 单声道", R.drawable.ms_audio_file,
                    enabled = interactive, onEdit = { editing = true })
                BookmarkRows(editor)
                if (error) Text("无法保存录音名称", color = MaterialTheme.colorScheme.error)
            }
            // 底部三项依次为添加标记、暂停或继续、结束保存。标记写入忙碌仅影响第一项。
            Row(
                Modifier.fillMaxWidth().align(Alignment.BottomCenter).padding(bottom = 8.dp),
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.CenterVertically
            ) {
                PlaybackButton(
                    "标记",
                    R.drawable.ms_turned_in,
                    enabled = interactive && editor.ready && !editor.busy,
                    size = 54.dp,
                    whiteBackground = true,
                    shadowElevation = 3.dp
                ) { editor.add(state.clock.elapsedAt(SystemClock.elapsedRealtime())) }
                PlaybackButton(
                    if (paused) "继续录音" else "暂停录音",
                    if (paused) R.drawable.ms_play_arrow else R.drawable.ms_pause,
                    primary = true,
                    size = 84.dp,
                    enabled = interactive,
                    shadowElevation = 3.dp,
                    onClick = if (paused) actions.resume else actions.pause
                )
                PlaybackButton(
                    stringResource(R.string.recording_end),
                    R.drawable.ms_stop,
                    size = 54.dp,
                    enabled = interactive,
                    shadowElevation = 3.dp,
                    onClick = actions.end
                )
            }
        }
    }
    // 草稿改名由 RecordingRuntime 提交。写入结果返回前保持忙碌，失败提示留在详情正文。
    if (editing) RenameRecordingSheet(title, saving, { if (!saving) editing = false }) { next ->
        saving = true
        scope.launch {
            error = !RecordingRuntime.renameDraft(context, id, next)
            saving = false
            editing = false
        }
    }
}

/** 实时录音时钟，按会话状态更新显示时长。 */
@Composable
private fun LiveRecordingClock(clock: RecordingClock, visible: Boolean) {
    Text(
        recordingTime(clock, visible, precise = true), fontSize = 44.sp,
        style = LocalTextStyle.current.copy(fontFeatureSettings = "tnum")
    )
}

/** 绘制电平序列，按可用宽度限制可见波形柱数量。 */
@Composable
private fun AudioWaveform(
    peaks: () -> List<Float>,
    modifier: Modifier,
    capacity: Int
) {
    val accent = MaterialTheme.colorScheme.primary
    Canvas(modifier) {
        val values = peaks()
        // 合并相邻采样绘制圆角波形柱。
        val slots = maxOf(capacity, values.size, 1)
        val count = minOf(slots, (size.width / 9.dp.toPx()).toInt().coerceAtLeast(1))
        val leading = slots - values.size
        val spacing = size.width / count
        val middle = size.height / 2
        for (index in 0 until count) {
            val from = index * slots / count
            val until = ((index + 1) * slots / count).coerceAtLeast(from + 1)
            var peak = 0f
            for (sample in from until until) peak =
                maxOf(peak, values.getOrNull(sample - leading) ?: 0f)
            val x = (index + 0.5f) * spacing
            val amplitude = maxOf(3.dp.toPx(), sqrt(peak.coerceIn(0f, 1f)) * middle * 0.82f)
            val color = if (index % 3 == 1) androidx.compose.ui.graphics.Color(0xFFD6AA94) else accent
            drawLine(
                color, Offset(x, middle - amplitude), Offset(x, middle + amplitude),
                minOf(6.dp.toPx(), spacing * .7f), StrokeCap.Round
            )
        }
    }
}
