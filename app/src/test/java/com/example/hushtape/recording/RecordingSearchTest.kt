package com.example.hushtape.recording

import org.junit.Assert.*
import org.junit.Test
import java.io.File
import java.io.IOException

class RecordingSearchTest {
    private val a = SavedRecording(File("a.m4a"), 0, 10000, "课堂记录")
    private val b = SavedRecording(File("b.m4a"), 0, 10000, "Meeting")
    @Test fun titleWithoutTranscriptAndCaseInsensitiveGlobalSearch() {
        assertEquals(listOf(a.id), findRecordingMatches(listOf(a, b), "课堂") { emptyList() }.hits.map { it.recordingId })
        assertEquals(b.id, findRecordingMatches(listOf(b), "meeting") { emptyList() }.hits.single().recordingId)
        assertEquals(b.id, findRecordingMatches(listOf(b), "MEETING") { emptyList() }.hits.single().recordingId)
    }
    @Test fun captionsKeepTimeAndRefreshAfterReplacementOrDeletion() {
        val original = findRecordingMatches(listOf(a), "卷积") { listOf(3200L to "今天学习卷积的计算") }
        assertEquals(3200L, original.hits.single().startMillis)
        assertTrue(original.hits.single().text!!.contains("卷积"))
        assertTrue(findRecordingMatches(listOf(a), "卷积") { listOf(3200L to "替换的新内容") }.hits.isEmpty())
        assertTrue(findRecordingMatches(emptyList(), "卷积") { emptyList() }.hits.isEmpty())
    }
    @Test fun cancellationIsNotReportedAsUnreadableSubtitle() {
        assertThrows(java.util.concurrent.CancellationException::class.java) {
            findRecordingMatches(listOf(a), "课堂") { throw java.util.concurrent.CancellationException() }
        }
    }
    @Test fun corruptCaptionDoesNotHideTitleAndEmptyQueryDoesNotReadFiles() {
        val result = findRecordingMatches(listOf(a), "课堂") { throw IOException() }
        assertEquals(1, result.skipped)
        assertEquals(1, result.hits.size)
        assertTrue(findRecordingMatches(listOf(a), "  ") { error("must not read") }.hits.isEmpty())
    }
}
