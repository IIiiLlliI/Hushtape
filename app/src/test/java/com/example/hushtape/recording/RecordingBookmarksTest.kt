package com.example.hushtape.recording
import org.junit.Assert.*
import org.junit.Test
import java.io.*
class RecordingBookmarksTest {
    @Test fun roundTripKeepsIdentityNamesAndOrdersTimes() {
        val bytes = ByteArrayOutputStream()
        writeBookmarks(bytes, listOf(RecordingBookmark("b", 12000, "问题"), RecordingBookmark("a", 2000, "开始")))
        val values = readBookmarks(bytes.toByteArray().inputStream())
        assertEquals(listOf("a", "b"), values.map { it.id })
        assertEquals(listOf(2000L, 12000L), values.map { it.time })
        assertEquals("问题", values.last().title)
    }
    @Test fun pausedTimeDoesNotAdvanceMarker() {
        val clock = RecordingClock().resumeAt(1000).pauseAt(6000)
        assertEquals(5000L, clock.elapsedAt(100000))
        assertEquals(7000L, clock.resumeAt(100000).elapsedAt(102000))
    }
    @Test fun malformedAndTruncatedFilesFailRatherThanLoseExistingMarkers() {
        assertThrows(IOException::class.java) { readBookmarks(byteArrayOf(1, 2).inputStream()) }
        val bytes = ByteArrayOutputStream()
        DataOutputStream(bytes).apply { writeInt(1); writeInt(-1) }
        assertThrows(IOException::class.java) { readBookmarks(bytes.toByteArray().inputStream()) }
    }
}
