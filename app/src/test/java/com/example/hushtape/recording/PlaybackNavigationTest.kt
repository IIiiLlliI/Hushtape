package com.example.hushtape.recording

import org.junit.Assert.assertEquals
import org.junit.Test

class PlaybackNavigationTest {
    @Test fun skipClampsBothEdgesAndSupportsShortRecordings() {
        assertEquals(0L, skippedPlaybackPosition(4000, 60000, false))
        assertEquals(60000L, skippedPlaybackPosition(55000, 60000, true))
        assertEquals(8000L, skippedPlaybackPosition(0, 8000, true))
        assertEquals(22000L, skippedPlaybackPosition(7000, 60000, true))
        assertEquals(7000L, skippedPlaybackPosition(22000, 60000, false))
    }
    @Test fun restoredPositionIsSafeForTruncatedOrEmptyAudio() {
        assertEquals(10000L, boundedPlaybackPosition(50000, 10000))
        assertEquals(0L, boundedPlaybackPosition(-100, 10000))
        assertEquals(0L, boundedPlaybackPosition(50000, -1))
        assertEquals(1234L, boundedPlaybackPosition(1234, 10000))
    }
    @Test fun skipDoesNotOverflowOnLargeValues() {
        assertEquals(Long.MAX_VALUE, skippedPlaybackPosition(Long.MAX_VALUE - 2, Long.MAX_VALUE, true))
        assertEquals(0L, skippedPlaybackPosition(Long.MIN_VALUE, 1000, false))
    }
}
