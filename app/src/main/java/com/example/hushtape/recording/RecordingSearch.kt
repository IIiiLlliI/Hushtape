package com.example.hushtape.recording

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import com.example.hushtape.R
import com.example.hushtape.ui.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.dp
import com.example.hushtape.offline.readTranscriptDocument
import kotlinx.coroutines.*

internal data class RecordingSearchHit(val recordingId: String, val title: String, val text: String?, val startMillis: Long?)
internal fun searchContains(text: String, query: String) = query.trim().isNotEmpty() && text.contains(query.trim(), ignoreCase = true)
internal fun searchContext(text: String, query: String): String {
    val index = text.indexOf(query.trim(), ignoreCase = true).coerceAtLeast(0)
    val start = (index - 30).coerceAtLeast(0)
    val end = (index + query.trim().length + 70).coerceAtMost(text.length)
    return (if (start > 0) "…" else "") + text.substring(start, end) + if (end < text.length) "…" else ""
}
internal data class SearchResult(val hits: List<RecordingSearchHit>, val skipped: Int = 0, val loading: Boolean = false,
    val completedQuery: String? = null)

@Composable
internal fun RecordingSearch(state: RecordingState, query: String, onQuery: (String) -> Unit, onBack: () -> Unit, sourceBounds: androidx.compose.ui.geometry.Rect? = null, entrance: () -> Float = { 0f }, onOpen: (RecordingSearchHit) -> Unit) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val keyboard = androidx.compose.ui.platform.LocalSoftwareKeyboardController.current
    val prefs = remember(context) { context.getSharedPreferences("recording_search", android.content.Context.MODE_PRIVATE) }
    var recent by remember(prefs) {
        mutableStateOf(prefs.getString("recent", "").orEmpty().split('\n').filter(String::isNotBlank))
    }
    var deletingRecent by rememberSaveable { mutableStateOf<String?>(null) }
    var deleteBusy by remember { mutableStateOf(false) }
    var deleteError by remember { mutableStateOf<String?>(null) }
    val historyScope = rememberCoroutineScope()
    fun saveRecent() {
        val term = query.trim()
        if (term.isBlank()) return
        recent = (listOf(term) + recent.filterNot { it == term }).take(6)
        prefs.edit().putString("recent", recent.joinToString("\n")).apply()
    }
    val result by produceState(SearchResult(emptyList()), query, state.recordings) {
        value = SearchResult(emptyList(), loading = query.isNotBlank())
        if (query.isBlank()) return@produceState
        delay(250)
        value = withContext(Dispatchers.IO) {
            val running = currentCoroutineContext()
            findRecordingMatches(state.recordings, query, checkCancelled = { running.ensureActive() }) { recording ->
                if (recording.timelineFile.isFile) readTranscriptDocument(recording.timelineFile).timeline.captions.map { it.startMillis to it.text }
                else if (recording.transcriptFile.isFile) listOf(null to recording.transcriptFile.readText()) else emptyList()
            }
        }.copy(completedQuery = query)
    }
    val loadingProgress = remember { androidx.compose.animation.core.Animatable(0f) }
    var showLoading by remember { mutableStateOf(false) }
    LaunchedEffect(query) {
        loadingProgress.snapTo(0f)
        showLoading = query.isNotBlank()
        if (showLoading) loadingProgress.animateTo(.85f, androidx.compose.animation.core.tween(1600))
    }
    LaunchedEffect(query, result.completedQuery, result.loading) {
        if (query.isNotBlank() && result.completedQuery == query && !result.loading) {
            loadingProgress.animateTo(1f, androidx.compose.animation.core.tween(220))
            delay(100)
            showLoading = false
        }
    }
    DesignPage(Modifier.imePadding()) {
        SearchHeader(query, { onQuery(it.take(200).replace('\n', ' ')) }, onBack,
            onSearch = { saveRecent(); keyboard?.hide() }, source = sourceBounds, progress = { 1f - entrance() })
        Column(Modifier.fillMaxWidth().weight(1f).graphicsLayer {
            alpha = 1f - entrance()
            translationY = size.height * 0.35f * entrance()
        }) {
        if (query.isBlank() && recent.isNotEmpty()) {
            DesignSection("最近搜索")
            RecentSearchChips(recent, onSelect = { term -> onQuery(term); keyboard?.hide() },
                onDelete = { term -> keyboard?.hide(); deleteError = null; deletingRecent = term })
        }
        if (query.isNotBlank() && (showLoading || result.loading || result.completedQuery != query)) Box(Modifier.fillMaxWidth().height(16.dp), contentAlignment = androidx.compose.ui.Alignment.Center) {
            LinearProgressIndicator(progress = { loadingProgress.value }, modifier = Modifier.fillMaxWidth().height(3.dp),
                drawStopIndicator = {})
        }
        else if (query.isNotBlank() && result.completedQuery == query && result.hits.isEmpty()) {
            Box(Modifier.fillMaxWidth().weight(1f), contentAlignment = androidx.compose.ui.Alignment.Center) {
            Column( horizontalAlignment = androidx.compose.ui.Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Box(contentAlignment = androidx.compose.ui.Alignment.Center) {
                    DesignArt(R.drawable.proto_search_empty, 112.dp)
                    DesignArt(R.drawable.ms_search, 56.dp)
                }
                Text("没有匹配的结果", style = MaterialTheme.typography.titleMedium)
            }
            }
        } else if (query.isNotBlank()) {
            val recordings = state.recordings.associateBy { it.id }
            val categories = state.folderCatalog.folders.associateBy { it.id }
            Text("${result.hits.size} 条匹配", Modifier.padding(top = 12.dp, bottom = 8.dp), style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
            LazyColumn(Modifier.weight(1f).expandedListViewport(), contentPadding = PaddingValues(horizontal = 16.dp, vertical = 4.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                items(result.hits) { hit ->
                    val category = categories[state.folderCatalog.assignments[hit.recordingId]]?.title ?: "未分类"
                    val subtitle = hit.text ?: recordings[hit.recordingId]?.let { "${shortDuration(it.durationMillis)} · $category" }
                    DesignRow(hit.title, subtitle, R.drawable.ms_audio_file,
                        onClick = { saveRecent(); keyboard?.hide(); onOpen(hit) })
                }
            }
        }
        if (result.skipped > 0) Text("${result.skipped} 条录音的字幕无法读取，标题搜索仍可用")
        if (result.hits.size >= 500) Text("显示前 500 项，请缩小搜索范围")
        }
    }
    deletingRecent?.let { term ->
        DesignSheet(onDismiss = { if (!deleteBusy) deletingRecent = null }, busy = deleteBusy, showHandle = false) {
            DesignConfirmationContent("删除最近搜索？", "删除“$term”这条搜索记录，不影响录音文件。", "删除记录", R.drawable.ms_delete,
                busy = deleteBusy, error = deleteError, onDismiss = { deletingRecent = null }, onConfirm = {
                    deleteBusy = true
                    val next = recent.filterNot { it == term }
                    historyScope.launch {
                        try {
                            if (withContext(Dispatchers.IO) { prefs.edit().putString("recent", next.joinToString("\n")).commit() }) {
                                recent = next; deletingRecent = null
                            } else deleteError = "删除失败，请重试"
                        } finally { deleteBusy = false }
                    }
                })
        }
    }

}

internal fun findRecordingMatches(
    recordings: List<SavedRecording>, query: String,
    checkCancelled: () -> Unit = {},
    read: (SavedRecording) -> List<Pair<Long?, String>>,
): SearchResult {
    if (query.isBlank()) return SearchResult(emptyList())
    val hits = mutableListOf<RecordingSearchHit>()
    var skipped = 0
    for (recording in recordings) {
        checkCancelled()
        if (searchContains(recording.title, query)) hits += RecordingSearchHit(recording.id, recording.title, null, null)
        try {
            for ((time, text) in read(recording)) {
                checkCancelled()
                if (searchContains(text, query)) hits += RecordingSearchHit(recording.id, recording.title, searchContext(text, query), time)
                if (hits.size >= 500) break
            }
        } catch (error: CancellationException) { throw error }
        catch (_: java.io.IOException) { skipped++ }
        catch (_: IllegalStateException) { skipped++ }
        if (hits.size >= 500) break
    }
    return SearchResult(hits.take(500), skipped)
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun RecentSearchChips(terms: List<String>, onSelect: (String) -> Unit, onDelete: (String) -> Unit) {
    FlowRow(Modifier.fillMaxWidth().padding(top = 8.dp, bottom = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        terms.forEach { term -> key(term) { DesignCategoryChip(term, { onSelect(term) }, { onDelete(term) }) } }
    }
}
