package com.example.hushtape.offline

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.example.hushtape.R
import com.example.hushtape.recording.RecordingState
import com.example.hushtape.recording.shortDuration
import com.example.hushtape.ui.*

@Composable
internal fun BatchTranscriptionPage(recordings: RecordingState, onBack: () -> Unit, onAdded: (Int) -> Unit) {
    val queue by TranscriptionQueue.state.collectAsState()
    val candidates = batchCandidates(recordings.recordings, queue)
    var selected by rememberSaveable { mutableStateOf(arrayListOf<String>()) }
    val valid = candidates.filter { it.id in selected }.map { it.id }.toSet()
    DesignPage {
        DesignHeader("批量转写", onBack) {
            DesignHeaderAction(R.drawable.ms_done_all, "全选", enabled = candidates.isNotEmpty()) {
                selected = ArrayList(candidates.map { it.id })
            }
        }
        if (queue.storageFailed) DesignMessage("队列保存失败，请重试", error = true)
        if (candidates.isEmpty()) DesignEmptyState("没有符合条件的录音")
        LazyColumn(Modifier.weight(1f).expandedListViewport(), contentPadding = PaddingValues(horizontal = 16.dp, vertical = 4.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            items(candidates, key = { it.id }) { recording ->
                DesignCheckRow(recording.title, shortDuration(recording.durationMillis), R.drawable.ms_play_arrow,
                    checked = recording.id in valid, highlightSelection = false) { checked ->
                    selected = ArrayList(if (checked) valid + recording.id else valid - recording.id)
                }
            }
        }
        Row(Modifier.fillMaxWidth().padding(bottom = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            DesignSecondaryAction(onClick = { selected = arrayListOf() }, enabled = valid.isNotEmpty()) { Text("清空") }
            DesignPrimaryAction(enabled = valid.isNotEmpty() && !queue.storageFailed, modifier = Modifier.weight(1f),
                onClick = { onAdded(TranscriptionQueue.enqueueBatch(valid)) }) { Text("加入队列（${valid.size}）") }
        }
    }
}
