package com.example.hushtape.recording

import androidx.test.platform.app.InstrumentationRegistry
import com.example.hushtape.recording.storage.BookmarkStore
import com.example.hushtape.recording.storage.RecordingBookmark
import com.example.hushtape.recording.storage.RecordingStore
import java.io.IOException
import java.util.UUID
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class BookmarkStoreTest {
    @Test
    fun discardedDraftRejectsLateWritesAndRemovesBookmarks() {
        val cache = InstrumentationRegistry.getInstrumentation().targetContext.cacheDir
        val directory = cache.resolve("bookmark-test-${UUID.randomUUID()}")
        val recordings = RecordingStore(directory)
        val draft = recordings.createDraft("example")
        val marks = BookmarkStore(directory, "example.m4a")
        val items = listOf(RecordingBookmark("a", 1700, "标记"))
        try {
            assertTrue(marks.load().isEmpty())
            marks.save(items)
            assertEquals(items, marks.load())
            recordings.discardDraft(draft)
            assertThrows(IOException::class.java) { marks.save(items) }
            assertTrue(marks.load().isEmpty())
        } finally {
            directory.deleteRecursively()
        }
    }
}
