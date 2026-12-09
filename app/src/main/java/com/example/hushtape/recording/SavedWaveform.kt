package com.example.hushtape.recording

import android.media.AudioFormat
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.abs

private object SavedWaveformCache {
    var key: String? = null
    var peaks: List<Float>? = null
}

internal suspend fun readSavedWaveform(recording: SavedRecording, priorityMillis: Long = 0,
    onPartial: suspend (List<Float>) -> Unit = {}): List<Float> {
    val key = "${recording.file.absolutePath}:${recording.file.length()}:${recording.file.lastModified()}"
    synchronized(SavedWaveformCache) {
        if (SavedWaveformCache.key == key) SavedWaveformCache.peaks?.let { return it }
    }
    val durationUs = recording.durationMillis.coerceAtLeast(1) * 1000
    val envelope = PeakEnvelope(durationUs, (recording.durationMillis / 100).coerceIn(120, 216_000).toInt())
    val center = priorityMillis.coerceIn(0, recording.durationMillis)
    val start = ((center - 4000).coerceAtLeast(0)) * 1000
    val end = ((center + 5000).coerceAtMost(recording.durationMillis)) * 1000
    // Seek directly to the restored 7-second viewport (plus a small prefetch margin).
    decodeAudioRange(recording.file, start, end, envelope::addPcm)
    onPartial(envelope.peaks.toList())
    var published = android.os.SystemClock.elapsedRealtime()
    val consume: suspend (ByteBuffer, Long, Int, Int, Int) -> Unit = { data, time, rate, channels, encoding ->
        envelope.addPcm(data, time, rate, channels, encoding)
        val now = android.os.SystemClock.elapsedRealtime()
        if (now - published >= 1000) { onPartial(envelope.peaks.toList()); published = now }
    }
    // Fill future audio first so playback can continue, then fill the earlier history.
    if (end < durationUs) decodeAudioRange(recording.file, end, durationUs, consume)
    if (start > 0) decodeAudioRange(recording.file, 0, start, consume)
    return envelope.peaks.toList().also { result ->
        synchronized(SavedWaveformCache) { SavedWaveformCache.key = key; SavedWaveformCache.peaks = result }
    }
}

internal class PeakEnvelope(private val durationUs: Long, buckets: Int) {
    val peaks = FloatArray(buckets)

    fun addPcm(buffer: ByteBuffer, presentationTimeUs: Long, sampleRate: Int, channels: Int, encoding: Int) {
        val bytesPerSample = when (encoding) {
            AudioFormat.ENCODING_PCM_16BIT -> 2
            AudioFormat.ENCODING_PCM_FLOAT -> 4
            else -> throw IOException("Unsupported decoder PCM format")
        }
        if (sampleRate <= 0 || channels <= 0) throw IOException("Invalid decoder PCM format")
        val pcm = buffer.order(ByteOrder.LITTLE_ENDIAN)
        val frames = pcm.remaining() / (bytesPerSample * channels)
        var frame = 0
        while (frame < frames) {
            val time = presentationTimeUs + frame * 1_000_000L / sampleRate
            val bucket = (time * peaks.size / durationUs.coerceAtLeast(1)).coerceIn(0, peaks.lastIndex.toLong()).toInt()
            val bucketEnd = ((bucket + 1) * durationUs.coerceAtLeast(1) + peaks.size - 1) / peaks.size
            val framesUntilBoundary = ((bucketEnd - time) * sampleRate + 999_999) / 1_000_000
            val count = if (bucket == peaks.lastIndex) frames - frame else framesUntilBoundary.coerceIn(1, (frames - frame).toLong()).toInt()
            var peak = peaks[bucket]
            repeat(count * channels) {
                val amplitude = if (bytesPerSample == 2) abs(pcm.short.toInt()) / 32768f else abs(pcm.float)
                if (amplitude > peak) peak = amplitude
            }
            peaks[bucket] = peak.coerceIn(0f, 1f)
            frame += count
        }
    }
}
