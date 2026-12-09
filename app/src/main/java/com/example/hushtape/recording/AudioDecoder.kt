package com.example.hushtape.recording

import android.media.AudioFormat
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import java.io.IOException
import java.nio.ByteBuffer
import java.io.File

/** The callback consumes the buffer before it is returned to MediaCodec. */
internal suspend fun decodeAudio(
    file: File,
    consume: suspend (ByteBuffer, Long, Int, Int, Int) -> Unit,
) = decodeAudioRange(file, 0L, Long.MAX_VALUE, consume)

internal suspend fun decodeAudioRange(
    file: File, startUs: Long, endUs: Long,
    consume: suspend (ByteBuffer, Long, Int, Int, Int) -> Unit,
) {
    val extractor = MediaExtractor()
    var decoder: MediaCodec? = null
    try {
        extractor.setDataSource(file.absolutePath)
        val track = (0 until extractor.trackCount).firstOrNull { index ->
            extractor.getTrackFormat(index).getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true
        } ?: throw IOException("Recording contains no audio track")
        extractor.selectTrack(track)
        if (startUs > 0) extractor.seekTo(startUs, MediaExtractor.SEEK_TO_PREVIOUS_SYNC)
        val format = extractor.getTrackFormat(track)
        val mime = format.getString(MediaFormat.KEY_MIME) ?: throw IOException("Recording has no audio format")
        val codec = MediaCodec.createDecoderByType(mime)
        decoder = codec
        codec.configure(format, null, null, 0)
        codec.start()

        val bufferInfo = MediaCodec.BufferInfo()
        val context = currentCoroutineContext()
        var inputComplete = false
        var outputComplete = false
        var emptyPolls = 0
        var sampleRate = format.getInteger(MediaFormat.KEY_SAMPLE_RATE)
        var channels = format.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
        var pcmEncoding = AudioFormat.ENCODING_PCM_16BIT
        while (!outputComplete) {
            context.ensureActive()
            if (!inputComplete) {
                val inputIndex = codec.dequeueInputBuffer(0)
                if (inputIndex >= 0) {
                    val input = codec.getInputBuffer(inputIndex) ?: throw IOException("Missing decoder input buffer")
                    val size = if (extractor.sampleTime >= endUs) -1 else extractor.readSampleData(input, 0)
                    if (size < 0) {
                        codec.queueInputBuffer(inputIndex, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                        inputComplete = true
                    } else {
                        codec.queueInputBuffer(inputIndex, 0, size, extractor.sampleTime, 0)
                        extractor.advance()
                    }
                }
            }
            when (val outputIndex = codec.dequeueOutputBuffer(bufferInfo, 10_000)) {
                MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                    val output = codec.outputFormat
                    sampleRate = output.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                    channels = output.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                    if (output.containsKey(MediaFormat.KEY_PCM_ENCODING)) {
                        pcmEncoding = output.getInteger(MediaFormat.KEY_PCM_ENCODING)
                    }
                    emptyPolls = 0
                }
                MediaCodec.INFO_TRY_AGAIN_LATER -> {
                    if (++emptyPolls >= 300) throw IOException("Audio decoder stopped producing output")
                }
                else -> if (outputIndex >= 0) {
                    try {
                        if (bufferInfo.size > 0 && bufferInfo.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG == 0) {
                            val buffer = codec.getOutputBuffer(outputIndex) ?: throw IOException("Missing decoder output buffer")
                            buffer.limit(bufferInfo.offset + bufferInfo.size)
                            buffer.position(bufferInfo.offset)
                            consume(buffer, bufferInfo.presentationTimeUs, sampleRate, channels, pcmEncoding)
                        }
                        outputComplete = bufferInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0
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
