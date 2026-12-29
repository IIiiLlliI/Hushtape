package com.example.hushtape.recording

import androidx.test.platform.app.InstrumentationRegistry
import com.example.hushtape.offline.pipeline.Caption
import com.example.hushtape.offline.pipeline.TranscriptTimeline
import com.example.hushtape.recording.storage.RecordingStore
import com.example.hushtape.recording.storage.readTranscript
import java.io.IOException
import java.util.UUID
import org.junit.Assert.*
import org.junit.Test

class TranscriptPublicationTest {
    @Test
    fun cancelledReplacementKeepsOldCaptionsAndEmptyResultSurvivesRestart() {
        val cache = InstrumentationRegistry.getInstrumentation().targetContext.cacheDir
        val directory = cache.resolve("transcript-test-${UUID.randomUUID()}")
        val store = RecordingStore(directory) { 1_000L }
        val text = TranscriptTimeline(listOf(Caption(10, 900, null, "原字幕")), emptyList())
        val silence = TranscriptTimeline(emptyList(), emptyList())
        try {
            val saved = checkNotNull(store.publish(store.createDraft("1000-session")))
            val original = store.publishTranscript(saved, text) { true }
            assertThrows(IOException::class.java) { store.publishTranscript(original, silence) { false } }
            assertEquals(text, original.readTranscript()?.document?.timeline)

            val updated = store.publishTranscript(original, silence) { true }
            assertTrue(updated.transcriptRevision > original.transcriptRevision)
            val restored = store.recover().recordings.single()
            assertTrue(restored.hasTranscriptResult)
            assertEquals(silence, restored.readTranscript()?.document?.timeline)
        } finally {
            directory.deleteRecursively()
        }
    }
}
