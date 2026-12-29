// 验证队列状态转换，包括进程恢复、录音暂停与手动暂停的区别及批量顺序。

package com.example.hushtape.offline

import com.example.hushtape.offline.models.AsrModel
import com.example.hushtape.offline.models.TranscriptionOptions
import com.example.hushtape.offline.pipeline.DiarizedWindow
import com.example.hushtape.offline.pipeline.PcmWindow
import com.example.hushtape.offline.pipeline.SpeakerSegment
import com.example.hushtape.offline.pipeline.SpeechSegment
import com.example.hushtape.offline.pipeline.TranscriptionCheckpoint
import com.example.hushtape.offline.pipeline.WindowResult
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/** 队列状态机与检查点恢复测试，区分录音标识与执行批次。 */
class TranscriptionQueueTest {
    /** 录音抢占只标记运行项，等待项保持相对顺序。 */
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
    // 队列要跳过手动暂停的项目；恢复旧项目也不能打断已经切进去的运行项。
            /** 手动暂停让出执行位置，恢复操作不得中断当前任务。 */
    fun pausedJobDoesNotBlockWaitingJobsAndResumeDoesNotPreemptRunningJob() {
        val initial =
            TranscriptionQueueState().enqueue("A", "a").enqueue("B", "b").enqueue("C", "c")
                .update("a", TranscriptionStatus.Running, 12000)
        val paused = initial.update("a", TranscriptionStatus.Paused)
        assertEquals("b", paused.next?.token)
        assertEquals(12000L, paused.jobs.first().processedMillis)
        val running = paused.update("b", TranscriptionStatus.Running)
        val resumed = running.update("a", TranscriptionStatus.Waiting)
        assertEquals("b", resumed.next?.token)
        assertEquals("a", resumed.update("b", TranscriptionStatus.Done).next?.token)
        assertNull(
            initial.update("a", TranscriptionStatus.Paused)
                .update("b", TranscriptionStatus.Paused)
                .update("c", TranscriptionStatus.Paused).next
        )
    }

    @Test
    // 音频窗口全部读完与任务结果已提交是两个条件。用状态断言保证进度条不会提前报完成。
            /** 窗口处理完毕与结果发布分开判定，发布前进度不得达到百分之百。 */
    fun percentageOnlyReachesOneHundredAfterResultIsPublished() {
        val running = TranscriptionJob("A", "token", TranscriptionStatus.Running, 50_000)
        assertEquals(50, running.percent(100_000))
        assertEquals(99, running.copy(processedMillis = 100_000).percent(100_000))
        assertEquals(0, running.percent(0))
        assertEquals(100, running.copy(status = TranscriptionStatus.Done).percent(100_000))
    }

    @get:Rule
    val directory = TemporaryFolder()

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

    /** 取消后重提必须分配新 token，避免旧回调污染新任务。 */
    @Test
    fun cancelledRecordingCanBeSubmittedAtTheEndWithANewToken() {
        val two = TranscriptionQueueState().enqueue("A", "old").enqueue("B", "second")
        val cancelled = two.update("old", TranscriptionStatus.Cancelled)
        val retry = cancelled.recoverInterrupted().enqueue("A", "new")

        assertEquals("B", retry.next?.recordingId)
        assertEquals(listOf("second", "new"), retry.jobs.map(TranscriptionJob::token))
    }

    /** 恢复已完成窗口的同时保留原始模型选择。 */
    @Test
    fun checkpointRestoresCompletedWindowsAndPinnedModel() {
        val checkpoint = TranscriptionCheckpoint(directory.root)
        val window = PcmWindow(0, 0, 24, FloatArray(26))
        val block = WindowResult(
            listOf(SpeechSegment(100, 200, "你好")),
            DiarizedWindow(
                listOf(SpeakerSegment(90, 220, 1)),
                mapOf(1 to floatArrayOf(0.5f, 0.25f))
            )
        )
        assertEquals(
            AsrModel.Base,
            checkpoint.profile(AsrModel.Base) { TranscriptionOptions.Legacy }.selected
        )
        checkpoint.write(window, block)
        val reopened = TranscriptionCheckpoint(directory.root)
        val saved = checkNotNull(reopened.read(window))

        assertEquals(
            AsrModel.Base,
            reopened.profile(AsrModel.Small) { TranscriptionOptions.Legacy }.selected
        )
        assertEquals(block.speech, saved.speech)
        assertEquals(block.diarization.segments, saved.diarization.segments)
        assertArrayEquals(block.diarization.voices[1], saved.diarization.voices[1], 0f)
        assertNull(reopened.read(window.copy(coreEnd = 23)))
        assertNull(reopened.read(window.copy(coreStart = 24)))
    }
}
