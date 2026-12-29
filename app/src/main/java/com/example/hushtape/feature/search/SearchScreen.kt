// 本地录音检索入口。匹配标题、正文和字幕段，结构化字幕命中携带毫秒位置，以便详情直接定位并准备播放。

package com.example.hushtape.feature.search

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.dp
import com.example.hushtape.R
import com.example.hushtape.feature.shortDuration
import com.example.hushtape.recording.session.RecordingState
import com.example.hushtape.recording.storage.RecentSearches
import com.example.hushtape.recording.storage.RecordingSearchHit
import com.example.hushtape.recording.storage.SearchLimit
import com.example.hushtape.recording.storage.SearchResult
import com.example.hushtape.recording.storage.findRecordingMatches
import com.example.hushtape.ui.components.AppBottomSheet
import com.example.hushtape.ui.components.AppIcon
import com.example.hushtape.ui.components.CategoryChip
import com.example.hushtape.ui.components.ConfirmationContent
import com.example.hushtape.ui.components.ListRow
import com.example.hushtape.ui.components.PageLayout
import com.example.hushtape.ui.components.SectionTitle
import com.example.hushtape.ui.components.expandedListViewport
import kotlinx.coroutines.*

/**
 * 搜索页组合输入栏、最近查询和命中列表。页面负责查询生命周期与录音详情跳转。
 *
 * SearchHeader 持有输入焦点，查询文字随页面保存。标题和字幕命中共用 ListRow，
 * 只有带时间轴的字幕命中能够向详情页传递精确播放位置。
 */
@Composable
internal fun SearchScreen(
    state: RecordingState,
    onBack: () -> Unit,
    sourceBounds: androidx.compose.ui.geometry.Rect?,
    entrance: () -> Float,
    onOpen: (RecordingSearchHit) -> Unit
) {
    var query by rememberSaveable { mutableStateOf("") }
    val context = androidx.compose.ui.platform.LocalContext.current
    val keyboard = androidx.compose.ui.platform.LocalSoftwareKeyboardController.current
    val history = remember(context) { RecentSearches(context) }
    var recent by remember(history) { mutableStateOf(history.load()) }
    var deletingRecent by rememberSaveable { mutableStateOf<String?>(null) }
    var deleteBusy by remember { mutableStateOf(false) }
    var deleteError by remember { mutableStateOf<String?>(null) }
    val historyScope = rememberCoroutineScope()
    fun saveRecent() {
        recent = history.add(recent, query)
    }

    val progress = remember { Animatable(0f) }
    val result = produceState<SearchResult?>(null, query, state.recordings) {
        value = null
        if (query.isBlank()) return@produceState
        progress.snapTo(0f)
        val waiting = launch { progress.animateTo(.85f, tween(1600)) }
        delay(250)
        val matches = withContext(Dispatchers.IO) {
            findRecordingMatches(state.recordings, query, checkCancelled = coroutineContext::ensureActive)
        }
        waiting.cancel()
        progress.animateTo(1f, tween(220))
        delay(100)
        value = matches
    }
    val matches = result.value
    PageLayout(Modifier.imePadding()) {
        // 输入栏复用首页搜索按钮的边界。根页面入场值从 1 降至 0，标题栏使用反向进度。
        SearchHeader(
            query,
            { query = it.take(200).replace('\n', ' ') },
            onBack,
            onSearch = { saveRecent(); keyboard?.hide() },
            source = sourceBounds,
            progress = { 1f - entrance() })
        // 结果区与输入栏分开变换，避免标题栏的起点受到正文位移影响。
        Column(Modifier.fillMaxWidth().weight(1f).graphicsLayer {
            alpha = 1f - entrance()
            translationY = size.height * 0.35f * entrance()
        }) {
            // 最近记录只在空查询下显示，选择词条复用正常检索流程。
            if (query.isBlank() && recent.isNotEmpty()) {
                SectionTitle("最近搜索")
                RecentSearchChips(
                    recent, onSelect = { term -> query = term; keyboard?.hide() },
                    onDelete = { term ->
                        keyboard?.hide(); deleteError = null; deletingRecent = term
                    })
            }
            if (query.isNotBlank() && matches == null) Box(
                Modifier.fillMaxWidth().height(16.dp),
                contentAlignment = androidx.compose.ui.Alignment.Center
            ) {
                LinearProgressIndicator(
                    progress = { progress.value },
                    modifier = Modifier.fillMaxWidth().height(3.dp),
                    drawStopIndicator = {})
            }
            // 空结果依赖当前查询已完成，不能把尚未返回的结果显示成无匹配。
            else if (query.isNotBlank() && matches != null && matches.hits.isEmpty()) {
                Box(
                    Modifier.fillMaxWidth().weight(1f),
                    contentAlignment = androidx.compose.ui.Alignment.Center
                ) {
                    Column(
                        horizontalAlignment = androidx.compose.ui.Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Box(contentAlignment = androidx.compose.ui.Alignment.Center) {
                            AppIcon(R.drawable.proto_search_empty, 112.dp)
                            AppIcon(R.drawable.ms_search, 56.dp)
                        }
                        Text("没有匹配的结果", style = MaterialTheme.typography.titleMedium)
                    }
                }
            } else if (query.isNotBlank() && matches != null) {
                // 用最新录音和分类快照补齐行信息，避免在每条结果中重复遍历全部录音。
                val recordings = state.recordings.associateBy { it.id }
                val categories = state.folderCatalog.folders.associateBy { it.id }
                Text(
                    "${matches.hits.size} 条匹配",
                    Modifier.padding(top = 12.dp, bottom = 8.dp),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                LazyColumn(
                    Modifier.weight(1f).expandedListViewport(),
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 4.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    items(matches.hits) { hit ->
                        val category =
                            categories[state.folderCatalog.assignments[hit.recordingId]]?.title
                                ?: "未分类"
                        // 字幕命中优先展示匹配上下文，标题命中使用录音时长和分类说明。
                        val subtitle = hit.text
                            ?: recordings[hit.recordingId]?.let { "${shortDuration(it.durationMillis)} · $category" }
                        ListRow(
                            hit.title, subtitle, R.drawable.ms_audio_file,
                            onClick = { saveRecent(); keyboard?.hide(); onOpen(hit) })
                    }
                }
            }
            if (matches != null && matches.skipped > 0) Text("${matches.skipped} 条录音的字幕无法读取，标题搜索仍可用")
            if (matches?.hits?.size == SearchLimit) Text("显示前 $SearchLimit 项，请缩小搜索范围")
        }
    }
    // 删除范围仅限最近搜索记录，确认窗与录音删除操作独立。
    deletingRecent?.let { term ->
        AppBottomSheet(
            onDismiss = { deletingRecent = null },
            busy = deleteBusy,
            showHandle = false
        ) {
            ConfirmationContent(
                "删除最近搜索？",
                "删除“$term”这条搜索记录，不影响录音文件。",
                "删除记录",
                R.drawable.ms_delete,
                busy = deleteBusy,
                error = deleteError,
                onDismiss = { deletingRecent = null },
                onConfirm = {
                    deleteBusy = true
                    val next = recent - term
                    historyScope.launch {
                        try {
                            if (history.saveAfterDeletion(next)) {
                                recent = next; deletingRecent = null
                            } else deleteError = "删除失败，请重试"
                        } finally {
                            deleteBusy = false
                        }
                    }
                })
        }
    }

}

/** 最近搜索词入口，点击后交由搜索页复用正常查询流程。 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun RecentSearchChips(
    terms: List<String>,
    onSelect: (String) -> Unit,
    onDelete: (String) -> Unit
) {
    FlowRow(
        Modifier.fillMaxWidth().padding(top = 8.dp, bottom = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        terms.forEach { term ->
            key(term) {
                CategoryChip(
                    term,
                    { onSelect(term) },
                    { onDelete(term) })
            }
        }
    }
}
