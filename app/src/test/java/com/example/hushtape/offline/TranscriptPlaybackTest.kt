package com.example.hushtape.offline

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TranscriptPlaybackTest {
    @Test
    fun highlightsAtBoundariesAndHandlesOverlapsAndGaps() {
        val captions = listOf(Caption(100, 800, null, "A"), Caption(200, 300, null, "B"), Caption(800, 900, null, "C"))
        val index = CaptionPlaybackIndex(captions)
        assertEquals(listOf(-1, 0, 1, 0, 2, -1), listOf(99L, 100L, 290L, 300L, 800L, 900L).map(index::activeAt))
    }

    @Test
    fun renamingChangesTheSharedNameAndFreshInferenceStartsWithoutNames() {
        val timeline = TranscriptTimeline(listOf(Caption(0, 10, 0, "A"), Caption(10, 20, 0, "B")), emptyList())
        val original = TranscriptDocument.fresh(timeline)
        val renamed = checkNotNull(original.rename(0, " 小林 "))
        assertEquals(listOf("小林", "小林"), timeline.captions.map { it.speaker?.let(renamed.names::get) })
        assertNull(renamed.rename(3, "其他人"))
        assertEquals(emptyMap<Int, String>(), renamed.rename(0, " ")?.names)
        val fresh = TranscriptDocument.fresh(timeline)
        assertFalse(fresh.names.containsKey(0))
        assertTrue(fresh.reviewSpeakers)
    }
}
