// 用可控单调时间模拟开始、暂停与继续，避免依赖实时时钟。

package com.example.hushtape.recording

import com.example.hushtape.recording.session.RecordingClock
import org.junit.Assert.assertEquals
import org.junit.Test

/** 会话时钟使用单调时间，录音时长仅累计实际录制区间。 */
class RecordingClockTest {
    /** 暂停跨度从累计值中扣除，恢复后继续累计。 */
    @Test
    fun elapsedTimeExcludesPauses() {
        val firstSegment = RecordingClock().resumeAt(1_000)
        val paused = firstSegment.pauseAt(11_000)
        assertEquals(10_000L, paused.elapsedAt(16_000))
        val secondSegment = paused.resumeAt(16_000)
        assertEquals(20_000L, secondSegment.elapsedAt(26_000))
        assertEquals(20_000L, secondSegment.pauseAt(26_000).elapsedAt(60_000))
    }
}
