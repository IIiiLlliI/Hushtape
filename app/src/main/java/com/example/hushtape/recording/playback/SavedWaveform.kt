// 已保存录音的分桶波形。解码后的 PCM 通过每个时间桶的峰值压缩为有限长度数组；缓存和优先区间用于减少重复解码和首屏等待。

package com.example.hushtape.recording.playback

import android.media.AudioFormat
import com.example.hushtape.audio.decodeAudioRange
import com.example.hushtape.recording.storage.SavedRecording
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.abs

/** 缓存已解码的峰值序列，键随音频来源变化。 */
private object SavedWaveformCache {
    var key: String? = null
    var peaks: List<Float>? = null
}

/** 按播放头附近优先的顺序分段解码，逐步发布可用波形。 */
internal suspend fun readSavedWaveform(
    recording: SavedRecording, priorityMillis: Long = 0,
    onPartial: suspend (List<Float>) -> Unit = {}
): List<Float> {
    val key =
        "${recording.file.absolutePath}:${recording.file.length()}:${recording.file.lastModified()}"
    synchronized(SavedWaveformCache) {
        if (SavedWaveformCache.key == key) SavedWaveformCache.peaks?.let { return it }
    }
    val durationUs = recording.durationMillis.coerceAtLeast(1) * 1000
    // 正常每 100 ms 一个桶；最少 120、最多 216000 个桶，限制短录音显示密度和长录音内存占用。
    val envelope =
        PeakEnvelope(durationUs, (recording.durationMillis / 100).coerceIn(120, 216_000).toInt())
    val center = priorityMillis.coerceIn(0, recording.durationMillis)
    val start = ((center - 4000).coerceAtLeast(0)) * 1000
    val end = ((center + 5000).coerceAtMost(recording.durationMillis)) * 1000
    // 优先解码恢复位置附近的七秒视口并预取边缘数据。
    decodeAudioRange(recording.file, start, end, envelope::addPcm)
    onPartial(envelope.peaks.toList())
    var published = android.os.SystemClock.elapsedRealtime()
    // 第一次优先区域已经能画出视窗。扩展解码时按秒才发一次部分数组，避免每个 PCM 缓冲都刷新 UI。
    // 解码回调按媒体时间写入同一包络，分段读取顺序不决定波形顺序。
    val consume: suspend (ByteBuffer, Long, Int, Int, Int) -> Unit =
        { data, time, rate, channels, encoding ->
            envelope.addPcm(data, time, rate, channels, encoding)
            val now = android.os.SystemClock.elapsedRealtime()
            if (now - published >= 1000) {
                onPartial(envelope.peaks.toList()); published = now
            }
        }
    // 先填充播放方向的波形，再补齐历史部分。
    if (end < durationUs) decodeAudioRange(recording.file, end, durationUs, consume)
    if (start > 0) decodeAudioRange(recording.file, 0, start, consume)
    return envelope.peaks.toList().also { result ->
        synchronized(SavedWaveformCache) {
            SavedWaveformCache.key = key; SavedWaveformCache.peaks = result
        }
    }
}

/** 时间桶峰值累加器，供局部解码和完整解码共用。 */
internal class PeakEnvelope(private val durationUs: Long, buckets: Int) {
    val peaks = FloatArray(buckets)

    fun addPcm(
        buffer: ByteBuffer,
        presentationTimeUs: Long,
        sampleRate: Int,
        channels: Int,
        encoding: Int
    ) {
        val bytesPerSample = when (encoding) {
            AudioFormat.ENCODING_PCM_16BIT -> 2
            AudioFormat.ENCODING_PCM_FLOAT -> 4
            else -> throw IOException("Unsupported decoder PCM format")
        }
        if (sampleRate <= 0 || channels <= 0) throw IOException("Invalid decoder PCM format")
        val pcm = buffer.order(ByteOrder.LITTLE_ENDIAN)
        val frames = pcm.remaining() / (bytesPerSample * channels)
        var frame = 0
        // 按采样帧推进媒体时间，同一帧内各声道共享时间位置。
        while (frame < frames) {
            val time = presentationTimeUs + frame * 1_000_000L / sampleRate
            // 时间按比例映射到峰值桶。
            // 样本幅值取绝对值后只保留桶内最大值，因此能显示极短的峰而无需保存所有 PCM。
            val bucket = (time * peaks.size / durationUs.coerceAtLeast(1)).coerceIn(
                0,
                peaks.lastIndex.toLong()
            ).toInt()
            val bucketEnd =
                ((bucket + 1) * durationUs.coerceAtLeast(1) + peaks.size - 1) / peaks.size
            val framesUntilBoundary = ((bucketEnd - time) * sampleRate + 999_999) / 1_000_000
            val count =
                if (bucket == peaks.lastIndex) frames - frame else framesUntilBoundary.coerceIn(
                    1,
                    (frames - frame).toLong()
                ).toInt()
            var peak = peaks[bucket]
            repeat(count * channels) {
                val amplitude =
                    if (bytesPerSample == 2) abs(pcm.short.toInt()) / 32768f else abs(pcm.float)
                if (amplitude > peak) peak = amplitude
            }
            peaks[bucket] = peak.coerceIn(0f, 1f)
            frame += count
        }
    }
}
