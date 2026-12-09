package com.example.hushtape.offline

internal data class TranscriptDocument(
    val timeline: TranscriptTimeline,
    val names: Map<Int, String> = emptyMap(),
    val reviewSpeakers: Boolean = false,
) {
    val speakerIds: List<Int> get() = (timeline.speakers.map { it.speaker } + timeline.captions.mapNotNull { it.speaker })
        .distinct().sorted()

    fun rename(speaker: Int, name: String): TranscriptDocument? {
        val title = name.trim()
        if (speaker !in speakerIds || title.length > MAX_SPEAKER_NAME) return null
        return copy(names = if (title.isEmpty()) names - speaker else names + (speaker to title))
    }

    companion object {
        const val MAX_SPEAKER_NAME = 40
        fun fresh(timeline: TranscriptTimeline) = TranscriptDocument(timeline,
            reviewSpeakers = timeline.speakers.isNotEmpty() || timeline.captions.any { it.speaker != null })
    }
}

/** Chooses the latest-starting active cue. Start is inclusive and end is exclusive. */
internal class CaptionPlaybackIndex(private val captions: List<Caption>) {
    private val latestEnd = LongArray(captions.size)

    init {
        var end = 0L
        for (index in captions.indices) {
            end = maxOf(end, captions[index].endMillis)
            latestEnd[index] = end
        }
    }

    fun activeAt(positionMillis: Long): Int {
        var low = 0
        var high = captions.size
        while (low < high) {
            val middle = (low + high) ushr 1
            if (captions[middle].startMillis <= positionMillis) low = middle + 1 else high = middle
        }
        var candidate = low - 1
        while (candidate >= 0 && latestEnd[candidate] > positionMillis) {
            if (captions[candidate].endMillis > positionMillis) return candidate
            candidate--
        }
        return -1
    }
}
