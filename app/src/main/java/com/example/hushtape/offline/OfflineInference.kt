package com.example.hushtape.offline

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.job
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.util.function.BooleanSupplier

internal data class SpeechSegment(val startMillis: Long, val endMillis: Long, val text: String)
internal data class SpeakerSegment(val startMillis: Long, val endMillis: Long, val speaker: Int)
internal data class DiarizedWindow(val segments: List<SpeakerSegment>, val voices: Map<Int, FloatArray>)

/** The caller supplies normalized 16 kHz mono PCM. Long-recording segmentation belongs to the pipeline. */
internal object OfflineInference {
    private val engine = Mutex()
    val available: Boolean by lazy {
        try {
            System.loadLibrary("hushtape_offline")
            true
        } catch (_: LinkageError) {
            false
        }
    }

    suspend fun voiceActivity(model: File, pcm: FloatArray, session: Long): List<VoiceRange> = withContext(Dispatchers.Default) {
        engine.withLock {
            voiceActivityNative(model.absolutePath, pcm, session).decodeToString().lineSequence()
                .filter(String::isNotBlank).mapNotNull { line ->
                    val fields = line.split('\t')
                    val start = fields[0].toInt().coerceIn(0, pcm.size)
                    val end = fields[1].toInt().coerceIn(start, pcm.size)
                    if (end > start) VoiceRange(start, end) else null
                }.toList()
        }
    }

    suspend fun <T> withSession(block: suspend (Long) -> T): T {
        System.loadLibrary("hushtape_offline")
        val session = createSessionNative()
        if (session == 0L) throw IOException("Cannot create inference session")
        try {
            return block(session)
        } finally {
            destroySessionNative(session)
        }
    }

    suspend fun transcribe(model: InstalledAsrModel, pcm: FloatArray, language: TranscriptionLanguage, session: Long): List<SpeechSegment> {
        val files = model.files
        val languageCode = if (language in model.model.languageOptions) language.code else TranscriptionLanguage.Auto.code
        if (model.model.engine == AsrEngine.Whisper) return transcribe(files.single(), pcm, languageCode, session)
        return withContext(Dispatchers.Default) {
            val job = currentCoroutineContext().job
            engine.withLock {
                val zipformer = model.model.engine == AsrEngine.Zipformer
                val bytes = try {
                    sherpaNative(model.model.engine.nativeId, files[0].absolutePath,
                        files[if (zipformer) 3 else 1].absolutePath,
                        if (zipformer) files[1].absolutePath else "",
                        if (zipformer) files[2].absolutePath else "",
                        languageCode, pcm, 2, BooleanSupplier { !job.isActive }, session)
                } catch (error: IOException) {
                    job.ensureActive()
                    throw error
                }
                job.ensureActive()
                parseSpeechSegments(bytes)
            }
        }
    }

    suspend fun transcribe(model: File, pcm: FloatArray, language: String = "zh", session: Long = 0): List<SpeechSegment> = withContext(Dispatchers.Default) {
        engine.withLock {
            System.loadLibrary("hushtape_offline")
            val running = currentCoroutineContext().job
            val bytes = try {
                transcribeNative(model.absolutePath, pcm, THREADS, language, BooleanSupplier { !running.isActive }, session)
            } catch (error: IOException) {
                running.ensureActive()
                throw error
            }
            running.ensureActive()
            parseSpeechSegments(bytes)
        }
    }

    private fun parseSpeechSegments(bytes: ByteArray) = bytes.decodeToString().lineSequence()
        .filter(String::isNotBlank).map { row ->
            val columns = row.split('\t', limit = 3)
            SpeechSegment(columns[0].toLong(), columns[1].toLong(), columns[2].trim())
        }.toList()

    suspend fun diarize(segmentation: File, embedding: File, pcm: FloatArray): List<SpeakerSegment> = withContext(Dispatchers.Default) {
        engine.withLock {
            System.loadLibrary("hushtape_offline")
            diarizeNative(segmentation.absolutePath, embedding.absolutePath, pcm, THREADS, -1)
                .decodeToString().lineSequence().filter(String::isNotBlank).map { row ->
                    val columns = row.split('\t')
                    SpeakerSegment(columns[0].toLong(), columns[1].toLong(), columns[2].toInt())
                }.toList()
        }
    }

    suspend fun diarizeWindow(segmentation: File, embedding: File, pcm: FloatArray, session: Long = 0): DiarizedWindow = withContext(Dispatchers.Default) {
        engine.withLock {
            System.loadLibrary("hushtape_offline")
            // A single Pyannote model window avoids Sherpa's crashing multi-window clustering path.
            val timeline = TimelineBuilder()
            val windows = PcmWindows(8 * MODEL_SAMPLE_RATE, MODEL_SAMPLE_RATE) { window ->
                currentCoroutineContext().ensureActive()
                if (window.samples.all { it == 0f }) {
                    timeline.append(window, emptyList(), DiarizedWindow(emptyList(), emptyMap()))
                    return@PcmWindows
                }
                val segments = mutableListOf<SpeakerSegment>()
                val voices = mutableMapOf<Int, FloatArray>()
                diarizeWindowNative(segmentation.absolutePath, embedding.absolutePath, window.samples, THREADS, session)
                .decodeToString().lineSequence().filter(String::isNotBlank).forEach { row ->
                    val values = row.split('\t')
                    if (values[0] == "voice") {
                        voices[values[1].toInt()] = FloatArray(values.size - 2) { values[it + 2].toFloat() }
                    } else {
                        segments += SpeakerSegment(values[0].toLong(), values[1].toLong(), values[2].toInt())
                    }
                }
                timeline.append(window, emptyList(), DiarizedWindow(segments, voices))
            }
            for (sample in pcm) windows.push(sample)
            windows.finish()
            DiarizedWindow(timeline.build().speakers, timeline.voiceProfiles())
        }
    }

    private external fun sherpaNative(kind: String, model: String, tokens: String, decoder: String, joiner: String,
        language: String, pcm: FloatArray, threads: Int, cancelled: BooleanSupplier, session: Long): ByteArray
    private external fun transcribeNative(model: String, audio: FloatArray, threads: Int, language: String,
        cancelled: BooleanSupplier, session: Long): ByteArray
    private external fun diarizeNative(segmentation: String, embedding: String, audio: FloatArray, threads: Int, speakers: Int): ByteArray
    private external fun diarizeWindowNative(segmentation: String, embedding: String, audio: FloatArray, threads: Int, session: Long): ByteArray
    private external fun createSessionNative(): Long
    private external fun destroySessionNative(session: Long)
    private external fun voiceActivityNative(model: String, pcm: FloatArray, session: Long): ByteArray
    private const val THREADS = 4
}
