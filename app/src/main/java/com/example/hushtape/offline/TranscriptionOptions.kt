package com.example.hushtape.offline

internal enum class TranscriptionLanguage(val code: String) {
    Auto("auto"), Chinese("zh"), English("en"), Japanese("ja"), Korean("ko"), Cantonese("yue"),
}

internal data class TranscriptionOptions(val language: TranscriptionLanguage, val vad: Boolean, val speakers: Boolean = false) {
    val cacheKey: String get() = if (language == TranscriptionLanguage.Auto && !vad && speakers) "" else "-${language.code}-vad${if (vad) 1 else 0}-speakers${if (speakers) 1 else 0}-v2"
    companion object { val Legacy = TranscriptionOptions(TranscriptionLanguage.Auto, false, true) }
}

internal data class VoiceRange(val start: Int, val end: Int)

internal fun keepSpeechSegments(segments: List<SpeechSegment>, voice: List<VoiceRange>): List<SpeechSegment> {
    val padding = MODEL_SAMPLE_RATE * 3 / 10
    return segments.filter { segment ->
        val start = segment.startMillis * MODEL_SAMPLE_RATE / 1000
        val end = segment.endMillis * MODEL_SAMPLE_RATE / 1000
        voice.any { start < it.end + padding && end > it.start - padding }
    }
}

/** Pad utterance boundaries and merge nearby ranges without joining distant timeline positions. */
internal fun paddedVoiceRanges(voice: List<VoiceRange>, size: Int): List<VoiceRange> {
    val padding = MODEL_SAMPLE_RATE / 2
    val result = mutableListOf<VoiceRange>()
    for (range in voice.filter { it.end > it.start }.sortedBy { it.start }) {
        val next = VoiceRange((range.start - padding).coerceIn(0, size), (range.end + padding).coerceIn(0, size))
        if (next.end <= next.start) continue
        val last = result.lastOrNull()
        if (last != null && next.start <= last.end + MODEL_SAMPLE_RATE)
            result[result.lastIndex] = VoiceRange(last.start, maxOf(last.end, next.end))
        else result += next
    }
    return result
}

internal fun restoreSpeechTimes(segments: List<SpeechSegment>, range: VoiceRange): List<SpeechSegment> {
    val offset = range.start * 1000L / MODEL_SAMPLE_RATE
    val duration = (range.end - range.start) * 1000L / MODEL_SAMPLE_RATE
    return segments.map { it.copy(startMillis = offset + it.startMillis.coerceIn(0, duration),
        endMillis = offset + it.endMillis.coerceIn(0, duration)) }.filter { it.endMillis > it.startMillis }
}
