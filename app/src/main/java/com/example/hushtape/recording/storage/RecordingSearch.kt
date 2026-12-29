package com.example.hushtape.recording.storage

import android.content.Context
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

internal const val SearchLimit = 500

/** 单条搜索命中，字幕命中携带回放定位信息，标题命中无需读取播放位置。 */
internal data class RecordingSearchHit(
    val recordingId: String,
    val title: String,
    val text: String?,
    val startMillis: Long?
)

internal data class SearchResult(val hits: List<RecordingSearchHit>, val skipped: Int = 0)

private fun excerpt(text: String, index: Int, length: Int): String {
    val start = (index - 30).coerceAtLeast(0)
    val end = (index + length + 70).coerceAtMost(text.length)
    return (if (start > 0) "…" else "") + text.substring(start, end) + if (end < text.length) "…" else ""
}

private fun readCaptions(recording: SavedRecording): List<Pair<Long?, String>> {
    val transcript = recording.readTranscript() ?: return emptyList()
    return transcript.document?.timeline?.captions?.map { it.startMillis to it.text }
        ?: listOf(null to transcript.legacy.orEmpty())
}

/** 独立匹配标题与字幕，单个字幕文件不可读时保留其他有效命中。 */
internal fun findRecordingMatches(
    recordings: List<SavedRecording>, query: String,
    checkCancelled: () -> Unit = {},
    read: (SavedRecording) -> List<Pair<Long?, String>> = ::readCaptions,
): SearchResult {
    val term = query.trim()
    if (term.isEmpty()) return SearchResult(emptyList())
    val hits = mutableListOf<RecordingSearchHit>()
    var skipped = 0
    for (recording in recordings) {
        checkCancelled()
        if (recording.title.contains(term, ignoreCase = true)) hits += RecordingSearchHit(
            recording.id,
            recording.title,
            null,
            null
        )
        if (hits.size == SearchLimit) break
        try {
            for ((time, text) in read(recording)) {
                checkCancelled()
                val index = text.indexOf(term, ignoreCase = true)
                if (index >= 0) hits += RecordingSearchHit(
                    recording.id,
                    recording.title,
                    excerpt(text, index, term.length),
                    time
                )
                if (hits.size == SearchLimit) break
            }
        } catch (error: CancellationException) {
            throw error
        } catch (_: java.io.IOException) {
            skipped++
        } catch (_: IllegalStateException) {
            skipped++
        }
        if (hits.size == SearchLimit) break
    }
    return SearchResult(hits, skipped)
}

internal class RecentSearches(context: Context) {
    private val prefs = context.getSharedPreferences("recording_search", Context.MODE_PRIVATE)

    fun load() = prefs.getString("recent", "").orEmpty().split('\n').filter(String::isNotBlank)

    fun add(current: List<String>, query: String): List<String> {
        val term = query.trim()
        if (term.isEmpty()) return current
        val updated = (listOf(term) + (current - term)).take(6)
        prefs.edit().putString("recent", updated.joinToString("\n")).apply()
        return updated
    }

    // 删除确认保留到磁盘写完，失败时用户可以直接重试。
    suspend fun saveAfterDeletion(terms: List<String>): Boolean = withContext(Dispatchers.IO) {
        prefs.edit().putString("recent", terms.joinToString("\n")).commit()
    }
}
