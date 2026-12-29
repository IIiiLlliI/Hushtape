// 用 MediaExtractor 找音轨、用 MediaCodec 把压缩音频解码成 PCM。
// 回调包含时间戳与 PCM 格式，供转写重采样和回放波形共用；消费缓冲区应在回调返回前完成。

package com.example.hushtape.audio

import android.media.AudioFormat
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import java.io.File
import java.io.IOException
import java.nio.ByteBuffer
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

/** 完整音频解码入口，复用区间解码的轨道选择、缓冲区管理和资源释放。回调返回后缓冲区交还 MediaCodec。 */
internal suspend fun decodeAudio(
    file: File,
    consume: suspend (ByteBuffer, Long, Int, Int, Int) -> Unit,
) = decodeAudioRange(file, 0L, Long.MAX_VALUE, consume)

/**
 * 按媒体时间范围解码音轨。回调读取解码器提供的 PCM，跨回调保留数据时需要复制。
 * 带时间范围的入口支持有界解码。回放波形可先读取播放头附近，转写使用整条原音的时间轴。
 */
internal suspend fun decodeAudioRange(
    file: File, startUs: Long, endUs: Long,
    consume: suspend (ByteBuffer, Long, Int, Int, Int) -> Unit,
) {
    val extractor = MediaExtractor()
    var decoder: MediaCodec? = null
    try {
        extractor.setDataSource(file.absolutePath)
        val track = (0 until extractor.trackCount).firstOrNull { index ->
            extractor.getTrackFormat(index).getString(MediaFormat.KEY_MIME)
                ?.startsWith("audio/") == true
        } ?: throw IOException("Recording contains no audio track")
        extractor.selectTrack(track)
        // 从目标之前的同步点启动解码，首批输出的时间戳可能早于 startUs。消费方应按实际时间放置这些样本。
        if (startUs > 0) extractor.seekTo(startUs, MediaExtractor.SEEK_TO_PREVIOUS_SYNC)
        val format = extractor.getTrackFormat(track)
        val mime = format.getString(MediaFormat.KEY_MIME)
            ?: throw IOException("Recording has no audio format")
        val codec = MediaCodec.createDecoderByType(mime)
        decoder = codec
        codec.configure(format, null, null, 0)
        codec.start()

        val bufferInfo = MediaCodec.BufferInfo()
        val context = currentCoroutineContext()
        var inputComplete = false
        var outputComplete = false
        var emptyPolls = 0
        // 输出采样参数以解码器报告的格式为准，供波形和转写分别解释 PCM 帧。
        var sampleRate = format.getInteger(MediaFormat.KEY_SAMPLE_RATE)
        var channels = format.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
        var pcmEncoding = AudioFormat.ENCODING_PCM_16BIT
        // 解码器有独立的输入和输出队列。输入结束后仍继续排空输出，直到观察到解码器自己的 EOS 标记。
        while (!outputComplete) {
            context.ensureActive()
            if (!inputComplete) {
                val inputIndex = codec.dequeueInputBuffer(0)
                if (inputIndex >= 0) {
                    val input = codec.getInputBuffer(inputIndex)
                        ?: throw IOException("Missing decoder input buffer")
                    val size = if (extractor.sampleTime >= endUs) -1 else extractor.readSampleData(
                        input,
                        0
                    )
                    if (size < 0) {
                        codec.queueInputBuffer(
                            inputIndex,
                            0,
                            0,
                            0,
                            MediaCodec.BUFFER_FLAG_END_OF_STREAM
                        )
                        inputComplete = true
                    } else {
                        codec.queueInputBuffer(inputIndex, 0, size, extractor.sampleTime, 0)
                        extractor.advance()
                    }
                }
            }
            when (val outputIndex = codec.dequeueOutputBuffer(bufferInfo, 10_000)) {
                // 压缩音轨格式只给初始信息，最终 PCM 的采样率、声道数和编码以解码器输出格式为准。
                MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                    val output = codec.outputFormat
                    sampleRate = output.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                    channels = output.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                    if (output.containsKey(MediaFormat.KEY_PCM_ENCODING)) {
                        pcmEncoding = output.getInteger(MediaFormat.KEY_PCM_ENCODING)
                    }
                    emptyPolls = 0
                }
                // 短时间没有输出先继续喂数据和轮询；连续空转达到上限时报错，让任务可结束或重试。
                MediaCodec.INFO_TRY_AGAIN_LATER -> {
                    // 限制无输出的连续轮询次数，避免损坏的音轨长期占用解码线程。
                    if (++emptyPolls >= 300) throw IOException("Audio decoder stopped producing output")
                }

                else -> if (outputIndex >= 0) {
                    try {
                        if (bufferInfo.size > 0 && bufferInfo.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG == 0) {
                            val buffer = codec.getOutputBuffer(outputIndex)
                                ?: throw IOException("Missing decoder output buffer")
                            // 同一个系统分配的缓冲区可能只有部分字节有效，用 offset 和 size 划定。consume 返回后即可归还给解码器。
                            buffer.limit(bufferInfo.offset + bufferInfo.size)
                            buffer.position(bufferInfo.offset)
                            consume(
                                buffer,
                                bufferInfo.presentationTimeUs,
                                sampleRate,
                                channels,
                                pcmEncoding
                            )
                        }
                        outputComplete =
                            bufferInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0
                        emptyPolls = 0
                    } finally {
                        codec.releaseOutputBuffer(outputIndex, false)
                    }
                }
            }
        }
    } finally {
        try {
            decoder?.release()
        } finally {
            extractor.release()
        }
    }
}
