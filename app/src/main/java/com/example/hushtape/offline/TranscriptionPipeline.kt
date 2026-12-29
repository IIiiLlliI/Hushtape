// 完整录音的离线转写流水线。先解码并按窗口识别文字，按设置执行第二遍说话人识别，发布统一时间轴。
// 检查点固定模型版本与选项，使暂停恢复继续使用同一套语义和原始时间坐标。

package com.example.hushtape.offline

import android.content.Context
import com.example.hushtape.offline.models.TranscriptionOptions
import com.example.hushtape.offline.pipeline.DiarizedWindow
import com.example.hushtape.offline.pipeline.MODEL_SAMPLE_RATE
import com.example.hushtape.offline.pipeline.PcmWindow
import com.example.hushtape.offline.pipeline.SpeechSegment
import com.example.hushtape.offline.pipeline.TimelineBuilder
import com.example.hushtape.offline.pipeline.TranscriptTimeline
import com.example.hushtape.offline.pipeline.TranscriptionCheckpoint
import com.example.hushtape.offline.pipeline.TranscriptionDiagnostics
import com.example.hushtape.offline.pipeline.VoiceRange
import com.example.hushtape.offline.pipeline.WindowResult
import com.example.hushtape.offline.pipeline.decodeModelWindows
import com.example.hushtape.offline.pipeline.keepSpeechSegments
import com.example.hushtape.offline.pipeline.paddedVoiceRanges
import com.example.hushtape.offline.pipeline.restoreSpeechTimes
import com.example.hushtape.recording.session.RecordingRuntime
import com.example.hushtape.recording.storage.SavedRecording
import java.io.File
import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** 说话人处理阶段标识，供界面区分文字识别与后续分段。 */
internal object TranscriptionStage {
    val speakers = kotlinx.coroutines.flow.MutableStateFlow(false)
}

/** 单条录音的转写执行器。队列提供任务目录与进度回调，RecordingRuntime 负责提交最终文档。 */
internal class TranscriptionPipeline(context: Context) {
    private val app = context.applicationContext
    private val models = OfflineModels(app)

    private val diagnostics = TranscriptionDiagnostics(app)

    suspend fun run(
        recordingId: String,
        cache: File,
        onProgress: suspend (Long) -> Unit = {}
    ): TranscriptTimeline = serialized.withLock {
        try {
            withContext(Dispatchers.IO) { process(recordingId, cache, onProgress) }
        } finally {
            TranscriptionStage.speakers.value = false
        }
    }

    private suspend fun process(
        id: String, cache: File, onProgress: suspend (Long) -> Unit
    ): TranscriptTimeline {
        val recording = RecordingRuntime.state.value.recordings.firstOrNull { it.id == id }
            ?: throw IOException("Recording no longer exists")
        if (!models.supported) throw IOException("Offline models are unavailable in this build")

        // 每个任务首次执行时固定模型与选项。后续偏好变更不影响已提交的窗口。
        val profile = TranscriptionCheckpoint(cache).profile(models.selected(), models::transcriptionOptions)
        val options = profile.options
        val prefix = profile.selected.cacheName + options.cacheKey
        val textCache = TranscriptionCheckpoint(File(cache, "$prefix-text-v3"))
        val installed = models.transcriptionModel(profile.selected)
        val vad = if (options.vad) models.voiceActivityModel() else null
        val text = decode(recording, textCache, onProgress) { window, session ->
            val speech = recognize(window.samples, installed, options, vad, session)
            WindowResult(speech, noSpeakers)
        }

        // 首次转写可以先读文字。重转写时等姓名标签就绪后再一次替换旧版。
        if (!options.speakers) return publish(id, text)
        if (!recording.timelineFile.isFile && !recording.transcriptFile.isFile) publish(id, text)

        TranscriptionStage.speakers.value = true
        val (segmentation, embedding) = models.speakerModels()
        val speakerCache = TranscriptionCheckpoint(File(cache, "$prefix-speakers"))
        val enriched = decode(recording, speakerCache) { window, session ->
            val speech = textCache.read(window)?.speech ?: text.speechIn(window)
            val speakers = if (speech.isEmpty()) noSpeakers else diagnostics.measure("speakers") {
                OfflineInference.diarizeWindow(segmentation, embedding, window.samples, session)
            }
            WindowResult(speech, speakers)
        }
        return publish(id, enriched)
    }

    /** 每一遍独占一个原生会话。命中缓存的窗口仍参与时间轴拼接和进度统计。 */
    private suspend fun decode(
        recording: SavedRecording,
        checkpoint: TranscriptionCheckpoint,
        onProgress: (suspend (Long) -> Unit)? = null,
        infer: suspend (PcmWindow, Long) -> WindowResult
    ): TranscriptTimeline {
        val timeline = TimelineBuilder()
        OfflineInference.withSession { session ->
            decodeModelWindows(recording.file, recording.durationMillis) { window ->
                currentCoroutineContext().ensureActive()
                if (!RecordingRuntime.state.value.phase.allowsAudioProcessing) {
                    throw CancellationException("Recording is active")
                }
                val result = checkpoint.read(window) ?: infer(window, session).also {
                    currentCoroutineContext().ensureActive()
                    checkpoint.write(window, it)
                }
                timeline.append(window, result.speech, result.diarization)
                onProgress?.invoke(window.coreEnd * 1_000 / MODEL_SAMPLE_RATE)
            }
        }
        return timeline.build()
    }

    private suspend fun recognize(
        samples: FloatArray, model: InstalledAsrModel, options: TranscriptionOptions,
        vad: File?, session: Long
    ): List<SpeechSegment> {
        if (samples.all { it == 0f }) return emptyList()
        val voice = vad?.let {
            diagnostics.measure("vad") { OfflineInference.voiceActivity(it, samples, session) }
        }
        val ranges = voice?.let { paddedVoiceRanges(it, samples.size) } ?: listOf(VoiceRange(0, samples.size))
        val speech = ranges.flatMap { range ->
            currentCoroutineContext().ensureActive()
            val pcm = if (range.start == 0 && range.end == samples.size) samples
                else samples.copyOfRange(range.start, range.end)
            diagnostics.measure("transcribe samples=${pcm.size}") {
                restoreSpeechTimes(OfflineInference.transcribe(model, pcm, options.language, session), range)
            }
        }
        return if (voice == null) speech else keepSpeechSegments(speech, voice)
    }

    /** 文字检查点被清理或损坏时，从全局字幕还原本窗口的局部毫秒。 */
    private fun TranscriptTimeline.speechIn(window: PcmWindow): List<SpeechSegment> {
        val offset = window.start * 1_000 / MODEL_SAMPLE_RATE
        val end = offset + window.samples.size * 1_000L / MODEL_SAMPLE_RATE
        return captions.mapNotNull { caption ->
            if (caption.startMillis !in offset until end) null
            else SpeechSegment(caption.startMillis - offset, caption.endMillis - offset, caption.text)
        }
    }

    private suspend fun publish(id: String, timeline: TranscriptTimeline): TranscriptTimeline {
        currentCoroutineContext().ensureActive()
        if (!RecordingRuntime.publishTranscript(app, id, timeline)) throw IOException("Could not publish transcript")
        return timeline
    }

    private companion object {
        val serialized = Mutex()
        val noSpeakers = DiarizedWindow(emptyList(), emptyMap())
    }
}
