package com.example.hushtape.offline

import android.media.AudioFormat
import com.example.hushtape.recording.decodeAudio
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import java.io.File
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.abs
import kotlin.math.roundToLong

internal const val MODEL_SAMPLE_RATE = 16_000

internal data class PcmWindow(val start: Long, val coreStart: Long, val coreEnd: Long, val samples: FloatArray)

internal suspend fun decodeModelWindows(file: File, durationMillis: Long, consume: suspend (PcmWindow) -> Unit) {
    if (durationMillis <= 0) throw IOException("Invalid recording duration")
    val context = currentCoroutineContext()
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
        val frameBytes = channels * bytes
        if (pcm.remaining() % frameBytes != 0) throw IOException("Incomplete PCM frame")
        val frames = pcm.remaining() / frameBytes
        val timeFrame = (timeUs * rate / 1_000_000.0).roundToLong().coerceAtMost(durationMillis * rate / 1_000)
        val difference = timeFrame - sourceFrames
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

/** A weighted average across each output sample's time interval. Phase is kept across codec buffers. */
internal class MonoResampler(val sourceRate: Int, private val emit: suspend (Float) -> Unit) {
    private var filled = 0
    private var weightedSum = 0.0

    init { require(sourceRate > 0) }

    suspend fun push(sample: Float) {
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
        if (filled.toLong() * 2 >= sourceRate) emit((weightedSum / filled).toFloat())
    }
}

internal class PcmWindows(
    private val coreSize: Int,
    private val contextSize: Int,
    private val consume: suspend (PcmWindow) -> Unit,
) {
    private val buffer = FloatArray(coreSize + 2 * contextSize)
    private var size = 0
    private var start = 0L
    private var coreStart = 0L

    init { require(contextSize in 0 until coreSize) }

    suspend fun push(sample: Float) {
        buffer[size++] = sample
        val next = coreStart + coreSize
        if (start + size == next + contextSize) {
            consume(PcmWindow(start, coreStart, next, buffer.copyOf(size)))
            val tail = 2 * contextSize
            buffer.copyInto(buffer, startIndex = size - tail, endIndex = size)
            size = tail
            coreStart = next
            start = coreStart - contextSize
        }
    }

    suspend fun finish() {
        if (start + size > coreStart) consume(PcmWindow(start, coreStart, start + size, buffer.copyOf(size)))
    }
}
