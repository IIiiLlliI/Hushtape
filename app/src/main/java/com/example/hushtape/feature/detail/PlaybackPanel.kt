package com.example.hushtape.feature.detail

import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import com.example.hushtape.R
import com.example.hushtape.feature.shortDuration
import com.example.hushtape.recording.playback.RecordingPlayback
import com.example.hushtape.ui.components.PlaybackButton
import kotlin.math.roundToLong

/**
 * 已保存音频的回放面板，统一进度拖动、波形显示和播放控制。
 *
 * 波形区域负责点击、拖动和无障碍定位，下方按钮提供倍速、快退、播放、快进与标记。
 * @param allowed 当前录音阶段是否允许回放。
 * @param canMark 标记集合是否已加载且没有待提交的写入。
 */
@Composable
internal fun PlaybackPanel(
    playback: RecordingPlayback, allowed: Boolean, envelope: List<Float>, onSpeed: () -> Unit,
    onMark: () -> Unit, canMark: Boolean, onBlocked: () -> Unit
) {
    val state = playback.state
    val duration = state.durationMillis.coerceAtLeast(1)
    val seekable = state.ready && allowed
    Surface(
        Modifier.fillMaxWidth().zIndex(1f),
        shadowElevation = 1.dp,
        shape = androidx.compose.foundation.shape.RoundedCornerShape(40.dp)
    ) {
        Column(
            Modifier.fillMaxWidth().padding(horizontal = 22.dp, vertical = 20.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            val seekLabel = stringResource(R.string.recording_seek)
            val waveform = Modifier.fillMaxWidth().height(58.dp)
            // 手势按七秒视窗换算，读屏按全长换算。越界统一由播放器的 seek 处理。
            val controls = if (!seekable) Modifier else Modifier
                .pointerInput(playback) {
                    detectTapGestures { point ->
                        val delta = (point.x / size.width - .5f) * WaveformWindowMillis
                        playback.seek(playback.state.positionMillis + delta.roundToLong())
                    }
                }
                .pointerInput(playback) {
                    detectDragGestures { change, delta ->
                        change.consume()
                        val shift = delta.x / size.width * WaveformWindowMillis
                        playback.seek(playback.state.positionMillis - shift.roundToLong())
                    }
                }
                .semantics {
                    contentDescription = seekLabel
                    progressBarRangeInfo = ProgressBarRangeInfo(state.positionMillis.toFloat() / duration, 0f..1f)
                    setProgress {
                        playback.seek((it * duration).roundToLong())
                        true
                    }
                }
            ScrollingPlaybackWaveform(
                envelope,
                state.positionMillis,
                duration,
                state.playing,
                waveform.then(controls)
            )
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text(shortDuration(state.positionMillis), color = MaterialTheme.colorScheme.primary)
                Text(
                    shortDuration(state.durationMillis),
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            if (state.failed) Text("无法播放这条录音", color = MaterialTheme.colorScheme.error)
            // 倍速、前后跳转与标记依赖可定位的音频。播放键单独处理录音占用，以保留受阻提示。
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                PlaybackButton(
                    "播放倍速 ${speedLabel(state.speed)}",
                    text = speedLabel(state.speed),
                    size = 42.dp,
                    enabled = seekable,
                    onClick = onSpeed
                )
                PlaybackButton(
                    stringResource(R.string.playback_back_15),
                    R.drawable.ms_history,
                    size = 42.dp,
                    iconSize = 24.dp,
                    enabled = seekable
                ) { playback.skip(false) }
                PlaybackButton(
                    if (state.playing) stringResource(R.string.recording_pause_playback) else stringResource(R.string.recording_play),
                    if (state.playing) R.drawable.ms_pause else R.drawable.ms_play_arrow,
                    primary = true,
                    enabled = state.ready,
                    onClick = { if (allowed) playback.toggle() else onBlocked() })
                PlaybackButton(
                    stringResource(R.string.playback_forward_15),
                    R.drawable.ms_history,
                    mirrored = true,
                    size = 42.dp,
                    iconSize = 24.dp,
                    enabled = seekable
                ) { playback.skip(true) }
                PlaybackButton(
                    "添加时间标记",
                    R.drawable.ms_turned_in,
                    size = 42.dp,
                    iconSize = 24.dp,
                    // 标记文件未完成读取或写入时只禁用新增入口，不中断当前播放。
                    enabled = seekable && canMark,
                    onClick = onMark
                )
            }
        }
    }
}

internal fun speedLabel(rate: Float): String =
    "${if (rate == rate.toInt().toFloat()) rate.toInt().toString() else rate.toString()}×"
