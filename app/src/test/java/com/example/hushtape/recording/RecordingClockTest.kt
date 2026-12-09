package com.example.hushtape.recording

import org.junit.Assert.assertEquals
import org.junit.Test

class RecordingClockTest {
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
