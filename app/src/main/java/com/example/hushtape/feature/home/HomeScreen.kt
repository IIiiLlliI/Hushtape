package com.example.hushtape.feature.home

import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Dp
import com.example.hushtape.R
import com.example.hushtape.feature.RecordingActionsSheet
import com.example.hushtape.feature.RecordingControls
import com.example.hushtape.recording.session.RecordingPhase
import com.example.hushtape.recording.session.RecordingState
import com.example.hushtape.recording.storage.RecordingNotice
import com.example.hushtape.recording.storage.SavedRecording
import com.example.hushtape.ui.components.HeaderAction
import com.example.hushtape.ui.components.PageHeader

@Composable
internal fun HomeScreen(
    state: RecordingState,
    bottom: Dp,
    active: Boolean,
    visible: Boolean,
    message: Int,
    notificationsEnabled: Boolean,
    actions: RecordingControls,
    onNotificationSettings: () -> Unit,
    onOpen: (SavedRecording, Boolean) -> Unit,
    onLive: (String) -> Unit,
    onExport: (SavedRecording) -> Unit,
    onSearch: (Rect?) -> Unit,
    showMessage: (String) -> Unit
) {
    var folder by rememberSaveable { mutableStateOf<String?>(null) }
    var menuId by rememberSaveable { mutableStateOf<String?>(null) }
    var searchBounds by remember { mutableStateOf<Rect?>(null) }

    RecordingList(
        state = state,
        folder = folder?.takeIf { id -> state.folderCatalog.folders.any { it.id == id } },
        onFolderSelected = { folder = it },
        onRecordingActions = { menuId = it.id },
        active = active,
        bottomClearance = bottom,
        onOpen = onOpen
    ) {
        PageHeader("噤声") {
            HeaderAction(
                R.drawable.ms_search, "全库搜索", filled = true,
                modifier = Modifier.onGloballyPositioned { searchBounds = it.boundsInRoot() }
            ) { onSearch(searchBounds) }
        }
        RecorderCard(state, visible && active, actions) {
            state.sessionId?.let(onLive)
        }
        val status = message.takeIf { it != 0 }
            ?: state.notice?.messageResource()
        if (status != null) Text(stringResource(status), style = MaterialTheme.typography.bodySmall)
        if (!notificationsEnabled && state.phase == RecordingPhase.IDLE) {
            TextButton(onClick = onNotificationSettings) { Text("开启录音通知") }
        }
    }

    state.recordings.firstOrNull { it.id == menuId }?.let { recording ->
        RecordingActionsSheet(
            recording,
            onDismiss = { menuId = null },
            onExport = onExport,
            onRenamed = { showMessage("已保存名称") }
        )
    }
}

/** 将运行时提示映射为界面字符串资源，服务层不持有页面文案。 */
private fun RecordingNotice.messageResource(): Int? = when (this) {
    RecordingNotice.SAVED -> null
    RecordingNotice.MICROPHONE_UNAVAILABLE -> R.string.recording_microphone_unavailable
    RecordingNotice.INTERRUPTED_SAVED -> R.string.recording_interrupted_saved
    RecordingNotice.INTERRUPTED_LOST -> R.string.recording_interrupted_lost
    RecordingNotice.LOW_SPACE -> R.string.recording_low_space
    RecordingNotice.LOW_SPACE_SAVED -> R.string.recording_low_space_saved
    RecordingNotice.STORAGE_FAILURE -> R.string.recording_storage_failed
    RecordingNotice.TOO_SHORT -> R.string.recording_too_short
    RecordingNotice.RECOVERED -> R.string.recording_recovered
    RecordingNotice.RECOVERED_WITH_LOSS -> R.string.recording_recovered_with_loss
    RecordingNotice.UNFINALIZED -> R.string.recording_unfinalized
}
