// 针对倍速外的时间导航逻辑检查边界，验证跳转被限制在录音长度内。

package com.example.hushtape.recording

import com.example.hushtape.recording.playback.boundedPlaybackPosition
import com.example.hushtape.recording.playback.skippedPlaybackPosition
import org.junit.Assert.assertEquals
import org.junit.Test

/** 回放跳转及持久化位置恢复的边界条件。 */
class PlaybackNavigationTest {
    /** 短音频和越界跳转均限制在有效时长内。 */
    @Test
    fun skipClampsBothEdgesAndSupportsShortRecordings() {
        assertEquals(0L, skippedPlaybackPosition(4000, 60000, false))
        assertEquals(60000L, skippedPlaybackPosition(55000, 60000, true))
        assertEquals(8000L, skippedPlaybackPosition(0, 8000, true))
        assertEquals(22000L, skippedPlaybackPosition(7000, 60000, true))
        assertEquals(7000L, skippedPlaybackPosition(22000, 60000, false))
    }

    /** 原音截短或清空后，旧播放位置必须重新裁剪。 */
    @Test
    fun restoredPositionIsSafeForTruncatedOrEmptyAudio() {
        assertEquals(10000L, boundedPlaybackPosition(50000, 10000))
        assertEquals(0L, boundedPlaybackPosition(-100, 10000))
        assertEquals(0L, boundedPlaybackPosition(50000, -1))
        assertEquals(1234L, boundedPlaybackPosition(1234, 10000))
    }

    /** 大跨度跳转不得因整数溢出移动到反方向。 */
    @Test
    fun skipDoesNotOverflowOnLargeValues() {
        assertEquals(
            Long.MAX_VALUE,
            skippedPlaybackPosition(Long.MAX_VALUE - 2, Long.MAX_VALUE, true)
        )
        assertEquals(0L, skippedPlaybackPosition(Long.MIN_VALUE, 1000, false))
    }
}
