package com.example.hushtape.offline
import org.junit.Assert.*
import org.junit.Test
import com.example.hushtape.recording.SavedRecording
import java.io.File
class QueueOverviewTest {
    private val a = TranscriptionJob("a", "a", TranscriptionStatus.Running)
    private val b = TranscriptionJob("b", "b")
    private val c = TranscriptionJob("c", "c")
    @Test fun waitingSortPreservesCurrentAndRejectsStaleDrag() {
        val queue = TranscriptionQueueState(jobs = listOf(a,b,c))
        assertEquals(listOf("a","c","b"), queue.reorderWaiting(listOf("c","b"))!!.jobs.map { it.token })
        assertNull(queue.reorderWaiting(listOf("c","c")))
        assertNull(queue.update("c", TranscriptionStatus.Running).reorderWaiting(listOf("c","b")))
        assertNull(queue.update("c", TranscriptionStatus.Cancelled).reorderWaiting(listOf("c","b")))
    }
    @Test fun pausedHeadRemainsFirstAndRetryAppends() {
        val queue = TranscriptionQueueState(jobs = listOf(a.copy(status=TranscriptionStatus.Waiting), b,c), waitingForMicrophone=true)
        assertEquals(listOf("a","c","b"), queue.reorderWaiting(listOf("c","b"))!!.jobs.map { it.token })
        assertEquals(listOf("a","c","b2"), queue.update("b",TranscriptionStatus.Cancelled).enqueue("b","b2").jobs.map { it.token })
    }
    @Test fun manualPausePreservesCheckpointAndLetsNextWaitingJobRunAcrossRecovery() {
        val queue = TranscriptionQueueState(jobs = listOf(a.copy(processedMillis = 1234), b, c))
        val restored = queue.update("a", TranscriptionStatus.Paused).recoverInterrupted()
        assertTrue(restored.next!!.pending)
        assertEquals("b", restored.next!!.token)
        assertEquals(TranscriptionStatus.Waiting, restored.next!!.status)
        assertEquals(1234L, restored.jobs.first { it.token == "a" }.processedMillis)
        assertEquals(listOf("a", "c", "b"), restored.reorderWaiting(listOf("c", "b"))!!.jobs.map { it.token })
        assertEquals("a", restored.update("a", TranscriptionStatus.Waiting).next!!.token)
    }
    @Test fun batchCandidatesExcludeResultsCompletedAndPendingAndSortOldest() {
        fun recording(id: String, time: Long, revision: Long = 0) = SavedRecording(File(id), time,1000,"title",transcriptRevision=revision)
        val queue = TranscriptionQueueState(jobs=listOf(a, b.copy(status=TranscriptionStatus.Done), c.copy(status=TranscriptionStatus.Failed)))
        val recordings = listOf(recording("new",30), recording("a",1),recording("b",2),recording("c",10),recording("result",0,1),recording("cancel",20))
        assertEquals(listOf("c","cancel","new"),batchCandidates(recordings,queue).map { it.id })
        assertEquals(listOf("cancel","new"),batchCandidates(recordings.filterNot { it.id=="c" },queue).map { it.id })
        assertEquals(listOf("c","new"),batchCandidates(recordings,queue.enqueue("cancel","cancel-token")).map { it.id })
    }
}
