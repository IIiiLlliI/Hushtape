package com.example.hushtape.recording

import android.media.AudioAttributes
import android.media.MediaPlayer
import android.os.Build
import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

internal data class PlaybackState(
    val positionMillis: Long = 0L,
    val durationMillis: Long = 0L,
    val speed: Float = 1f,
    val ready: Boolean = false,
    val playing: Boolean = false,
    val failed: Boolean = false,
)

/** Activity-owned player so switching pager pages does not reopen the recording. */
internal val playbackSpeeds = listOf(0.75f, 1f, 1.25f, 1.5f, 2f)
internal fun boundedPlaybackPosition(position: Long, duration: Long): Long = position.coerceIn(0, duration.coerceAtLeast(0))
internal fun skippedPlaybackPosition(position: Long, duration: Long, forward: Boolean): Long {
    val current = boundedPlaybackPosition(position, duration)
    return if (forward) current + minOf(15_000L, duration.coerceAtLeast(0) - current) else (current - 15_000).coerceAtLeast(0)
}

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

    fun restoredPosition(recording: SavedRecording): Long = boundedPlaybackPosition(loadPosition(recording.id), recording.durationMillis)

    fun open(recording: SavedRecording) {
        close()
        recordingId = recording.id
        lastSavedPosition = -1L
        state = PlaybackState(positionMillis = restoredPosition(recording), durationMillis = recording.durationMillis)
        val audio = MediaPlayer()
        player = audio
        try {
            audio.setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA)
                .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build())
            audio.setDataSource(recording.file.absolutePath)
            audio.setOnPreparedListener {
                if (player === it) {
                    state = state.copy(ready = true, durationMillis = it.duration.toLong())
                    val position = boundedPlaybackPosition(loadPosition(recording.id), state.durationMillis)
                    if (position > 0) seek(position)
                }
            }
            audio.setOnCompletionListener {
                if (player === it) {
                    state = state.copy(playing = false, positionMillis = state.durationMillis)
                    persist()
                }
            }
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

    fun toggle() {
        if (RecordingRuntime.state.value.phase != RecordingPhase.IDLE && RecordingRuntime.state.value.phase != RecordingPhase.PAUSED) return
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
            refresh()
            persist()
        } catch (error: IllegalStateException) {
            fail(error)
        }
    }

    fun seek(positionMillis: Long) {
        val audio = player ?: return
        if (!state.ready) return
        val target = boundedPlaybackPosition(positionMillis, state.durationMillis)
        state = state.copy(positionMillis = target)
        persist()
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

    fun refresh() {
        val audio = player ?: return
        if (!state.ready || seeking) return
        try {
            state = state.copy(positionMillis = boundedPlaybackPosition(audio.currentPosition.toLong(), state.durationMillis))
            if (kotlin.math.abs(state.positionMillis - lastSavedPosition) >= 5_000) persist()
        } catch (error: IllegalStateException) {
            fail(error)
        }
    }

    fun skip(forward: Boolean) {
        if (!seeking) refresh()
        seek(skippedPlaybackPosition(state.positionMillis, state.durationMillis, forward))
    }

    fun setSpeed(speed: Float) {
        val audio = player ?: return
        if (!state.ready || speed !in playbackSpeeds) return
        val playing = state.playing
        if (!playing) {
            // Setting PlaybackParams starts a prepared player; defer it until explicit play.
            state = state.copy(speed = speed)
            return
        }
        try {
            audio.playbackParams = audio.playbackParams.setSpeed(speed).setPitch(1f)
            state = state.copy(speed = speed)
        } catch (error: IllegalArgumentException) {
            Log.w("RecordingPlayback", "Playback speed unsupported", error)
        } catch (error: IllegalStateException) { fail(error) }
    }

    private fun persist() {
        val id = recordingId ?: return
        if (!state.ready) return
        savePosition(id, boundedPlaybackPosition(state.positionMillis, state.durationMillis))
        lastSavedPosition = state.positionMillis
    }

    fun close() {
        val audio = player
        if (state.ready && !seeking && audio != null) {
            runCatching { audio.currentPosition.toLong() }.getOrNull()?.let {
                state = state.copy(positionMillis = boundedPlaybackPosition(it, state.durationMillis))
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
