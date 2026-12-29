// 字幕文档的显示姓名与核对状态，以及按位置查询当前字幕的索引。姓名对一份字幕版本有效，播放索引处理重叠时间区间。

package com.example.hushtape.offline.pipeline

/** 同一版时间轴、说话人别名和校对状态的快照。 */
internal data class TranscriptDocument(
    val timeline: TranscriptTimeline,
    val names: Map<Int, String> = emptyMap(),
    val reviewSpeakers: Boolean = false,
) {
    val speakerIds: List<Int>
        get() = (timeline.speakers.map { it.speaker } + timeline.captions.mapNotNull { it.speaker })
            .distinct().sorted()

    /** 改名仅更新共享名称映射，字幕片段保留原始说话人标识。 */
    fun rename(speaker: Int, name: String): TranscriptDocument? {
        val title = name.trim()
        if (speaker !in speakerIds || title.length > MAX_SPEAKER_NAME) return null
        // 清空姓名移除显示名映射，原字幕的说话人编号仍保留，界面可以恢复默认编号。
        return copy(names = if (title.isEmpty()) names - speaker else names + (speaker to title))
    }

    companion object {
        const val MAX_SPEAKER_NAME = 40
        fun fresh(timeline: TranscriptTimeline) = TranscriptDocument(
            timeline,
            reviewSpeakers = timeline.speakers.isNotEmpty() || timeline.captions.any { it.speaker != null })
    }
}

/** 字幕播放索引，按开始时间定位候选，借助前缀最大结束时间排除已结束区间。起点包含、终点排除，重叠时优先选择开始时间较晚的活动片段。 */
internal class CaptionPlaybackIndex(private val captions: List<Caption>) {
    // latestEnd[i] 是第 0 到第 i 段中最晚的结束时间。它允许二分后跳过肯定已结束的前缀。
    private val latestEnd = LongArray(captions.size)

    init {
        var end = 0L
        for (index in captions.indices) {
            end = maxOf(end, captions[index].endMillis)
            latestEnd[index] = end
        }
    }

    fun activeAt(positionMillis: Long): Int {
        // 二分寻找最后一个可能开始的字幕；如果它已经结束，用前缀最大结束时间判断是否值得往前找。
        var low = 0
        var high = captions.size
        while (low < high) {
            val middle = (low + high) ushr 1
            if (captions[middle].startMillis <= positionMillis) low = middle + 1 else high = middle
        }
        // 重叠字幕可能比后开始的片段更晚结束，不能只检查二分命中的一项。
        var candidate = low - 1
        while (candidate >= 0 && latestEnd[candidate] > positionMillis) {
            if (captions[candidate].endMillis > positionMillis) return candidate
            candidate--
        }
        return -1
    }
}
