package com.example.hushtape.feature

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.example.hushtape.R
import com.example.hushtape.offline.TranscriptionQueue
import com.example.hushtape.offline.batchCandidates
import com.example.hushtape.recording.storage.SavedRecording
import com.example.hushtape.ui.components.CheckRow
import com.example.hushtape.ui.components.EmptyState
import com.example.hushtape.ui.components.HeaderAction
import com.example.hushtape.ui.components.InlineMessage
import com.example.hushtape.ui.components.PageHeader
import com.example.hushtape.ui.components.PageLayout
import com.example.hushtape.ui.components.SectionTitle
import com.example.hushtape.ui.components.SelectionBar
import com.example.hushtape.ui.components.expandedListViewport

/** 导出保留录音库顺序，批量转写只展示尚未处理的录音。 */
@Composable
internal fun RecordingSelectionScreen(
    recordings: List<SavedRecording>,
    selected: List<String>,
    onSelection: (List<String>) -> Unit,
    onBack: () -> Unit,
    transcribe: Boolean,
    onConfirm: (List<String>) -> Unit
) {
    val queue by TranscriptionQueue.state.collectAsState()
    val candidates = remember(recordings, queue.jobs, transcribe) {
        if (transcribe) batchCandidates(recordings, queue) else recordings
    }
    val jobs = remember(queue.jobs, transcribe) {
        if (transcribe) emptyMap() else queue.jobs.associate { it.recordingId to it.status }
    }
    val ids = remember(candidates) { candidates.mapTo(linkedSetOf()) { it.id } }
    val valid = selected.intersect(ids)
    val title = when {
        transcribe -> "批量转写"
        valid.isEmpty() -> "选择录音"
        else -> stringResource(R.string.export_selected_count, valid.size)
    }
    PageLayout {
        PageHeader(title, onBack) {
            HeaderAction(R.drawable.ms_done_all, "全选", enabled = candidates.isNotEmpty()) {
                onSelection(ids.toList())
            }
        }
        if (!transcribe) SectionTitle("全部录音")
        if (transcribe && queue.storageFailed) InlineMessage("队列保存失败，请重试", error = true)
        if (transcribe && candidates.isEmpty()) EmptyState("没有符合条件的录音")
        LazyColumn(
            Modifier.weight(1f).expandedListViewport(),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 4.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            items(candidates, key = { it.id }) { recording ->
                val duration = shortDuration(recording.durationMillis)
                val subtitle = if (transcribe) duration
                    else "$duration  ·  ${recordingStatus(recording, jobs[recording.id])}"
                CheckRow(recording.title, subtitle, R.drawable.ms_play_arrow, recording.id in valid) { checked ->
                    onSelection((if (checked) valid + recording.id else valid - recording.id).toList())
                }
            }
            if (!transcribe && candidates.isEmpty()) item { Text("还没有保存的录音") }
        }
        SelectionBar(
            count = valid.size,
            actionLabel = if (transcribe) "加入队列（${valid.size}）" else "导出所选 ${valid.size} 条",
            onClear = { onSelection(emptyList()) },
            onConfirm = { onConfirm(valid.toList()) },
            canConfirm = !transcribe || !queue.storageFailed
        )
        if (transcribe) Spacer(Modifier.height(12.dp))
    }
}
