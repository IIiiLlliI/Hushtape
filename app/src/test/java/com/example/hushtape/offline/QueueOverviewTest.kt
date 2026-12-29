// 核对等待任务排序、候选过滤及暂停等队列状态，使用纯数据避免依赖前台服务。

package com.example.hushtape.offline

import com.example.hushtape.recording.storage.SavedRecording
import java.io.File
import org.junit.Assert.*
import org.junit.Test

/** 任务页依赖的队列排序与候选筛选规则。 */
class QueueOverviewTest {
    private val a = TranscriptionJob("a", "a", TranscriptionStatus.Running)
    private val b = TranscriptionJob("b", "b")
    private val c = TranscriptionJob("c", "c")

    /** 运行项不参与拖动，过期的等待队列快照不能覆盖新顺序。 */
    @Test
    fun waitingSortPreservesCurrentAndRejectsStaleDrag() {
        val queue = TranscriptionQueueState(jobs = listOf(a, b, c))
        assertEquals(
            listOf("a", "c", "b"),
            queue.reorderWaiting(listOf("c", "b"))!!.jobs.map { it.token })
        assertNull(queue.reorderWaiting(listOf("c", "c")))
        assertNull(queue.update("c", TranscriptionStatus.Running).reorderWaiting(listOf("c", "b")))
        assertNull(
            queue.update("c", TranscriptionStatus.Cancelled).reorderWaiting(listOf("c", "b"))
        )
    }

    @Test
    fun recordingHoldProtectsOnlyTheInterruptedJob() {
        val held = TranscriptionQueueState(listOf(a, b, c)).holdForRecording()
        assertEquals(held, held.holdForRecording())
        assertEquals(listOf("b", "c"), held.movableJobs().map { it.token })
        val released = checkNotNull(held.reorderWaiting(listOf("c", "b"))).releaseRecordingHold()
        assertEquals(listOf("a", "c", "b"), released.jobs.map { it.token })
        assertEquals("a", released.next?.token)
    }

    @Test
    fun batchReplacesFailedJobsInCandidateOrderAndLeavesActiveTokensIntact() {
        val queue = TranscriptionQueueState(listOf(a, b, c.copy(status = TranscriptionStatus.Failed)))
        val recordings = listOf("a", "b", "c", "d", "e").mapIndexed { index, id ->
            SavedRecording(File(id), (5 - index).toLong(), 1000, hasLegacyText = id == "e")
        }
        val added = queue.enqueueBatch(batchCandidates(recordings, queue))
        assertEquals(listOf("a", "b", "d", "c"), added.jobs.map { it.recordingId })
        assertEquals(listOf(a, b), added.jobs.take(2))
        assertNotEquals(c.token, added.jobs.last().token)
        assertEquals(added, added.update(c.token, TranscriptionStatus.Failed))
    }

    @Test
    fun pausedHeadRemainsFirstAndRetryAppends() {
        val queue = TranscriptionQueueState(
            jobs = listOf(
                a.copy(status = TranscriptionStatus.Waiting),
                b,
                c
            ), waitingForMicrophone = true
        )
        assertEquals(
            listOf("a", "c", "b"),
            queue.reorderWaiting(listOf("c", "b"))!!.jobs.map { it.token })
        assertEquals(
            listOf("a", "c", "b2"),
            queue.update("b", TranscriptionStatus.Cancelled)
                .enqueue("b", "b2").jobs.map { it.token })
    }

    /** 手动暂停保留检查点，进程恢复后仍允许后续任务执行。 */
    @Test
    fun manualPausePreservesCheckpointAndLetsNextWaitingJobRunAcrossRecovery() {
        val queue = TranscriptionQueueState(jobs = listOf(a.copy(processedMillis = 1234), b, c))
        val restored = queue.update("a", TranscriptionStatus.Paused).recoverInterrupted()
        assertTrue(restored.next!!.pending)
        assertEquals("b", restored.next!!.token)
        assertEquals(TranscriptionStatus.Waiting, restored.next!!.status)
        assertEquals(1234L, restored.jobs.first { it.token == "a" }.processedMillis)
        assertEquals(
            listOf("a", "c", "b"),
            restored.reorderWaiting(listOf("c", "b"))!!.jobs.map { it.token })
        assertEquals("a", restored.update("a", TranscriptionStatus.Waiting).next!!.token)
    }

    /** 批量入口排除已出结果与排队中的录音，候选按创建时间排序。 */
    @Test
    fun batchCandidatesExcludeResultsCompletedAndPendingAndSortOldest() {
        fun recording(id: String, time: Long, revision: Long = 0) =
            SavedRecording(File(id), time, 1000, "title", transcriptRevision = revision)

        val queue = TranscriptionQueueState(
            jobs = listOf(
                a,
                b.copy(status = TranscriptionStatus.Done),
                c.copy(status = TranscriptionStatus.Failed)
            )
        )
        val recordings = listOf(
            recording("new", 30),
            recording("a", 1),
            recording("b", 2),
            recording("c", 10),
            recording("result", 0, 1),
            recording("cancel", 20)
        )
        assertEquals(listOf("c", "cancel", "new"), batchCandidates(recordings, queue).map { it.id })
        assertEquals(
            listOf("cancel", "new"),
            batchCandidates(recordings.filterNot { it.id == "c" }, queue).map { it.id })
        assertEquals(
            listOf("c", "new"),
            batchCandidates(recordings, queue.enqueue("cancel", "cancel-token")).map { it.id })
    }
}
