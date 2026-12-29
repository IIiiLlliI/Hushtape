// 验证时间标记文件读写和有关操作的独立行为。

package com.example.hushtape.recording

import com.example.hushtape.recording.session.RecordingClock
import com.example.hushtape.recording.storage.RecordingBookmark
import com.example.hushtape.recording.storage.readBookmarks
import com.example.hushtape.recording.storage.writeBookmarks
import java.io.*
import org.junit.Assert.*
import org.junit.Test

/** 录音标记的持久化与暂停计时约束。 */
class RecordingBookmarksTest {
    /** 重新读取保留标识和名称，展示顺序按时间位置确定。 */
    @Test
    fun roundTripKeepsIdentityNamesAndOrdersTimes() {
        val bytes = ByteArrayOutputStream()
        writeBookmarks(
            bytes,
            listOf(RecordingBookmark("b", 12000, "问题"), RecordingBookmark("a", 2000, "开始"))
        )
        val values = readBookmarks(bytes.toByteArray().inputStream())
        assertEquals(listOf("a", "b"), values.map { it.id })
        assertEquals(listOf(2000L, 12000L), values.map { it.time })
        assertEquals("问题", values.last().title)
    }

    @Test
    fun pausedTimeDoesNotAdvanceMarker() {
        val clock = RecordingClock().resumeAt(1000).pauseAt(6000)
        assertEquals(5000L, clock.elapsedAt(100000))
        assertEquals(7000L, clock.resumeAt(100000).elapsedAt(102000))
    }

    /** 截断文件必须报告读取失败，不能作为空集合覆盖旧数据。 */
    @Test
    fun malformedAndTruncatedFilesFailRatherThanLoseExistingMarkers() {
        assertThrows(IOException::class.java) { readBookmarks(byteArrayOf(1, 2).inputStream()) }
        val bytes = ByteArrayOutputStream()
        DataOutputStream(bytes).apply { writeInt(1); writeInt(-1) }
        assertThrows(IOException::class.java) { readBookmarks(bytes.toByteArray().inputStream()) }
    }
}
