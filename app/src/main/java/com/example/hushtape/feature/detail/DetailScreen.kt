package com.example.hushtape.feature.detail

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.example.hushtape.R
import com.example.hushtape.feature.RecordingActionsSheet
import com.example.hushtape.feature.recordingDate
import com.example.hushtape.feature.transcription.CancelTranscriptionSheet
import com.example.hushtape.offline.TranscriptionQueue
import com.example.hushtape.recording.playback.RecordingPlayback
import com.example.hushtape.recording.playback.playbackSpeeds
import com.example.hushtape.recording.playback.readSavedWaveform
import com.example.hushtape.recording.session.RecordingState
import com.example.hushtape.recording.storage.RecordingTranscript
import com.example.hushtape.recording.storage.SavedRecording
import com.example.hushtape.recording.storage.readTranscript
import com.example.hushtape.ui.components.AppSnackbar
import com.example.hushtape.ui.components.CollapsingDetailPage
import com.example.hushtape.ui.components.ConfirmationSheet
import com.example.hushtape.ui.components.HeaderAction
import com.example.hushtape.ui.components.PageHeader
import com.example.hushtape.ui.components.SectionTitle
import com.example.hushtape.ui.components.SingleChoiceSheet
import com.example.hushtape.ui.components.expandedListViewport
import com.example.hushtape.ui.motion.LocalDetailContentExtent
import com.example.hushtape.ui.motion.unclippedVerticalScroll
import java.io.IOException
import kotlinx.coroutines.*

private enum class DetailDialog { Actions, Speed, Retranscribe, Cancel }

/**
 * 已保存录音详情。音频页与文本页共享播放器、书签和转写任务，页签切换保留播放进度。
 *
 * CollapsingDetailPage 固定标题、AudioTextTabs 和 PlaybackPanel 的相对位置。
 * HorizontalPager 的音频页显示标记，文本页按任务状态显示字幕或转写控制。
 * @param initialText 创建分页器时是否选中文本页。
 * @param initialPosition 搜索结果在原音中的起始毫秒数，未指定时沿用播放器恢复位置。
 */
@Composable
internal fun DetailScreen(
    state: RecordingState, saved: SavedRecording, visible: Boolean,
    playback: RecordingPlayback, onBack: () -> Unit,
    onExport: (SavedRecording) -> Unit, onShowTasks: () -> Unit, initialText: Boolean,
    initialPosition: Long?
) {
    val scope = rememberCoroutineScope()
    // initialText 只决定分页器首次创建时的位置，后续切页由 AudioTextTabs 和正文手势共同驱动。
    val pager = rememberPagerState(initialPage = if (initialText) 1 else 0) { 2 }
    val bookmarks = rememberBookmarkEditor(saved.id)
    var dialog by rememberSaveable(saved.id) { mutableStateOf<DetailDialog?>(null) }
    // 正在实际收音或保存时暂停回放。录音暂停允许听已有文件，判断同时提供给波形和播放控件。
    val playbackAllowed = state.phase.allowsAudioProcessing
    // 播放器按录音 ID 绑定到整个详情，切音频／文本页不重新打开文件；录音 ID 改变或详情销毁才释放。
    DisposableEffect(saved.id, playback) {
        playback.open(saved)
        onDispose { playback.close() }
    }
    // 隐藏或不再允许回放时暂停。100 ms 轮询只在可见并播放时维持，供字幕高亮和波形游标使用。
    LaunchedEffect(visible, playbackAllowed, playback.state.playing) {
        if (!playbackAllowed || !visible) playback.pause()
        while (visible && playbackAllowed && playback.state.playing) {
            playback.refresh()
            delay(100)
        }
    }
    // 优先解码播放头附近，后台线程逐块计算幅度。
    val envelope by produceState<List<Float>>(emptyList(), saved.id, playbackAllowed) {
        value = emptyList()
        if (!playbackAllowed) return@produceState
        val position = initialPosition ?: playback.state.positionMillis
        try {
            value = withContext(Dispatchers.IO) {
                readSavedWaveform(saved, position) { partial -> withContext(Dispatchers.Main) { value = partial } }
            }
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            // 解码器或文件读取失败时保留已显示的部分，回放仍可使用。
            if (error !is IOException && error !is RuntimeException) throw error
            android.util.Log.w("DetailScreen", "Could not decode waveform", error)
        }
    }
    // 通过字幕 revision 触发重新读盘，切换页签不触发整份重载。优先读含时间轴的新文档，兼容旧文本。
    val transcript by produceState<RecordingTranscript?>(null, saved.id, saved.transcriptRevision) {
        value = withContext(Dispatchers.IO) {
            try {
                saved.readTranscript()
            } catch (_: IOException) {
                null
            } catch (_: IllegalStateException) {
                null
            }
        }
    }
    val notices = remember { SnackbarHostState() }
    fun message(text: String) {
        scope.launch { notices.showSnackbar(text, duration = SnackbarDuration.Short) }
    }
    Box(Modifier.fillMaxSize()) {
        // 标题、页签和回放面板共用折叠头部，切换正文时保留音频源和播放控制。
        CollapsingDetailPage(pageKey = pager.currentPage, header = {
            PageHeader(saved.title, onBack) {
                HeaderAction(R.drawable.ms_more_vert, "录音操作") { dialog = DetailDialog.Actions }
            }
            AudioTextTabs(pager)
            val category =
                state.folderCatalog.folders.firstOrNull { it.id == state.folderCatalog.assignments[saved.id] }?.title
                    ?: "未分类"
            Text(
                "${recordingDate(saved.createdAt)}  ·  $category  ·  M4A",
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                style = MaterialTheme.typography.bodySmall
            )
            PlaybackPanel(
                playback, playbackAllowed, envelope,
                onSpeed = { dialog = DetailDialog.Speed },
                onMark = { bookmarks.add(playback.state.positionMillis) },
                canMark = bookmarks.ready && !bookmarks.busy,
                onBlocked = { message("请先暂停当前录音") }
            )
        }) {
            val contentExtent = LocalDetailContentExtent.current
            HorizontalPager(
                state = pager,
                modifier = Modifier.weight(1f).expandedListViewport(),
                pageSpacing = 20.dp,
                verticalAlignment = Alignment.Top
            ) { page ->
                // 只让当前页向折叠详情报告实际正文高度。相邻预构建页可能比当前页高，不能用来决定头部能收起多少。
                val pageExtent: (Int) -> Unit =
                    if (page == pager.currentPage) contentExtent else { _ -> }
                CompositionLocalProvider(LocalDetailContentExtent provides pageExtent) {
                    if (page == 0) {
                        Column(
                            Modifier.fillMaxSize().unclippedVerticalScroll()
                                .padding(start = 16.dp, end = 16.dp, top = 14.dp, bottom = 10.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            SectionTitle("时间标记")
                            // 成品录音的标记可以跳转播放头。录音占用音频设备时，标记仍可查看。
                            BookmarkRows(
                                bookmarks,
                                seek = { if (playbackAllowed) playback.seek(it) })
                        }
                    } else {
                        TranscriptPage(
                            saved, transcript, playback, playbackAllowed, visible && pager.currentPage == 1,
                            initialPosition, onLocated = { message("已定位到搜索结果") },
                            onShowTasks = onShowTasks, onCancel = { dialog = DetailDialog.Cancel },
                            onRetranscribe = { dialog = DetailDialog.Retranscribe }
                        )
                    }
                }
            }
        }

        AppSnackbar(notices, Modifier.align(Alignment.BottomCenter))
    }

    when (dialog) {
        DetailDialog.Speed -> SingleChoiceSheet(
            title = "播放倍速",
            options = playbackSpeeds,
            selected = playback.state.speed,
            art = R.drawable.ms_speed,
            label = ::speedLabel,
            onDismiss = { dialog = null },
            onSelect = playback::setSpeed
        )
        DetailDialog.Actions -> RecordingActionsSheet(
            saved, onDismiss = { dialog = null }, onExport = onExport, onDeleted = onBack,
            onRenamed = { message("已保存名称") }
        )
        DetailDialog.Retranscribe -> ConfirmationSheet(
            "重新转写这条录音？",
            "完成后才替换旧字幕。取消或失败会保留旧字幕，时间标记也会保留。",
            "加入转写队列", art = R.drawable.ms_subtitles, onDismiss = { dialog = null }
        ) {
            dialog = null
            TranscriptionQueue.enqueue(saved.id)
        }
        DetailDialog.Cancel -> CancelTranscriptionSheet(onDismiss = { dialog = null }) {
            dialog = null
            TranscriptionQueue.cancel(saved.id)
        }
        null -> Unit
    }
}
