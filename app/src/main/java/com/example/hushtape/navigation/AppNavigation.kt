package com.example.hushtape.navigation

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.navigation3.runtime.NavEntry
import androidx.navigation3.runtime.NavKey
import androidx.navigation3.runtime.rememberNavBackStack
import androidx.navigation3.ui.NavDisplay
import com.example.hushtape.feature.RecordingControls
import com.example.hushtape.feature.RecordingSelectionScreen
import com.example.hushtape.feature.detail.DetailScreen
import com.example.hushtape.feature.detail.LiveRecordingScreen
import com.example.hushtape.feature.export.ExportScreen
import com.example.hushtape.feature.home.HomeScreen
import com.example.hushtape.feature.search.SearchScreen
import com.example.hushtape.feature.settings.ModelScreen
import com.example.hushtape.feature.settings.NotificationIconScreen
import com.example.hushtape.feature.settings.NotificationScreen
import com.example.hushtape.feature.transcription.TasksScreen
import com.example.hushtape.offline.TranscriptionQueue
import com.example.hushtape.offline.models.AsrModel
import com.example.hushtape.recording.playback.RecordingPlayback
import com.example.hushtape.recording.session.RecordingState
import com.example.hushtape.ui.motion.elasticVerticalOverscroll

@Composable
internal fun AppNavigation(
    state: RecordingState,
    visible: Boolean,
    playback: RecordingPlayback,
    actions: RecordingControls,
    showMessage: (String) -> Unit,
    message: Int,
    notificationsEnabled: Boolean,
    onNotificationSettings: () -> Unit
) {
    val stack = rememberNavBackStack(Main)
    var searchOrigin by remember { mutableStateOf<Rect?>(null) }
    var noticeIcon by rememberSaveable { mutableStateOf<String?>(null) }
    // NavEntry 可以在路由不变时复用。让页面在组合时读取最新的会话和宿主状态。
    val recording by rememberUpdatedState(state)
    val hostVisible by rememberUpdatedState(visible)
    val hostMessage by rememberUpdatedState(message)
    val notificationsAllowed by rememberUpdatedState(notificationsEnabled)

    NavDisplay(
        backStack = stack,
        transitionSpec = { pushTransition() },
        popTransitionSpec = { popTransition() },
        predictivePopTransitionSpec = { popTransition() },
        entryProvider = { key ->
            val route = key as Route
            NavEntry<NavKey>(key, metadata = entranceFor(route)) {
                val active = stack.lastOrNull() == route
                fun back() {
                    if (stack.lastOrNull() == route && stack.size > 1) stack.removeAt(stack.lastIndex)
                }
                fun navigate(next: Route) {
                    if (stack.lastOrNull() != route) return
                    if (next == NoticeSettings) noticeIcon = null
                    stack.add(next)
                }

                val page = when (route) {
                    Main -> Modifier
                    is Tasks -> Modifier.windowInsetsPadding(WindowInsets.navigationBars)
                    else -> Modifier.elasticVerticalOverscroll(active)
                        .windowInsetsPadding(WindowInsets.navigationBars)
                }

                Box(
                    Modifier.fillMaxSize()
                        .backMotion(active, removed = route !in stack)
                        .background(MaterialTheme.colorScheme.background)
                        .then(page)
                        .blockInputUnless(active)
                ) {
                    when (route) {
                        Main -> MainScreen(recording, active, ::navigate) { bottom, selected ->
                            HomeScreen(
                                recording, bottom, selected, hostVisible, hostMessage, notificationsAllowed,
                                actions, onNotificationSettings,
                                onOpen = { recording, text -> navigate(Detail(recording.id, text)) },
                                onLive = { navigate(Live(it)) },
                                onExport = { navigate(Export(listOf(it.id))) },
                                onSearch = { bounds ->
                                    searchOrigin = bounds
                                    navigate(Search)
                                },
                                showMessage = showMessage
                            )
                        }
                        Search -> {
                            val entrance = searchEntrance()
                            SearchScreen(recording, ::back, searchOrigin, { entrance.value }) {
                                navigate(Detail(it.recordingId, it.text != null, it.startMillis))
                            }
                        }
                        is Live -> {
                            if (recording.sessionId == route.sessionId) {
                                LiveRecordingScreen(route.sessionId, recording, hostVisible && active, actions, ::back)
                            } else if (recording.ready) LaunchedEffect(active) { back() }
                        }
                        is Detail -> {
                            val saved = recording.recordings.firstOrNull { it.id == route.id }
                            if (saved != null) {
                                DetailScreen(
                                    recording, saved, hostVisible && active, playback, ::back,
                                    onExport = { navigate(Export(listOf(it.id))) },
                                    onShowTasks = { navigate(Tasks(route.id)) },
                                    initialText = route.showText,
                                    initialPosition = route.positionMillis
                                )
                            } else if (recording.ready) LaunchedEffect(active) { back() }
                        }
                        is Tasks -> TasksScreen(
                            recording, route.recordingId, onBack = ::back, active = active,
                            onBatch = { navigate(Batch) }
                        ) { id ->
                            if (stack.lastOrNull() == route) stack.openTaskResult(id)
                        }
                        Models -> ModelScreen(::back, onOpenModel = { navigate(ModelDetail(it.id)) })
                        is ModelDetail -> {
                            val model = AsrModel.fromId(route.modelId)
                            if (model == null) LaunchedEffect(active) { back() }
                            else ModelScreen(::back, model, onModelSelected = {
                                back()
                                showMessage("已切换为 ${model.displayName}")
                            })
                        }
                        NoticeSettings -> NotificationScreen(
                            noticeIcon, ::back, onIcons = { navigate(NoticeIcons) },
                            onSaved = { showMessage("通知设置已保存") }
                        )
                        NoticeIcons -> NotificationIconScreen(noticeIcon, ::back) {
                            noticeIcon = it
                            back()
                        }
                        Selection, Batch -> {
                            var selected by rememberSaveable { mutableStateOf(listOf<String>()) }
                            RecordingSelectionScreen(
                                recording.recordings, selected, { selected = it }, ::back, transcribe = route == Batch
                            ) { ids ->
                                if (route == Selection) navigate(Export(ids))
                                else {
                                    val added = TranscriptionQueue.enqueueBatch(ids.toSet())
                                    back()
                                    showMessage(if (added > 0) "已加入转写队列 · $added 条" else "没有录音加入队列")
                                }
                            }
                        }
                        is Export -> {
                            val ids = remember(route) { route.ids.toSet() }
                            ExportScreen(recording.recordings.filter { it.id in ids }, ::back)
                        }
                    }
                }
            }
        }
    )
}
