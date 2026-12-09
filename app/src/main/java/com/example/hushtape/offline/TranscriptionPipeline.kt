package com.example.hushtape.offline

import android.content.Context
import com.example.hushtape.recording.RecordingRuntime
import com.example.hushtape.recording.RecordingPhase
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.IOException
import java.io.File

/** Entry point for the queue. Only a completed run replaces the previous transcript. */
internal object TranscriptionStage { val speakers = kotlinx.coroutines.flow.MutableStateFlow(false) }

internal class TranscriptionPipeline(context: Context) {
    private val app = context.applicationContext
    private val models = OfflineModels(app)

    suspend fun run(recordingId: String, cache: File? = null, onProgress: suspend (Long) -> Unit = {}): TranscriptTimeline = serialized.withLock {
        try {
            TranscriptionStage.speakers.value = false
            val selection = models.selected()
            val preferences = models.transcriptionOptions(selection)
            withContext(Dispatchers.IO) { process(recordingId, cache, selection, preferences, onProgress) }
        } finally { TranscriptionStage.speakers.value = false }
    }

    private suspend fun process(recordingId: String, cache: File?, selection: AsrModel,
        preferences: TranscriptionOptions, onProgress: suspend (Long) -> Unit): TranscriptTimeline {
        val recording = RecordingRuntime.state.value.recordings.firstOrNull { it.id == recordingId }
            ?: throw IOException("Recording no longer exists")
        if (!models.supported) throw IOException("Offline models are unavailable in this build")
        val profile = cache?.let { TranscriptionCheckpoint(it).profile(selection) { preferences } }
            ?: TranscriptionCheckpoint.Profile(selection, preferences)
        val options = profile.options
        val installed = models.transcriptionModel(profile.selected)
        val checkpoint = cache?.let { TranscriptionCheckpoint(File(it, profile.selected.cacheName + options.cacheKey + "-text-v3")) }
        val vadModel = if (options.vad) models.voiceActivityModel() else null
        val diagnostics = TranscriptionDiagnostics(app)
        val builder = TimelineBuilder()
        OfflineInference.withSession { session ->
            decodeModelWindows(recording.file, recording.durationMillis) { window ->
                currentCoroutineContext().ensureActive()
                ensureRecordingAllowsInference()
                val result = checkpoint?.read(window) ?: run {
                    val hasSignal = window.samples.any { it != 0f }
                    val voice = if (vadModel != null && hasSignal) diagnostics.measure("vad") { OfflineInference.voiceActivity(vadModel, window.samples, session) } else null
                    val block = if (hasSignal && (voice == null || voice.isNotEmpty())) {
                        val ranges = voice?.let { paddedVoiceRanges(it, window.samples.size) }
                            ?: listOf(VoiceRange(0, window.samples.size))
                        val recognized = ranges.flatMap { range ->
                            currentCoroutineContext().ensureActive()
                            diagnostics.measure("transcribe samples=${range.end - range.start}") {
                                restoreSpeechTimes(OfflineInference.transcribe(installed,
                                    window.samples.copyOfRange(range.start, range.end),
                                    language = options.language, session = session), range)
                            }
                        }
                        val speech = if (voice == null) recognized else keepSpeechSegments(recognized, voice)
                        currentCoroutineContext().ensureActive()
                        val diarization = DiarizedWindow(emptyList(), emptyMap())
                        WindowResult(speech, diarization)
                    } else WindowResult(emptyList(), DiarizedWindow(emptyList(), emptyMap()))
                    currentCoroutineContext().ensureActive()
                    checkpoint?.write(window, block)
                    block
                }
                builder.append(window, result.speech, result.diarization)
                onProgress(window.coreEnd * 1_000 / MODEL_SAMPLE_RATE)
            }
        }
        val timeline = builder.build()
        currentCoroutineContext().ensureActive()
        // Keep previous subtitles visible until a replacement (including optional speaker labels) is complete.
        val replacing = recording.timelineFile.isFile || recording.transcriptFile.isFile
        if (!options.speakers || !replacing) {
            if (!RecordingRuntime.publishTranscript(app, recordingId, timeline)) throw IOException("Could not publish transcript")
        }
        if (!options.speakers) return timeline
        TranscriptionStage.speakers.value = true
        val (segmentation, embedding) = models.speakerModels()
        val speakerBuilder = TimelineBuilder()
        val speakerCache = cache?.let { TranscriptionCheckpoint(File(it, profile.selected.cacheName + options.cacheKey + "-speakers")) }
        OfflineInference.withSession { session ->
            decodeModelWindows(recording.file, recording.durationMillis) { window ->
                currentCoroutineContext().ensureActive()
                ensureRecordingAllowsInference()
                val text = checkpoint?.read(window)?.speech ?: timeline.captions.mapNotNull { caption ->
                    val offset = window.start * 1000 / MODEL_SAMPLE_RATE
                    if (caption.startMillis >= offset && caption.startMillis < offset + window.samples.size * 1000L / MODEL_SAMPLE_RATE)
                        SpeechSegment(caption.startMillis - offset, caption.endMillis - offset, caption.text) else null
                }
                val result = speakerCache?.read(window) ?: WindowResult(text,
                    if (text.isEmpty()) DiarizedWindow(emptyList(), emptyMap()) else diagnostics.measure("speakers") {
                        OfflineInference.diarizeWindow(segmentation, embedding, window.samples, session)
                    }).also { speakerCache?.write(window, it) }
                speakerBuilder.append(window, result.speech, result.diarization)
            }
        }
        val enriched = speakerBuilder.build()
        currentCoroutineContext().ensureActive()
        if (!RecordingRuntime.publishTranscript(app, recordingId, enriched)) throw IOException("Could not publish speakers")
        return enriched
    }

    private fun ensureRecordingAllowsInference() {
        val phase = RecordingRuntime.state.value.phase
        if (phase != RecordingPhase.IDLE && phase != RecordingPhase.PAUSED) {
            throw CancellationException("Recording is active")
        }
    }

    private companion object { val serialized = Mutex() }
}
