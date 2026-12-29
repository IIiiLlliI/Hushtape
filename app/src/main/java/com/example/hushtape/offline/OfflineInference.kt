// Kotlin 与原生推理的连接层。统一把浮点 PCM 和模型文件交给具体后端，再把 JNI 输出解成字幕、语音区间或说话人数据。
// 会话让模型在多个音频窗口之间复用；互斥和取消检查用于管理 native 资源及协程生命周期。

package com.example.hushtape.offline

import com.example.hushtape.offline.models.AsrEngine
import com.example.hushtape.offline.models.TranscriptionLanguage
import com.example.hushtape.offline.pipeline.DiarizedWindow
import com.example.hushtape.offline.pipeline.MODEL_SAMPLE_RATE
import com.example.hushtape.offline.pipeline.PcmWindows
import com.example.hushtape.offline.pipeline.SpeakerSegment
import com.example.hushtape.offline.pipeline.SpeechSegment
import com.example.hushtape.offline.pipeline.TimelineBuilder
import com.example.hushtape.offline.pipeline.VoiceRange
import java.io.File
import java.io.IOException
import java.util.function.BooleanSupplier
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.job
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** JNI 调用边界。输入为模型采样率下的单声道样本，输出转换为 Kotlin 的窗口结果。输入为归一化的 16 kHz 单声道 PCM。 */
internal object OfflineInference {
    // 不同后端共享互斥锁，保证同一进程中的原生识别、检测和说话人调用串行进入模型。
    private val engine = Mutex()
    val available: Boolean by lazy {
        try {
            System.loadLibrary("hushtape_offline")
            true
        } catch (_: LinkageError) {
            false
        }
    }

    /** 解析语音活动检测区间，供识别前的音频裁剪使用。 */
    suspend fun voiceActivity(model: File, pcm: FloatArray, session: Long): List<VoiceRange> =
        withContext(Dispatchers.Default) {
            engine.withLock {
                voiceActivityNative(model.absolutePath, pcm, session).decodeToString()
                    .lineSequence()
                    .filter(String::isNotBlank).mapNotNull { line ->
                        val fields = line.split('\t')
                        // Silero 在这里返回样本索引。末尾可能经过补零，读回的区间裁到真实输入长度以内。
                        val start = fields[0].toInt().coerceIn(0, pcm.size)
                        val end = fields[1].toInt().coerceIn(start, pcm.size)
                        if (end > start) VoiceRange(start, end) else null
                    }.toList()
            }
        }

    /**
     * 原生会话仅在当前任务块内有效，正常完成和取消均需释放模型资源。
     * JNI 返回的 Long 是原生句柄。跨窗口复用权重；无论正常返回、取消还是异常，finally 都释放它。
     */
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

    /** 根据已安装模型的后端选择推理入口，并将协程取消状态传递给原生端。 */
    suspend fun transcribe(
        model: InstalledAsrModel,
        pcm: FloatArray,
        language: TranscriptionLanguage,
        session: Long
    ): List<SpeechSegment> {
        val files = model.files
        val languageCode =
            if (language in model.model.languageOptions) language.code else TranscriptionLanguage.Auto.code
        if (model.model.engine == AsrEngine.Whisper) return transcribe(
            files.single(),
            pcm,
            languageCode,
            session
        )
        return withContext(Dispatchers.Default) {
            val job = currentCoroutineContext().job
            engine.withLock {
                val zipformer = model.model.engine == AsrEngine.Zipformer
                // 模型文件顺序由 AsrModel 定义。流式 Zipformer 需要 encoder、decoder、joiner 和词表，其余当前 ONNX 模型只需主文件和词表。
                val bytes = try {
                    sherpaNative(
                        model.model.engine.nativeId, files[0].absolutePath,
                        files[if (zipformer) 3 else 1].absolutePath,
                        if (zipformer) files[1].absolutePath else "",
                        if (zipformer) files[2].absolutePath else "",
                        languageCode, pcm, 2, BooleanSupplier { !job.isActive }, session
                    )
                    // 引擎检测到取消时也会用 I/O 错误返回；先检查协程状态，避免把正常取消记录为任务失败。
                } catch (error: IOException) {
                    job.ensureActive()
                    throw error
                }
                job.ensureActive()
                parseSpeechSegments(bytes)
            }
        }
    }

    suspend fun transcribe(
        model: File,
        pcm: FloatArray,
        language: String = "zh",
        session: Long = 0
    ): List<SpeechSegment> = withContext(Dispatchers.Default) {
        // Whisper 入口与其他后端共用互斥锁，模型调用期间通过协程 Job 向原生层传递取消信号。
        engine.withLock {
            System.loadLibrary("hushtape_offline")
            val running = currentCoroutineContext().job
            val bytes = try {
                transcribeNative(
                    model.absolutePath,
                    pcm,
                    THREADS,
                    language,
                    BooleanSupplier { !running.isActive },
                    session
                )
            } catch (error: IOException) {
                // 原生取消也可能表现为 IOException，优先恢复协程取消语义，避免把抢占记录成识别失败。
                running.ensureActive()
                throw error
            }
            running.ensureActive()
            parseSpeechSegments(bytes)
        }
    }

    /**
     * 解析原生识别结果的时间字段和文本，保留窗口局部时间。
     * JNI 输出每行是起止毫秒加正文。split 限制为三列，以前两个制表符为字段分隔。
     */
    private fun parseSpeechSegments(bytes: ByteArray) = bytes.decodeToString().lineSequence()
        .filter(String::isNotBlank).map { row ->
            val columns = row.split('\t', limit = 3)
            SpeechSegment(columns[0].toLong(), columns[1].toLong(), columns[2].trim())
        }.toList()

    suspend fun diarize(
        segmentation: File,
        embedding: File,
        pcm: FloatArray
    ): List<SpeakerSegment> = withContext(Dispatchers.Default) {
        engine.withLock {
            System.loadLibrary("hushtape_offline")
            diarizeNative(segmentation.absolutePath, embedding.absolutePath, pcm, THREADS, -1)
                .decodeToString().lineSequence().filter(String::isNotBlank).map { row ->
                    val columns = row.split('\t')
                    SpeakerSegment(columns[0].toLong(), columns[1].toLong(), columns[2].toInt())
                }.toList()
        }
    }

    /** 读取窗口说话人片段及声纹数据，局部编号由时间轴合并阶段重新映射。 */
    suspend fun diarizeWindow(
        segmentation: File,
        embedding: File,
        pcm: FloatArray,
        session: Long = 0
    ): DiarizedWindow = withContext(Dispatchers.Default) {
        engine.withLock {
            System.loadLibrary("hushtape_offline")
            // 限制为单个 Pyannote 窗口，避开 Sherpa 多窗口聚类的崩溃路径。
            val timeline = TimelineBuilder()
            // 说话人识别再切成 8 秒核心、前后各 1 秒上下文，传给 Pyannote 的每个窗口最多 10 秒。
            val windows = PcmWindows(8 * MODEL_SAMPLE_RATE, MODEL_SAMPLE_RATE) { window ->
                currentCoroutineContext().ensureActive()
                if (window.samples.all { it == 0f }) {
                    timeline.append(window, emptyList(), DiarizedWindow(emptyList(), emptyMap()))
                    return@PcmWindows
                }
                val segments = mutableListOf<SpeakerSegment>()
                val voices = mutableMapOf<Int, FloatArray>()
                diarizeWindowNative(
                    segmentation.absolutePath,
                    embedding.absolutePath,
                    window.samples,
                    THREADS,
                    session
                )
                    .decodeToString().lineSequence().filter(String::isNotBlank).forEach { row ->
                        val values = row.split('\t')
                        if (values[0] == "voice") {
                            voices[values[1].toInt()] =
                                FloatArray(values.size - 2) { values[it + 2].toFloat() }
                        } else {
                            segments += SpeakerSegment(
                                values[0].toLong(),
                                values[1].toLong(),
                                values[2].toInt()
                            )
                        }
                    }
                timeline.append(window, emptyList(), DiarizedWindow(segments, voices))
            }
            for (sample in pcm) windows.push(sample)
            windows.finish()
            DiarizedWindow(timeline.build().speakers, timeline.voiceProfiles())
        }
    }

    // 以下声明与 offline_engine.cpp 的 JNI 参数顺序和返回格式配套。
    private external fun sherpaNative(
        kind: String, model: String, tokens: String, decoder: String, joiner: String,
        language: String, pcm: FloatArray, threads: Int, cancelled: BooleanSupplier, session: Long
    ): ByteArray

    private external fun transcribeNative(
        model: String, audio: FloatArray, threads: Int, language: String,
        cancelled: BooleanSupplier, session: Long
    ): ByteArray

    private external fun diarizeNative(
        segmentation: String,
        embedding: String,
        audio: FloatArray,
        threads: Int,
        speakers: Int
    ): ByteArray

    private external fun diarizeWindowNative(
        segmentation: String,
        embedding: String,
        audio: FloatArray,
        threads: Int,
        session: Long
    ): ByteArray

    private external fun createSessionNative(): Long
    private external fun destroySessionNative(session: Long)
    private external fun voiceActivityNative(
        model: String,
        pcm: FloatArray,
        session: Long
    ): ByteArray

    private const val THREADS = 4
}
