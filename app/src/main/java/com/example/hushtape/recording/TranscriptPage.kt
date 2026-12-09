package com.example.hushtape.recording

import androidx.compose.foundation.interaction.DragInteraction
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.hushtape.offline.CaptionPlaybackIndex
import com.example.hushtape.offline.TranscriptDocument
import com.example.hushtape.ui.DesignSection

internal data class TranscriptDisplay(val revision: Long, val document: TranscriptDocument? = null, val legacy: String? = null)

@Composable
internal fun TranscriptPage(display: TranscriptDisplay?, playback: RecordingPlayback,
    playbackAllowed: Boolean, visible: Boolean, list: LazyListState, follow: Boolean,
    onFollow: (Boolean) -> Unit, onRetranscribe: () -> Unit) {
    val document = display?.document
    val captions = document?.timeline?.captions.orEmpty()
    val index = remember(captions) { CaptionPlaybackIndex(captions) }
    val active = index.activeAt(playback.state.positionMillis)
    val setFollow by rememberUpdatedState(onFollow)
    LaunchedEffect(list) {
        list.interactionSource.interactions.collect { if (it is DragInteraction.Start) setFollow(false) }
    }
    LaunchedEffect(visible, follow, active, captions) {
        if (!visible || !follow || active < 0) return@LaunchedEffect
        val layout = list.layoutInfo
        val fullyVisible = layout.visibleItemsInfo.any {
            it.index == active && it.offset >= layout.viewportStartOffset &&
                it.offset + it.size <= layout.viewportEndOffset
        }
        if (!fullyVisible) list.scrollToItem(active)
    }
    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(3.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.weight(1f)) { DesignSection("转写文本") }
            if (!follow) TextButton(onClick = { onFollow(true) }) { Text("恢复跟随") }
            TextButton(onClick = onRetranscribe) { Text("重新转写") }
        }
        Text("自动转写和说话人识别可能有误", color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 11.sp)
        LazyColumn(state = list, modifier = Modifier.weight(1f), contentPadding = PaddingValues(top = 6.dp, bottom = 14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (captions.isEmpty()) item {
                Text(display?.legacy?.takeUnless(String::isBlank) ?: "转写完成，未识别到可转写的语音。")
            }
            itemsIndexed(captions) { position, caption ->
                val highlighted = active == position
                Surface(onClick = { playback.seek(caption.startMillis) }, enabled = playbackAllowed && playback.state.ready,
                    shape = androidx.compose.foundation.shape.RoundedCornerShape(31.dp),
                    color = if (highlighted) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surface,
                    modifier = Modifier.fillMaxWidth().semantics { selected = highlighted }) {
                    Column(Modifier.padding(horizontal = 16.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text(shortDuration(caption.startMillis), color = MaterialTheme.colorScheme.primary, fontSize = 11.sp)
                            caption.speaker?.let { speaker ->
                                Text(document?.names?.get(speaker) ?: "说话人 ${speaker + 1}", fontSize = 11.sp,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                        Text(caption.text, fontSize = 14.sp, lineHeight = 20.sp)
                    }
                }
            }
        }
    }
}
