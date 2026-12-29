// 把录音 PCM 统一为 16 kHz 单声道浮点样本，并分成有限大小的重叠窗口。
// 全局样本索引用来校正解码间隙和标定字幕时间；核心窗口与上下文分别标记，方便下游去重。

package com.example.hushtape.offline.pipeline

import android.media.AudioFormat
import com.example.hushtape.audio.decodeAudio
import java.io.File
import java.io.IOException
import java.nio.ByteOrder
import kotlin.math.abs
import kotlin.math.roundToLong
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

internal const val MODEL_SAMPLE_RATE = 16_000

/**
 * 推理窗口同时包含上下文与有效核心区间，位置以模型采样点计。
 * 三个位置均按整条录音的采样点计数。start 是输入起点，coreStart/coreEnd 是本窗负责发布的范围。
 */
internal data class PcmWindow(
    val start: Long,
    val coreStart: Long,
    val coreEnd: Long,
    val samples: FloatArray
)

/** 将解码输出转换为单声道模型输入，按媒体时间修正缓冲区之间的间隙和重叠。 */
internal suspend fun decodeModelWindows(
    file: File,
    durationMillis: Long,
    consume: suspend (PcmWindow) -> Unit
) {
    if (durationMillis <= 0) throw IOException("Invalid recording duration")
    val context = currentCoroutineContext()
    // 总样本数按 音频毫秒 × 16000 ÷ 1000 计算。
    val limit = durationMillis * MODEL_SAMPLE_RATE / 1_000
    val chunks = PcmWindows(24 * MODEL_SAMPLE_RATE, 2 * MODEL_SAMPLE_RATE, consume)
    var converter: MonoResampler? = null
    var sourceFrames = 0L
    var outputSamples = 0L
    val emit: suspend (Float) -> Unit = { sample ->
        if (outputSamples < limit) {
            chunks.push(sample)
            outputSamples++
        }
    }
    decodeAudio(file) { data, timeUs, rate, channels, format ->
        if (outputSamples >= limit) return@decodeAudio
        if (rate <= 0 || channels <= 0) throw IOException("Invalid PCM format")
        val resampler = converter ?: MonoResampler(rate, emit).also { converter = it }
        if (resampler.sourceRate != rate) throw IOException("Audio sample rate changed during decoding")
        val pcm = data.order(ByteOrder.LITTLE_ENDIAN)
        val bytes = when (format) {
            AudioFormat.ENCODING_PCM_16BIT -> 2
            AudioFormat.ENCODING_PCM_FLOAT -> 4
            else -> throw IOException("Unsupported PCM encoding")
        }
        // 一个 PCM 帧包含同一时刻所有声道的采样。读完整帧并取声道均值，得到一个单声道采样点。
        val frameBytes = channels * bytes
        if (pcm.remaining() % frameBytes != 0) throw IOException("Incomplete PCM frame")
        val frames = pcm.remaining() / frameBytes
        // 比较预期输出位置与媒体帧位置，缺口补静音，重复区域跳过。
        val timeFrame =
            (timeUs * rate / 1_000_000.0).roundToLong().coerceAtMost(durationMillis * rate / 1_000)
        // 以解码时间戳识别样本空档和重叠。明显空档补零，重复帧跳过，避免长录音逐段偏离原音。
        val difference = timeFrame - sourceFrames
        // 音轨时间戳换算为原采样率后允许 2 帧舍入误差，避免频繁因为极小偏差补零或跳帧。
        val leading = if (abs(difference) <= 2) 0 else difference
        if (leading > 0) {
            var inserted = 0L
            while (inserted < leading && outputSamples < limit) {
                if (inserted % 4096 == 0L) context.ensureActive()
                resampler.push(0f)
                inserted++
            }
            sourceFrames += leading
        }
        val skip = (-leading).coerceIn(0, frames.toLong()).toInt()
        pcm.position(pcm.position() + skip * frameBytes)
        repeat(frames - skip) {
            var mono = 0f
            repeat(channels) { mono += if (bytes == 2) pcm.short / 32768f else pcm.float }
            resampler.push((mono / channels).takeIf(Float::isFinite)?.coerceIn(-1f, 1f) ?: 0f)
        }
        sourceFrames += frames - skip
    }
    converter?.finish()
    if (outputSamples == 0L) throw IOException("Recording has no decodable PCM samples")
    chunks.finish()
}

/** 跨解码缓冲区保留采样相位，避免每块独立取整产生累计时差。按输出采样区间对输入样本加权平均。 */
internal class MonoResampler(val sourceRate: Int, private val emit: suspend (Float) -> Unit) {
    private var filled = 0
    private var weightedSum = 0.0

    init {
        require(sourceRate > 0)
    }

    suspend fun push(sample: Float) {
        // 按输入与输出采样区间的交集加权。跨越输出边界的样本将剩余权重带入下一个区间。
        var remaining = MODEL_SAMPLE_RATE
        while (remaining > 0) {
            val width = minOf(sourceRate - filled, remaining)
            weightedSum += sample.toDouble() * width
            filled += width
            remaining -= width
            if (filled == sourceRate) {
                emit((weightedSum / sourceRate).toFloat())
                weightedSum = 0.0
                filled = 0
            }
        }
    }

    suspend fun finish() {
        // 最后超过或等于半个输出区间才出样本，并按剩余的实际权重归一化，避免人为补零拉低末尾音量。
        if (filled.toLong() * 2 >= sourceRate) emit((weightedSum / filled).toFloat())
    }
}

/** 滑动窗口分发器。相邻窗口共享边缘上下文，核心区域只提交一次。 */
internal class PcmWindows(
    private val coreSize: Int,
    private val contextSize: Int,
    private val consume: suspend (PcmWindow) -> Unit,
) {
    private val buffer = FloatArray(coreSize + 2 * contextSize)
    private var size = 0
    private var start = 0L
    private var coreStart = 0L

    init {
        require(contextSize in 0 until coreSize)
    }

    suspend fun push(sample: Float) {
        buffer[size++] = sample
        val next = coreStart + coreSize
        // 核心结束后仍需累积右侧上下文，窗口提交延迟与核心区间的实际时间边界分开计算。
        if (start + size == next + contextSize) {
            consume(PcmWindow(start, coreStart, next, buffer.copyOf(size)))
            // 保留前后各一段上下文，使相邻窗口重复读取边界附近音频；归属由 TimelineBuilder 决定。
            val tail = 2 * contextSize
            buffer.copyInto(buffer, startIndex = size - tail, endIndex = size)
            size = tail
            coreStart = next
            start = coreStart - contextSize
        }
    }

    /** 提交未满整窗的尾部样本，保留实际音频结束位置。 */
    suspend fun finish() {
        // 音频结束时可能没有完整的右上下文，仍发布剩余核心；只有重叠上下文而没有新增核心时不重复发布。
        if (start + size > coreStart) consume(
            PcmWindow(
                start,
                coreStart,
                start + size,
                buffer.copyOf(size)
            )
        )
    }
}
