package com.example.hushtape.offline

import kotlin.math.sqrt

internal data class Caption(val startMillis: Long, val endMillis: Long, val speaker: Int?, val text: String)
internal data class TranscriptTimeline(val captions: List<Caption>, val speakers: List<SpeakerSegment>)

private val blankAudioMarker = Regex("\\[BLANK_AUDIO\\]", RegexOption.IGNORE_CASE)
private val subtitleCredit = Regex("""^[（(]\s*字幕(?:製作|制作|製做|制做)\s*[:：]\s*[^()（）]{1,24}\s*[）)]$""")

internal fun cleanTranscriptText(text: String): String =
    blankAudioMarker.replace(text, "").trim().takeUnless(subtitleCredit::matches).orEmpty()

/** Detect adjacent decoder loops using caption boundaries as well as start-time cadence. */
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
                val joined = interval in 1L..3_000L && current.startMillis - previous.endMillis in -350L..350L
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

/** Local classifier labels are scoped to one window. Match them before publishing global times. */
internal class TimelineBuilder {
    private var previous = emptyList<SpeakerSegment>()
    private val identities = mutableMapOf<Int, FloatArray>()
    private val captions = mutableListOf<Caption>()
    private val speakers = mutableListOf<SpeakerSegment>()
    private var nextId = 0

    fun voiceProfiles(): Map<Int, FloatArray> = identities.toMap()

    fun append(window: PcmWindow, speech: List<SpeechSegment>, diarization: DiarizedWindow) {
        val offset = window.start * 1_000 / MODEL_SAMPLE_RATE
        val end = (window.start + window.samples.size) * 1_000 / MODEL_SAMPLE_RATE
        val coreStart = window.coreStart * 1_000 / MODEL_SAMPLE_RATE
        val coreEnd = window.coreEnd * 1_000 / MODEL_SAMPLE_RATE
        val local = diarization.segments.map { segment ->
            segment.copy(startMillis = (offset + segment.startMillis).coerceIn(offset, end),
                endMillis = (offset + segment.endMillis).coerceIn(offset, end))
        }.filter { it.endMillis > it.startMillis }.sortedBy { it.startMillis }
        val voices = diarization.voices.mapNotNull { (id, voice) -> normalized(voice)?.let { id to it } }.toMap()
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
            val midpoint = start + (stop - start) / 2
            if (stop <= start || text.isEmpty() || midpoint !in coreStart until coreEnd) continue
            val overlapBySpeaker = global.groupingBy(SpeakerSegment::speaker).fold(0L) { total, voice ->
                total + overlap(start, stop, voice.startMillis, voice.endMillis)
            }
            val label = overlapBySpeaker.maxByOrNull { it.value }?.takeIf { it.value > 0 }?.key
            captions += Caption(start, stop, label, text)
        }
        previous = global
    }

    fun build(): TranscriptTimeline {
        val ordered = captions.sortedBy(Caption::startMillis)
        val unique = mutableListOf<Caption>()
        for (caption in ordered) {
            val last = unique.lastOrNull()
            if (last != null && last.text == caption.text && last.endMillis > caption.startMillis) continue
            unique += caption
        }
        return TranscriptTimeline(suppressCaptionLoops(unique), speakers.sortedBy(SpeakerSegment::startMillis))
    }

    private data class Match(val local: Int, val global: Int, val score: Double)

    private fun match(local: List<SpeakerSegment>, voices: Map<Int, FloatArray>, windowStart: Long): Map<Int, Int> {
        val groups = local.groupBy(SpeakerSegment::speaker)
        val matches = mutableListOf<Match>()
        val sharedEnd = previous.maxOfOrNull(SpeakerSegment::endMillis) ?: windowStart
        for ((label, segments) in groups) {
            val evidence = mutableMapOf<Int, Long>()
            var sharedSpeech = 0L
            for (segment in segments) {
                sharedSpeech += overlap(segment.startMillis, segment.endMillis, windowStart, sharedEnd)
                for (old in previous) {
                    val duration = overlap(segment.startMillis, segment.endMillis, old.startMillis, old.endMillis)
                    if (duration > 0) evidence[old.speaker] = (evidence[old.speaker] ?: 0) + duration
                }
            }
            for ((identity, duration) in evidence) {
                if (duration >= 350 && duration * 3 >= sharedSpeech * 2 &&
                    evidence.values.count { it * 3 >= sharedSpeech * 2 } == 1
                ) matches += Match(label, identity, 2.0 + duration.toDouble() / sharedSpeech)
            }
            val voice = voices[label] ?: continue
            for ((identity, saved) in identities) {
                if (voice.size != saved.size) continue
                val score = voice.indices.sumOf { voice[it].toDouble() * saved[it] }
                if (score >= 0.70) matches += Match(label, identity, score)
            }
        }
        val result = mutableMapOf<Int, Int>()
        val taken = mutableSetOf<Int>()
        for (candidate in matches.sortedByDescending(Match::score)) {
            if (candidate.local !in result && taken.add(candidate.global)) result[candidate.local] = candidate.global
        }
        for (label in groups.keys) {
            val identity = result.getOrPut(label) { nextId++ }
            val voice = voices[label] ?: continue
            val old = identities[identity]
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
