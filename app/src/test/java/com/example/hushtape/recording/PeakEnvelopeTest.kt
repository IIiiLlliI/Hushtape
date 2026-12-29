// 以少量已知采样核对波形分桶、峰值和时间映射。

package com.example.hushtape.recording

import android.media.AudioFormat
import com.example.hushtape.recording.playback.PeakEnvelope
import java.nio.ByteBuffer
import java.nio.ByteOrder
import org.junit.Assert.assertArrayEquals
import org.junit.Test

/** PCM 峰值统计的时间分桶规则。 */
class PeakEnvelopeTest {
    /** 帧归属由媒体时间决定，不依赖解码器分块方式。 */
    @Test
    fun pcmFramesContributeToTheirTimeBuckets() {
        val envelope = PeakEnvelope(durationUs = 4_000, buckets = 4)
        val pcm = ByteBuffer.allocate(8).order(ByteOrder.LITTLE_ENDIAN)
        pcm.putShort(0).putShort(16_384).putShort(-8_192).putShort(Short.MIN_VALUE).flip()

        envelope.addPcm(
            pcm, presentationTimeUs = 0, sampleRate = 1_000, channels = 1,
            encoding = AudioFormat.ENCODING_PCM_16BIT
        )

        assertArrayEquals(floatArrayOf(0f, 0.5f, 0.25f, 1f), envelope.peaks, 0.001f)
    }
}
