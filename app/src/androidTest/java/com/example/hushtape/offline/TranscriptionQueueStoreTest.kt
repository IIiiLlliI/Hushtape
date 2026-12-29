package com.example.hushtape.offline

import android.content.Context
import androidx.test.platform.app.InstrumentationRegistry
import java.util.UUID
import org.junit.After
import org.junit.Assert.*
import org.junit.Test

/** 用独立偏好文件验证 Android 的 JSON 与磁盘格式，不接触实际转写队列。 */
class TranscriptionQueueStoreTest {
    private val app = InstrumentationRegistry.getInstrumentation().targetContext
    private val name = "queue-test-${UUID.randomUUID()}"
    private val prefs = app.getSharedPreferences(name, Context.MODE_PRIVATE)
    private val store = TranscriptionQueueStore(prefs)

    @After
    fun cleanUp() {
        app.deleteSharedPreferences(name)
    }

    @Test
    fun restartPreservesOrderProgressAndManualPause() {
        val initial = store.load()
        assertTrue(initial.askAboutAutomatic)
        val jobs = listOf(
            TranscriptionJob("rec-a", UUID.randomUUID().toString(), TranscriptionStatus.Running, 12000),
            TranscriptionJob("rec-b", UUID.randomUUID().toString(), TranscriptionStatus.Paused, 7000),
            TranscriptionJob("rec-c", UUID.randomUUID().toString(), TranscriptionStatus.Failed, failureReason = "中断")
        )
        val held = initial.copy(jobs = jobs).holdForRecording()
        assertTrue(store.saveAutomatic(false))
        assertTrue(store.saveJobs(held.jobs))

        val restored = TranscriptionQueueStore(prefs).load()
        assertFalse(restored.automatic)
        assertFalse(restored.askAboutAutomatic)
        assertEquals(listOf(jobs[0].copy(status = TranscriptionStatus.Waiting), jobs[1], jobs[2]), restored.jobs)
    }

    @Test
    fun malformedQueueIsReportedWithoutOverwritingTheOriginal() {
        val invalid = """[{"recordingId":"A","token":"invalid","status":"Waiting"}]"""
        assertTrue(prefs.edit().putString("jobs", invalid).commit())
        assertTrue(store.load().storageFailed)
        assertEquals(invalid, prefs.getString("jobs", null))
    }
}
