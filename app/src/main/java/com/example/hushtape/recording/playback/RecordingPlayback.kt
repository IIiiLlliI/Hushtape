// 已保存录音的播放器和可观察状态。界面读取毫秒级位置，倍速和快进只改变播放行为，字幕和波形都使用同一音频时间轴。
// 每条录音的播放位置通过注入的读写回调保存，便于 Activity 接入本地偏好。

package com.example.hushtape.recording.playback

import android.media.AudioAttributes
import android.media.MediaPlayer
import android.os.Build
import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.example.hushtape.recording.session.RecordingRuntime
import com.example.hushtape.recording.storage.SavedRecording

/** 播放器向详情页发布的快照，时间位置以毫秒计，倍速以正常播放速度为基准。 */
internal data class PlaybackState(
    val positionMillis: Long = 0L,
    val durationMillis: Long = 0L,
    val speed: Float = 1f,
    val ready: Boolean = false,
    val playing: Boolean = false,
    val failed: Boolean = false,
)

// 倍速菜单与播放器共用的可选倍率。
internal val playbackSpeeds = listOf(0.75f, 1f, 1.25f, 1.5f, 2f)

/** 将恢复位置和用户跳转限制在当前文件时长内。 */
internal fun boundedPlaybackPosition(position: Long, duration: Long): Long =
    position.coerceIn(0, duration.coerceAtLeast(0))

/** 前跳先按剩余时长裁剪增量再相加，避免接近 Long 上限时溢出。后退最多回到起点。 */
internal fun skippedPlaybackPosition(position: Long, duration: Long, forward: Boolean): Long {
    val current = boundedPlaybackPosition(position, duration)
    return if (forward) current + minOf(
        15_000L,
        duration.coerceAtLeast(0) - current
    ) else (current - 15_000).coerceAtLeast(0)
}

/** 单条录音的播放器。详情页管理实例生命周期，音频、字幕和标记共享同一播放头。 */
internal class RecordingPlayback(
    private val loadPosition: (String) -> Long = { 0L },
    private val savePosition: (String, Long) -> Unit = { _, _ -> },
) {
    var state by mutableStateOf(PlaybackState())
        private set
    private var player: MediaPlayer? = null
    private var recordingId: String? = null
    private var lastSavedPosition = -1L
    private var seeking = false
    private var queuedSeek: Long? = null

    /** 切换音频源时绑定新的媒体实例，恢复位置以当前录音为准。 */
    fun open(recording: SavedRecording) {
        close()
        recordingId = recording.id
        lastSavedPosition = -1L
        state = PlaybackState(
            positionMillis = boundedPlaybackPosition(loadPosition(recording.id), recording.durationMillis),
            durationMillis = recording.durationMillis
        )
        val audio = MediaPlayer()
        player = audio
        try {
            audio.setAudioAttributes(
                AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build()
            )
            audio.setDataSource(recording.file.absolutePath)
            // 准备和定位是异步回调。切换录音后旧播放器的回调可能迟到，比较实例只接受当前播放器的结果。
            audio.setOnPreparedListener {
                if (player === it) {
                    state = state.copy(ready = true, durationMillis = it.duration.toLong())
                    if (state.positionMillis > 0) seek(state.positionMillis)
                }
            }
            audio.setOnCompletionListener {
                if (player === it) {
                    state = state.copy(playing = false, positionMillis = state.durationMillis)
                    persist()
                }
            }
            // 一次回调只启动最新待定位点。没有新请求时才刷新系统位置，避免快速拖动时回滚到中间点。
            audio.setOnSeekCompleteListener {
                if (player === it) {
                    seeking = false
                    val queued = queuedSeek
                    queuedSeek = null
                    if (queued == null) refresh() else seek(queued)
                }
            }
            audio.setOnErrorListener { source, _, _ ->
                if (player === source) fail()
                true
            }
            audio.prepareAsync()
        } catch (error: Exception) {
            fail(error)
        }
    }

    /** 根据播放器当前状态处理播放或暂停请求。 */
    fun toggle() {
        if (!RecordingRuntime.state.value.phase.allowsAudioProcessing) return
        val audio = player ?: return
        if (!state.ready) return
        if (state.playing) {
            pause()
            return
        }
        if (state.positionMillis >= state.durationMillis) seek(0)
        try {
            audio.playbackParams = audio.playbackParams.setSpeed(state.speed).setPitch(1f)
            audio.start()
            state = state.copy(playing = true)
        } catch (error: IllegalArgumentException) {
            fail(error)
        } catch (error: IllegalStateException) {
            fail(error)
        }
    }

    fun pause() {
        val audio = player ?: return
        if (!state.playing) return
        try {
            audio.pause()
            state = state.copy(playing = false)
            // 暂停后读取设备实际停止位置再持久化，避免恢复到上一次轮询的旧时间。
            refresh()
            persist()
        } catch (error: IllegalStateException) {
            fail(error)
        }
    }

    /** 接收波形、字幕和书签的绝对时间定位，目标单位为毫秒。 */
    fun seek(positionMillis: Long) {
        val audio = player ?: return
        if (!state.ready) return
        val target = boundedPlaybackPosition(positionMillis, state.durationMillis)
        state = state.copy(positionMillis = target)
        // 先发布并保存用户目标位置，随后再让解码器异步定位，界面进度条能及时反馈。
        persist()
        // MediaPlayer 异步跳转。快速拖动时只保留最后一个待跳位置，避免过期目标排队。
        if (seeking) {
            queuedSeek = target
            return
        }
        try {
            seeking = true
            if (Build.VERSION.SDK_INT >= 26) {
                audio.seekTo(target, MediaPlayer.SEEK_CLOSEST)
            } else {
                audio.seekTo(target.toInt())
            }
        } catch (error: IllegalStateException) {
            fail(error)
        }
    }

    /** 同步底层播放器位置，供详情页的可见期间轮询使用。 */
    fun refresh() {
        val audio = player ?: return
        if (!state.ready || seeking) return
        try {
            state = state.copy(
                positionMillis = boundedPlaybackPosition(
                    audio.currentPosition.toLong(),
                    state.durationMillis
                )
            )
            // 连续播放时每偏移 5 秒再持久化一次，避免跟随刷新频率不断写偏好。暂停、跳转、结束另有保存入口。
            if (kotlin.math.abs(state.positionMillis - lastSavedPosition) >= 5_000) persist()
        } catch (error: IllegalStateException) {
            fail(error)
        }
    }

    fun skip(forward: Boolean) {
        refresh()
        seek(skippedPlaybackPosition(state.positionMillis, state.durationMillis, forward))
    }

    /** 设置回放速度，更新后的状态也用于倍速菜单勾选。 */
    fun setSpeed(speed: Float) {
        val audio = player ?: return
        if (!state.ready || speed !in playbackSpeeds) return
        try {
            // Android 在暂停时设置 PlaybackParams 可能自动播放，留到下次播放再应用。
            if (state.playing) audio.playbackParams = audio.playbackParams.setSpeed(speed).setPitch(1f)
            state = state.copy(speed = speed)
        } catch (error: IllegalArgumentException) {
            Log.w("RecordingPlayback", "Playback speed unsupported", error)
        } catch (error: IllegalStateException) {
            fail(error)
        }
    }

    /** 保存当前录音的播放位置，供下次打开详情时恢复。 */
    private fun persist() {
        val id = recordingId ?: return
        if (!state.ready) return
        savePosition(id, boundedPlaybackPosition(state.positionMillis, state.durationMillis))
        lastSavedPosition = state.positionMillis
    }

    /** 释放媒体实例并结束本次绑定，页签切换不触发此操作。 */
    fun close() {
        val audio = player
        if (state.ready && !seeking && audio != null) {
            runCatching { audio.currentPosition.toLong() }.getOrNull()?.let {
                state =
                    state.copy(positionMillis = boundedPlaybackPosition(it, state.durationMillis))
            }
        }
        persist()
        recordingId = null
        player = null
        seeking = false
        queuedSeek = null
        state = PlaybackState()
        audio?.release()
    }

    private fun fail(error: Exception? = null) {
        Log.w("RecordingPlayback", "Cannot play recording", error)
        val duration = state.durationMillis
        close()
        state = PlaybackState(durationMillis = duration, failed = true)
    }
}
