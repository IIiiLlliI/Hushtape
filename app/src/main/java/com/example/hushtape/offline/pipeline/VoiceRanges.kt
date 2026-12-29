// VAD 时域转换。语音范围用采样索引，字幕用毫秒；切片识别完成后需加回切片起点。

package com.example.hushtape.offline.pipeline

internal data class VoiceRange(val start: Int, val end: Int)

/** 按检测到的语音范围过滤识别片段，保留原始字幕时间。 */
internal fun keepSpeechSegments(
    segments: List<SpeechSegment>,
    voice: List<VoiceRange>
): List<SpeechSegment> {
    // 先把字幕毫秒换成采样下标再比较，语音检测边界两侧给 300 ms 容差。
    val padding = MODEL_SAMPLE_RATE * 3 / 10
    return segments.filter { segment ->
        val start = segment.startMillis * MODEL_SAMPLE_RATE / 1000
        val end = segment.endMillis * MODEL_SAMPLE_RATE / 1000
        voice.any { start < it.end + padding && end > it.start - padding }
    }
}

/** 对采样区间增加上下文并合并重叠部分，避免相邻语音重复送入识别器。 */
internal fun paddedVoiceRanges(voice: List<VoiceRange>, size: Int): List<VoiceRange> {
    // 每段前后各保留半秒，减少辅音和句尾被切掉；扩展后相距不超过 1 秒的范围合并输入。
    val padding = MODEL_SAMPLE_RATE / 2
    val result = mutableListOf<VoiceRange>()
    for (range in voice.filter { it.end > it.start }.sortedBy { it.start }) {
        val next = VoiceRange(
            (range.start - padding).coerceIn(0, size),
            (range.end + padding).coerceIn(0, size)
        )
        if (next.end <= next.start) continue
        val last = result.lastOrNull()
        if (last != null && next.start <= last.end + MODEL_SAMPLE_RATE)
            result[result.lastIndex] = VoiceRange(last.start, maxOf(last.end, next.end))
        else result += next
    }
    return result
}

/** 将裁剪后的局部毫秒时间映射回窗口，按实际采样长度限制结束位置。 */
internal fun restoreSpeechTimes(
    segments: List<SpeechSegment>,
    range: VoiceRange
): List<SpeechSegment> {
    // 这里只恢复窗口内坐标。切片从第 16000 个点开始，本地 200 ms 对应窗口内 1200 ms。
    val offset = range.start * 1000L / MODEL_SAMPLE_RATE
    val duration = (range.end - range.start) * 1000L / MODEL_SAMPLE_RATE
    return segments.map {
        it.copy(
            startMillis = offset + it.startMillis.coerceIn(0, duration),
            endMillis = offset + it.endMillis.coerceIn(0, duration)
        )
    }.filter { it.endMillis > it.startMillis }
}
