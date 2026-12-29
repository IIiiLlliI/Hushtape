// 验证匹配、上下文和字幕命中的预期行为，用精确文本构造输入。

package com.example.hushtape.recording

import com.example.hushtape.recording.storage.SavedRecording
import com.example.hushtape.recording.storage.findRecordingMatches
import java.io.File
import java.io.IOException
import org.junit.Assert.*
import org.junit.Test

/** 搜索命中与字幕文件生命周期的联动行为。 */
class RecordingSearchTest {
    private val a = SavedRecording(File("a.m4a"), 0, 10000, "课堂记录")
    private val b = SavedRecording(File("b.m4a"), 0, 10000, "Meeting")
    @Test
    fun titleWithoutTranscriptAndCaseInsensitiveGlobalSearch() {
        assertEquals(
            listOf(a.id),
            findRecordingMatches(listOf(a, b), "课堂") { emptyList() }.hits.map { it.recordingId })
        assertEquals(
            b.id,
            findRecordingMatches(listOf(b), "meeting") { emptyList() }.hits.single().recordingId
        )
        assertEquals(
            b.id,
            findRecordingMatches(listOf(b), "MEETING") { emptyList() }.hits.single().recordingId
        )
    }

    /** 字幕更新或删除后重新读取命中位置，避免沿用过期结果。 */
    @Test
    fun captionsKeepTimeAndRefreshAfterReplacementOrDeletion() {
        val original =
            findRecordingMatches(listOf(a), "卷积") { listOf(3200L to "今天学习卷积的计算") }
        assertEquals(3200L, original.hits.single().startMillis)
        assertTrue(original.hits.single().text!!.contains("卷积"))
        assertTrue(
            findRecordingMatches(
                listOf(a),
                "卷积"
            ) { listOf(3200L to "替换的新内容") }.hits.isEmpty()
        )
        assertTrue(findRecordingMatches(emptyList(), "卷积") { emptyList() }.hits.isEmpty())
    }

    /** 协程取消必须继续传播，不能误报为字幕读取错误。 */
    @Test
    fun cancellationIsNotReportedAsUnreadableSubtitle() {
        assertThrows(java.util.concurrent.CancellationException::class.java) {
            findRecordingMatches(
                listOf(a),
                "课堂"
            ) { throw java.util.concurrent.CancellationException() }
        }
    }

    /** 无效字幕不影响标题匹配，空查询不触发文件读取。 */
    @Test
    fun corruptCaptionDoesNotHideTitleAndEmptyQueryDoesNotReadFiles() {
        val result = findRecordingMatches(listOf(a), "课堂") { throw IOException() }
        assertEquals(1, result.skipped)
        assertEquals(1, result.hits.size)
        assertTrue(findRecordingMatches(listOf(a), "  ") { error("must not read") }.hits.isEmpty())
    }
    @Test
    fun limitStopsBeforeReadingAnotherTranscript() {
        val recordings = List(501) { SavedRecording(File("$it.m4a"), 0, 10, "课堂 $it") }
        var reads = 0
        val result = findRecordingMatches(recordings, " 课堂 ") {
            reads++
            emptyList()
        }
        assertEquals(500, result.hits.size)
        assertEquals(499, reads)
        assertEquals("499.m4a", result.hits.last().recordingId)
    }
}
