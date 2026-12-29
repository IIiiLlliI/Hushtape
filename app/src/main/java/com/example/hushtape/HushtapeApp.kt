package com.example.hushtape

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import com.example.hushtape.feature.RecordingControls
import com.example.hushtape.navigation.AppNavigation
import com.example.hushtape.recording.playback.RecordingPlayback
import com.example.hushtape.recording.session.RecordingState
import com.example.hushtape.recording.storage.RecordingNotice
import com.example.hushtape.ui.components.AppSnackbar
import kotlinx.coroutines.launch

@Composable
internal fun HushtapeApp(
    state: RecordingState,
    message: Int,
    visible: Boolean,
    notificationsEnabled: Boolean,
    playback: RecordingPlayback,
    recordingActions: RecordingControls,
    onNotificationSettings: () -> Unit
) {
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    fun showMessage(text: String) {
        scope.launch { snackbar.showSnackbar(text, duration = SnackbarDuration.Short) }
    }

    LaunchedEffect(state.notice, state.sessionId) {
        if (state.notice == RecordingNotice.SAVED) showMessage("已保存本次录音")
    }

    Scaffold(snackbarHost = { AppSnackbar(snackbar) }) { insets ->
        // 页面自行处理底部导航区，顶部状态栏在此统一避让。
        val top = PaddingValues(top = insets.calculateTopPadding())
        Box(Modifier.fillMaxSize().padding(top).consumeWindowInsets(top)) {
            AppNavigation(
                state, visible, playback, recordingActions, ::showMessage,
                message, notificationsEnabled, onNotificationSettings
            )
        }
    }
}
