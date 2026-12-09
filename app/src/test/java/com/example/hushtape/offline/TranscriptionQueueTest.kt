package com.example.hushtape.offline

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class TranscriptionQueueTest {
    @Test
    fun recordingHoldMarksOnlyRunningJobAndPreservesWaitingJobs() {
        val held = TranscriptionQueueState().enqueue("A", "a").enqueue("B", "b")
            .update("a", TranscriptionStatus.Running, 12000).holdForRecording()
        assertEquals(TranscriptionStatus.Paused, held.jobs[0].status)
        assertEquals(true, held.jobs[0].pausedByRecording)
        assertEquals(12000L, held.jobs[0].processedMillis)
        assertEquals(TranscriptionStatus.Waiting, held.jobs[1].status)
        assertEquals(false, held.jobs[1].pausedByRecording)
        assertEquals(true, held.waitingForMicrophone)
        assertEquals(0, held.jobs.count { it.status == TranscriptionStatus.Running })
        assertEquals(false, held.update("a", TranscriptionStatus.Waiting).jobs[0].pausedByRecording)
    }

    @Test
    fun pausedJobDoesNotBlockWaitingJobsAndResumeDoesNotPreemptRunningJob() {
        val initial = TranscriptionQueueState().enqueue("A", "a").enqueue("B", "b").enqueue("C", "c")
            .update("a", TranscriptionStatus.Running, 12000)
        val paused = initial.update("a", TranscriptionStatus.Paused)
        assertEquals("b", paused.next?.token)
        assertEquals(12000L, paused.jobs.first().processedMillis)
        val running = paused.update("b", TranscriptionStatus.Running)
        val resumed = running.update("a", TranscriptionStatus.Waiting)
        assertEquals("b", resumed.next?.token)
        assertEquals("a", resumed.update("b", TranscriptionStatus.Done).next?.token)
        assertNull(initial.update("a", TranscriptionStatus.Paused)
            .update("b", TranscriptionStatus.Paused).update("c", TranscriptionStatus.Paused).next)
    }

    @Test
    fun percentageOnlyReachesOneHundredAfterResultIsPublished() {
        val running = TranscriptionJob("A", "token", TranscriptionStatus.Running, 50_000)
        assertEquals(50, running.percent(100_000))
        assertEquals(99, running.copy(processedMillis = 100_000).percent(100_000))
        assertEquals(0, running.percent(0))
        assertEquals(100, running.copy(status = TranscriptionStatus.Done).percent(100_000))
    }

    @get:Rule val directory = TemporaryFolder()

    @Test
    fun resumingRunningJobPreservesFifoAndProgress() {
        val state = TranscriptionQueueState().enqueue("A", "first").enqueue("B", "second")
            .update("first", TranscriptionStatus.Running, 24_000)
        val resumed = state.recoverInterrupted().enqueue("C", "third").enqueue("B", "duplicate")

        assertEquals(listOf("A", "B", "C"), resumed.jobs.map(TranscriptionJob::recordingId))
        assertEquals(TranscriptionStatus.Waiting, resumed.next?.status)
        assertEquals(24_000L, resumed.next?.processedMillis)
        assertEquals("B", resumed.update("first", TranscriptionStatus.Done).next?.recordingId)
    }

    @Test
    fun cancelledRecordingCanBeSubmittedAtTheEndWithANewToken() {
        val two = TranscriptionQueueState().enqueue("A", "old").enqueue("B", "second")
        val cancelled = two.update("old", TranscriptionStatus.Cancelled)
        val retry = cancelled.recoverInterrupted().enqueue("A", "new")

        assertEquals("B", retry.next?.recordingId)
        assertEquals(listOf("second", "new"), retry.jobs.map(TranscriptionJob::token))
    }

    @Test
    fun checkpointRestoresCompletedWindowsAndPinnedModel() {
        val checkpoint = TranscriptionCheckpoint(directory.root)
        val window = PcmWindow(0, 0, 24, FloatArray(26))
        val block = WindowResult(listOf(SpeechSegment(100, 200, "你好")),
            DiarizedWindow(listOf(SpeakerSegment(90, 220, 1)), mapOf(1 to floatArrayOf(0.5f, 0.25f))))
        assertEquals(AsrModel.Base, checkpoint.profile(AsrModel.Base) { TranscriptionOptions.Legacy }.selected)
        checkpoint.write(window, block)
        val reopened = TranscriptionCheckpoint(directory.root)
        val saved = checkNotNull(reopened.read(window))

        assertEquals(AsrModel.Base, reopened.profile(AsrModel.Small) { TranscriptionOptions.Legacy }.selected)
        assertEquals(block.speech, saved.speech)
        assertEquals(block.diarization.segments, saved.diarization.segments)
        assertArrayEquals(block.diarization.voices[1], saved.diarization.voices[1], 0f)
        assertNull(reopened.read(window.copy(coreEnd = 23)))
        assertNull(reopened.read(window.copy(coreStart = 24)))
    }
}
