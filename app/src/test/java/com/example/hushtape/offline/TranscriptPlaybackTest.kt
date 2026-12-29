// 核对重叠、空档和边界时间里的字幕定位，以及说话人显示姓名的文档行为。

package com.example.hushtape.offline

import com.example.hushtape.offline.pipeline.Caption
import com.example.hushtape.offline.pipeline.CaptionPlaybackIndex
import com.example.hushtape.offline.pipeline.TranscriptDocument
import com.example.hushtape.offline.pipeline.TranscriptTimeline
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 播放位置查询和说话人命名的文档级约束。 */
class TranscriptPlaybackTest {
    /** 覆盖相邻、重叠与空白时间段，避免片段结束后继续高亮。 */
    @Test
    fun highlightsAtBoundariesAndHandlesOverlapsAndGaps() {
        val captions = listOf(
            Caption(100, 800, null, "A"),
            Caption(200, 300, null, "B"),
            Caption(800, 900, null, "C")
        )
        val index = CaptionPlaybackIndex(captions)
        assertEquals(
            listOf(-1, 0, 1, 0, 2, -1),
            listOf(99L, 100L, 290L, 300L, 800L, 900L).map(index::activeAt)
        )
    }

    /** 改名在同一文档内共享，重新推理生成的文档不继承旧映射。 */
    @Test
    fun renamingChangesTheSharedNameAndFreshInferenceStartsWithoutNames() {
        val timeline =
            TranscriptTimeline(listOf(Caption(0, 10, 0, "A"), Caption(10, 20, 0, "B")), emptyList())
        val original = TranscriptDocument.fresh(timeline)
        val renamed = checkNotNull(original.rename(0, " 小林 "))
        assertEquals(
            listOf("小林", "小林"),
            timeline.captions.map { it.speaker?.let(renamed.names::get) })
        assertNull(renamed.rename(3, "其他人"))
        assertEquals(emptyMap<Int, String>(), renamed.rename(0, " ")?.names)
        val fresh = TranscriptDocument.fresh(timeline)
        assertFalse(fresh.names.containsKey(0))
        assertTrue(fresh.reviewSpeakers)
    }
}
