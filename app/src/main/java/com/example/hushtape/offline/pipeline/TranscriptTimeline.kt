// 把 ASR、VAD 和说话人窗口的局部结果拼到整条录音时间线上。重叠区按核心窗口归属过滤，声纹使跨窗口标签可关联。

package com.example.hushtape.offline.pipeline

import kotlin.math.sqrt

/** 窗口内的语音片段，起止时间以毫秒计，全局偏移由 TimelineBuilder 合并。 */
internal data class SpeechSegment(val startMillis: Long, val endMillis: Long, val text: String)
internal data class SpeakerSegment(val startMillis: Long, val endMillis: Long, val speaker: Int)
internal data class DiarizedWindow(
    val segments: List<SpeakerSegment>,
    val voices: Map<Int, FloatArray>
)

/** 全局字幕片段，时间基准为原始录音起点，供播放定位与 SRT 导出共用。 */
internal data class Caption(
    val startMillis: Long,
    val endMillis: Long,
    val speaker: Int?,
    val text: String
)

internal data class TranscriptTimeline(
    val captions: List<Caption>,
    val speakers: List<SpeakerSegment>
)

private val blankAudioMarker = Regex("\\[BLANK_AUDIO\\]", RegexOption.IGNORE_CASE)
private val subtitleCredit =
    Regex("""^[（(]\s*字幕(?:製作|制作|製做|制做)\s*[:：]\s*[^()（）]{1,24}\s*[）)]$""")

internal fun cleanTranscriptText(text: String): String =
    blankAudioMarker.replace(text, "").trim().takeUnless(subtitleCredit::matches).orEmpty()

/** 抑制识别器的连续循环输出，保留短重复和说话人切换处的有效字幕。 */
internal fun suppressCaptionLoops(captions: List<Caption>): List<Caption> {
    val result = mutableListOf<Caption>()
    var start = 0
    while (start < captions.size) {
        val first = captions[start]
        val step = captions.getOrNull(start + 1)?.let { it.startMillis - first.startMillis } ?: 0
        var end = start + 1
        var tightlyJoined = true
        if (first.text.count { it.isLetterOrDigit() } >= 6) {
            while (end < captions.size) {
                val current = captions[end]
                val previous = captions[end - 1]
                val interval = current.startMillis - previous.startMillis
                // 同样的文字可能是用户正常重复。只有相邻段几乎衔接，或开始时间出现近似固定节拍，才累积为可疑循环。
                val joined =
                    interval in 1L..3_000L && current.startMillis - previous.endMillis in -350L..350L
                val regular = step in 1_000L..3_000L && interval in (step - 350)..(step + 350)
                if (current.text != first.text || current.speaker != first.speaker || (!joined && !regular)) break
                tightlyJoined = tightlyJoined && joined
                end++
            }
        }
        if (end - start >= 5 || (tightlyJoined && end - start >= 3)) result += first
        else result.addAll(captions.subList(start, end))
        start = end
    }
    return result
}

/** 按音频顺序合并窗口结果，集中处理重叠上下文和跨窗口说话人标识。跨窗口合并前先匹配局部标签。 */
internal class TimelineBuilder {
    private var previous = emptyList<SpeakerSegment>()
    private val identities = mutableMapOf<Int, FloatArray>()
    private val captions = mutableListOf<Caption>()
    private val speakers = mutableListOf<SpeakerSegment>()
    private var nextId = 0

    fun voiceProfiles(): Map<Int, FloatArray> = identities.toMap()

    /**
     * 将局部片段映射到全局时间，核心区间决定片段归属。
     * 输入时间按窗口起点平移并裁到有效长度。说话人的临时编号在不同窗可指不同人，需要先重新映射。
     */
    fun append(window: PcmWindow, speech: List<SpeechSegment>, diarization: DiarizedWindow) {
        val offset = window.start * 1_000 / MODEL_SAMPLE_RATE
        val end = (window.start + window.samples.size) * 1_000 / MODEL_SAMPLE_RATE
        val coreStart = window.coreStart * 1_000 / MODEL_SAMPLE_RATE
        val coreEnd = window.coreEnd * 1_000 / MODEL_SAMPLE_RATE
        val local = diarization.segments.map { segment ->
            segment.copy(
                startMillis = (offset + segment.startMillis).coerceIn(offset, end),
                endMillis = (offset + segment.endMillis).coerceIn(offset, end)
            )
        }.filter { it.endMillis > it.startMillis }.sortedBy { it.startMillis }
        val voices =
            diarization.voices.mapNotNull { (id, voice) -> normalized(voice)?.let { id to it } }
                .toMap()
        val labels = match(local, voices, offset)
        val global = local.map { it.copy(speaker = labels.getValue(it.speaker)) }
        for (segment in global) {
            val start = maxOf(segment.startMillis, coreStart)
            val stop = minOf(segment.endMillis, coreEnd)
            if (stop > start) speakers += segment.copy(startMillis = start, endMillis = stop)
        }
        for (segment in speech) {
            val text = cleanTranscriptText(segment.text)
            val start = (offset + segment.startMillis).coerceIn(offset, end)
            val stop = (offset + segment.endMillis).coerceIn(offset, end)
            // 重叠窗口都可能识别到同一句。以字幕中点所在的核心区决定归属，减少跨窗重复输出。
            val midpoint = start + (stop - start) / 2
            if (stop <= start || text.isEmpty() || midpoint !in coreStart until coreEnd) continue
            // 按语音与字幕的交集时长选标签。字幕 10～14 秒，A 覆盖 1 秒而 B 覆盖 3 秒，则选择 B。
            // 按时间交集累计各说话人覆盖量，避免依赖窗口内部编号顺序。
            val overlapBySpeaker =
                global.groupingBy(SpeakerSegment::speaker).fold(0L) { total, voice ->
                    total + overlap(start, stop, voice.startMillis, voice.endMillis)
                }
            val label = overlapBySpeaker.maxByOrNull { it.value }?.takeIf { it.value > 0 }?.key
            captions += Caption(start, stop, label, text)
        }
        previous = global
    }

    /** 生成按时间排序的播放时间轴并清理重复片段。 */
    fun build(): TranscriptTimeline {
        val ordered = captions.sortedBy(Caption::startMillis)
        val unique = mutableListOf<Caption>()
        for (caption in ordered) {
            val last = unique.lastOrNull()
            if (last != null && last.text == caption.text && last.endMillis > caption.startMillis) continue
            unique += caption
        }
        return TranscriptTimeline(
            suppressCaptionLoops(unique),
            speakers.sortedBy(SpeakerSegment::startMillis)
        )
    }

    private data class Match(val local: Int, val global: Int, val score: Double)

    /** 将当前窗口的说话人匹配到已有全局标识，匹配结果供字幕与分段共同使用。 */
    private fun match(
        local: List<SpeakerSegment>,
        voices: Map<Int, FloatArray>,
        windowStart: Long
    ): Map<Int, Int> {
        val groups = local.groupBy(SpeakerSegment::speaker)
        val matches = mutableListOf<Match>()
        val sharedEnd = previous.maxOfOrNull(SpeakerSegment::endMillis) ?: windowStart
        for ((label, segments) in groups) {
            val evidence = mutableMapOf<Int, Long>()
            var sharedSpeech = 0L
            for (segment in segments) {
                sharedSpeech += overlap(
                    segment.startMillis,
                    segment.endMillis,
                    windowStart,
                    sharedEnd
                )
                for (old in previous) {
                    val duration = overlap(
                        segment.startMillis,
                        segment.endMillis,
                        old.startMillis,
                        old.endMillis
                    )
                    if (duration > 0) evidence[old.speaker] =
                        (evidence[old.speaker] ?: 0) + duration
                }
            }
            // 优先用相邻窗口重叠中的同一段音频认人。匹配至少 350 ms，且仅一个身份覆盖共享人声时长的三分之二。
            for ((identity, duration) in evidence) {
                if (duration >= 350 && duration * 3 >= sharedSpeech * 2 &&
                    evidence.values.count { it * 3 >= sharedSpeech * 2 } == 1
                ) matches += Match(label, identity, 2.0 + duration.toDouble() / sharedSpeech)
            }
            val voice = voices[label] ?: continue
            for ((identity, saved) in identities) {
                if (voice.size != saved.size) continue
                // 两个已归一化声纹逐维点积就是余弦相似度。
                val score = voice.indices.sumOf { voice[it].toDouble() * saved[it] }
                if (score >= 0.70) matches += Match(label, identity, score)
            }
        }
        val result = mutableMapOf<Int, Int>()
        val taken = mutableSetOf<Int>()
        // 优先处理高分候选，每个旧身份在一个窗口最多匹配一个临时标签，避免两人共用编号。
        for (candidate in matches.sortedByDescending(Match::score)) {
            if (candidate.local !in result && taken.add(candidate.global)) result[candidate.local] =
                candidate.global
        }
        for (label in groups.keys) {
            val identity = result.getOrPut(label) { nextId++ }
            val voice = voices[label] ?: continue
            val old = identities[identity]
            // 融合历史声纹和当前声纹的权重分别为 80% 与 20%，再归一化，以免单个片段让身份基线剧烈变化。
            val blended = if (old == null || old.size != voice.size) voice
            else normalized(FloatArray(voice.size) { old[it] * 0.8f + voice[it] * 0.2f }) ?: voice
            identities[identity] = blended
        }
        return result
    }

    private fun normalized(voice: FloatArray): FloatArray? {
        val norm = sqrt(voice.sumOf { it.toDouble() * it })
        if (!norm.isFinite() || norm <= 0) return null
        return FloatArray(voice.size) { (voice[it] / norm).toFloat() }
    }

    private fun overlap(start: Long, end: Long, otherStart: Long, otherEnd: Long) =
        (minOf(end, otherEnd) - maxOf(start, otherStart)).coerceAtLeast(0)
}
