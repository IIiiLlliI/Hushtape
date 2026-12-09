package com.example.hushtape.recording

import android.os.SystemClock
import androidx.activity.compose.PredictiveBackHandler
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.clickable
import androidx.compose.foundation.background
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.updateTransition
import androidx.compose.animation.core.animateFloat
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntOffset
import kotlin.math.roundToInt
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.flow.first
import com.example.hushtape.ui.theme.HushtapeMotion
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.hushtape.R
import com.example.hushtape.export.RecordingExportDialog
import com.example.hushtape.offline.*
import com.example.hushtape.ui.*
import kotlinx.coroutines.delay
import java.util.Locale

internal class RecordingControlsActions(val start: () -> Unit, val pause: () -> Unit,
    val resume: () -> Unit, val end: () -> Unit)

@Composable
internal fun RecordingApp(state: RecordingState, message: Int, visible: Boolean, notificationsEnabled: Boolean,
    playback: RecordingPlayback, recordingActions: RecordingControlsActions, onNotificationSettings: () -> Unit) {
    var tab by rememberSaveable { mutableIntStateOf(0) }
    var destination by rememberSaveable { mutableStateOf("main") }
    var returnTo by rememberSaveable { mutableStateOf("main") }
    var exportReturn by rememberSaveable { mutableStateOf("main") }
    var batchReturn by rememberSaveable { mutableStateOf("main") }
    var folder by rememberSaveable { mutableStateOf<String?>(null) }
    var detail by rememberSaveable { mutableStateOf<String?>(null) }
    var focusTask by rememberSaveable { mutableStateOf<String?>(null) }
    var initialText by rememberSaveable { mutableStateOf(false) }
    var initialPosition by rememberSaveable { mutableStateOf<Long?>(null) }
    var query by rememberSaveable { mutableStateOf("") }
    var searchOrigin by remember { mutableStateOf<Rect?>(null) }
    var detailModel by rememberSaveable { mutableStateOf<AsrModel?>(null) }
    var noticeIcon by rememberSaveable { mutableStateOf<String?>(null) }
    var selectionIds by rememberSaveable { mutableStateOf(arrayListOf<String>()) }
    var exportIds by rememberSaveable { mutableStateOf(arrayListOf<String>()) }
    var actionRecordingId by rememberSaveable { mutableStateOf<String?>(null) }
    val snackbar = remember { SnackbarHostState() }
    val pageStates = rememberSaveableStateHolder()
    val scope = rememberCoroutineScope()
    val taskLoadMore = remember { kotlinx.coroutines.flow.MutableSharedFlow<Unit>(extraBufferCapacity = 1) }
    val backProgress = remember { Animatable(0f) }
    var returning by remember { mutableStateOf(false) }
    var recorderReturn by remember { mutableIntStateOf(0) }
    var firstPage by remember { mutableStateOf(true) }
    var navigatingBack by remember { mutableStateOf(false) }
    var gestureDeparture by remember { mutableStateOf(false) }
    val page = if (destination == "main") "main:$tab" else destination
    val livePage = destination == "detail" && detail?.startsWith("live:") == true
    val entrance = remember(page) { Animatable(if (firstPage || destination == "main" || returning) 0f else 1f) }
    val departure = remember(page) { Animatable(0f) }
    LaunchedEffect(page) {
        firstPage = false
        backProgress.snapTo(0f)
        if (entrance.value != 0f) entrance.animateTo(0f, tween(HushtapeMotion.PageMillis))
    }

    fun open(id: String, from: String, text: Boolean = false, time: Long? = null) {
        returning = false
        detail = id
        returnTo = from
        initialText = text
        initialPosition = time
        destination = "detail"
    }
    LaunchedEffect(state.notice, state.sessionId) {
        if (state.sessionId == null && destination == "detail" && detail?.startsWith("live:") == true) destination = "main"
        if (state.notice == RecordingNotice.SAVED) snackbar.showSnackbar("已保存本次录音", duration = SnackbarDuration.Short)
    }
    fun navigateBack(fromGesture: Boolean) {
        if (navigatingBack) return
        val target = when (destination) {
            "detail" -> returnTo
            "task-focus" -> "detail"
            "export" -> exportReturn
            "batch" -> batchReturn
            "notification-icons" -> "notification-settings"
            "model-detail" -> "models"
            else -> "main"
        }
        navigatingBack = true
        gestureDeparture = fromGesture
        scope.launch {
            try {
                // Keep the current page alive until its exit finishes (including the audio player).
                // Gesture feedback stays in backProgress. Departure is a separate
                // continuation, so committing never restarts the scale at 1.
                departure.snapTo(0f)
                departure.animateTo(1f, tween(HushtapeMotion.PageMillis))
                if (livePage) recorderReturn++
                returning = true
                destination = target
            } finally {
                navigatingBack = false
            }
        }
    }
    fun back() = navigateBack(false)
    PredictiveBackHandler(enabled = destination != "main" || tab != 0) { events ->
        try {
            events.collect { backProgress.snapTo(it.progress) }
            if (page == (if (destination == "main") "main:$tab" else destination)) {
                if (destination != "main") navigateBack(fromGesture = true) else {
                    returning = true
                    tab = 0
                }
            }
        } catch (cancelled: CancellationException) {
            scope.launch { backProgress.animateTo(0f, spring(dampingRatio = 1f)) }
            throw cancelled
        }
    }

    // Ancestors remain composed at stable keys; only the completed outgoing layer is removed.
    fun layers(route: String): List<String> = when (route) {
        "main" -> listOf("main")
        "detail" -> (if (returnTo == "search") listOf("main", "search") else listOf("main")) + "detail"
        "task-focus" -> layers("detail") + "task-focus"
        "batch" -> layers(batchReturn) + "batch"
        "export" -> layers(exportReturn) + "export"
        "model-detail" -> listOf("main", "models", "model-detail")
        "notification-icons" -> listOf("main", "notification-settings", "notification-icons")
        else -> listOf("main", route)
    }
    val pageLayers = layers(destination).distinct()
    val background = MaterialTheme.colorScheme.background
    Scaffold(containerColor = background, snackbarHost = { PrototypeToast(snackbar) }) { insets ->
        Box(Modifier.fillMaxSize().padding(top = insets.calculateTopPadding())
            .consumeWindowInsets(PaddingValues(top = insets.calculateTopPadding()))) {
            for (layer in pageLayers) key(layer) {
            val isTop = layer == destination
            val overscroll = if (layer == "main") Modifier else Modifier.elasticVerticalOverscroll(allowUpward = true, enabled = isTop,
                onBottomRebound = { if (layer == "task-focus") taskLoadMore.tryEmit(Unit) })
            val covered = if (isTop) Modifier else Modifier.clearAndSetSemantics { }.pointerInput(Unit) {
                awaitPointerEventScope {
                    while (true) awaitPointerEvent(PointerEventPass.Initial).changes.forEach { it.consume() }
                }
            }
            Box(Modifier.fillMaxSize().graphicsLayer {
                translationX = 0f
                translationY = 0f
                alpha = 1f
                scaleX = 1f
                scaleY = 1f
                clip = false
                if (!isTop) return@graphicsLayer
                val settled = returning && !navigatingBack
                val gesture = if (settled) 0f else backProgress.value.coerceIn(0f, 1f)
                val exit = if (settled) 0f else departure.value
                val gestureFeedback = (gesture / .65f).coerceIn(0f, 1f)
                val feedback = if (navigatingBack && !gestureDeparture) 0f else gestureFeedback + (1f - gestureFeedback) * exit
                scaleX = 1f - feedback * .10f
                scaleY = scaleX
                val dragOffset = 40.dp.toPx() * gesture
                translationX = dragOffset + (size.width - dragOffset) * exit
                shape = androidx.compose.foundation.shape.RoundedCornerShape((24f * feedback).dp)
                clip = feedback > 0f
                // Enter recording from below; every child exits to the right, opaque.
                if (livePage) {
                    translationY = size.height * .35f * entrance.value
                    alpha = if (gesture > 0f || exit > 0f) 1f else 1f - entrance.value
                } else if (destination != "search") {
                    translationX += size.width * entrance.value
                }
            }.background(background).then(overscroll).then(if (layer == "main") Modifier else Modifier
                .padding(bottom = insets.calculateBottomPadding())
                .consumeWindowInsets(PaddingValues(bottom = insets.calculateBottomPadding()))).then(covered)) {
                key(layer) {
                    val content: @Composable () -> Unit = {
                        when (layer) {
                            "main" -> {
                                Scaffold(containerColor = Color.Transparent, contentWindowInsets = WindowInsets(0, 0, 0, 0),
                                    bottomBar = {
                                        Box(Modifier.windowInsetsPadding(WindowInsets.navigationBars)) {
                                            DesignNav(tab) { next -> returning = next < tab; tab = next }
                                        }
                                    }) { mainInsets ->
                                val navClearance = mainInsets.calculateBottomPadding()
                                val tabs = 0..2
                                val transition = updateTransition(tab, label = "main tab")
                                val opacities = tabs.map { index ->
                                    transition.animateFloat(
                                        transitionSpec = { tween(HushtapeMotion.SameLevelMillis) },
                                        label = "tab ${index} opacity",
                                    ) { selected -> if (index == selected) 1f else 0f }
                                }
                                Layout(content = {
                                    for (cachedTab in tabs) key(cachedTab) {
                                        pageStates.SaveableStateProvider("main:$cachedTab") {
                                            val active = cachedTab == tab && isTop
                                            val input = if (active) Modifier else Modifier
                                                .clearAndSetSemantics { }
                                                .pointerInput(Unit) {
                                                    awaitPointerEventScope {
                                                        while (true) {
                                                            awaitPointerEvent(PointerEventPass.Initial)
                                                                .changes.forEach { it.consume() }
                                                        }
                                                    }
                                                }
                                            Box(Modifier.fillMaxSize().graphicsLayer {
                                                alpha = opacities[cachedTab].value
                                            }.elasticVerticalOverscroll(allowUpward = true, enabled = active,
                                                onBottomRebound = { if (cachedTab == 1) taskLoadMore.tryEmit(Unit) }).then(input)) {
                                                when (cachedTab) {
                                                0 -> RecordingHistory(state, folder?.takeIf { wanted -> state.folderCatalog.folders.any { it.id == wanted } },
                                                    onRecordingActions = { actionRecordingId = it.id }, active = isTop && tab == 0,
                                                    bottomClearance = navClearance, onFolderSelected = { folder = it }, onOpen = { recording, text -> open(recording.id, "main", text) },
                                                    header = {
                                                        DesignHeader("噤声") {
                                                            DesignHeaderAction(R.drawable.ms_search, "全库搜索", filled = true,
                                                                modifier = Modifier.onGloballyPositioned { searchOrigin = it.boundsInRoot() }) {
                                                                query = ""
                                                                returning = false
                                                                destination = "search"
                                                            }
                                                        }
                                                        HomeRecorder(state, visible && isTop && tab == 0, recordingActions, recorderReturn) {
                                                            state.sessionId?.let { open("live:$it", "main") }
                                                        }
                                                        val status = if (message != 0) message else state.notice?.takeUnless { it == RecordingNotice.SAVED }?.messageResource()
                                                        if (status != null) Text(stringResource(status), style = MaterialTheme.typography.bodySmall)
                                                        if (!notificationsEnabled && state.phase == RecordingPhase.IDLE) {
                                                            TextButton(onClick = onNotificationSettings) { Text("开启录音通知") }
                                                        }
                                                    })
                                                1 -> TranscriptionTasksPage(state, null, standalone = false, onBack = ::back, bottomClearance = navClearance, active = isTop && tab == 1, loadMoreEvents = taskLoadMore,
                                                    onBatch = { returning = false; batchReturn = "main"; destination = "batch" }) { open(it, "main", true) }
                                                2 -> OfflineModelSettings(bottomClearance = navClearance, onExport = { returning = false; selectionIds = arrayListOf(); destination = "selection" }, onModels = { returning = false; destination = "models" },
                                                    onNoticeAppearance = { returning = false; noticeIcon = null; destination = "notification-settings" })
                                                }
                                            }
                                        }
                                    }
                                }) { children, constraints ->
                                    val pages = children.map { it.measure(constraints) }
                                    layout(constraints.maxWidth, constraints.maxHeight) {
                                        for (index in tabs) {
                                            if (index != tab && opacities[index].value > 0f) {
                                                pages[index].placeRelative(0, 0)
                                            }
                                        }
                                        pages[tab].placeRelative(0, 0, zIndex = 1f)
                                    }
                                }
                            }
                            }
                            "detail" -> {
                                val liveId = detail?.takeIf { it.startsWith("live:") }?.removePrefix("live:")
                                val live = liveId != null && liveId == state.sessionId
                                val saved = state.recordings.firstOrNull { it.id == detail }
                                if (live || saved != null) key(detail) {
                                    RecordingDetails(state, saved, live, visible && isTop, playback, recordingActions, ::back,
                                        onExport = { returning = false; exportIds = arrayListOf(it.id); exportReturn = "detail"; destination = "export" },
                                        onShowTasks = { returning = false; focusTask = saved?.id; destination = "task-focus" },
                                        initialText = initialText, initialPosition = initialPosition)
                                } else LaunchedEffect(detail, state.ready) { if (state.ready) back() }
                            }
                            "batch" -> BatchTranscriptionPage(state, ::back) { added ->
                                back()
                                scope.launch { snackbar.showSnackbar(if (added > 0) "已加入转写队列 · $added 条" else "没有录音加入队列", duration = SnackbarDuration.Short) }
                            }
                            "task-focus" -> TranscriptionTasksPage(state, focusTask, standalone = true, onBack = ::back, active = isTop, loadMoreEvents = taskLoadMore,
                                onBatch = { returning = false; batchReturn = "task-focus"; destination = "batch" }) { id ->
                                if (id == detail) { initialText = true; initialPosition = null; destination = "detail" }
                                else open(id, "main", true)
                            }
                            "search" -> RecordingSearch(state, query, onQuery = { query = it }, onBack = ::back,
                                sourceBounds = searchOrigin, entrance = { if (isTop) entrance.value else 0f }) {
                                open(it.recordingId, "search", it.text != null, it.startMillis)
                            }
                            "models" -> ModelCatalog(onBack = ::back, onOpenModel = { model ->
                                detailModel = model; returning = false; destination = "model-detail"
                            })
                            "model-detail" -> ModelCatalog(onBack = ::back, detailModel = detailModel,
                                onModelSelected = {
                                    back()
                                    scope.launch { snackbar.showSnackbar("已切换为 ${detailModel?.displayName}", duration = SnackbarDuration.Short) }
                                })
                            "notification-settings" -> RecordingNoticeSettingsPage(noticeIcon, ::back,
                                onIcons = { returning = false; destination = "notification-icons" },
                                onSaved = { scope.launch { snackbar.showSnackbar("通知设置已保存", duration = SnackbarDuration.Short) } })
                            "notification-icons" -> RecordingNoticeIconPage(noticeIcon, ::back) { icon -> noticeIcon = icon; back() }
                            "selection" -> ExportSelection(state.recordings, selectionIds, { selectionIds = ArrayList(it) }, ::back) {
                                returning = false; exportIds = ArrayList(it); exportReturn = "selection"; destination = "export"
                            }
                            "export" -> RecordingExportDialog(state.recordings.filter { it.id in exportIds }, ::back)
                        }
                    }
                    if (layer == "search") pageStates.SaveableStateProvider("search", content)
                    else content()
                }
            }
            }
        }
    }
    state.recordings.firstOrNull { it.id == actionRecordingId }?.let { recording ->
        RecordingActionsSheet(recording, onDismiss = { actionRecordingId = null },
            onExport = { actionRecordingId = null; returning = false; exportIds = arrayListOf(it.id); exportReturn = "main"; destination = "export" },
            onRenamed = { scope.launch { snackbar.showSnackbar("已保存名称", duration = SnackbarDuration.Short) } })
    }
}

@Composable
internal fun recordingElapsed(clock: RecordingClock, visible: Boolean): Long {
    val elapsed by produceState(clock.elapsedAt(SystemClock.elapsedRealtime()), clock, visible) {
        value = clock.elapsedAt(SystemClock.elapsedRealtime())
        while (visible && clock.resumedAt != null) {
            delay(35)
            value = clock.elapsedAt(SystemClock.elapsedRealtime())
        }
    }
    return elapsed
}

@Composable
private fun HomeRecorder(state: RecordingState, visible: Boolean, actions: RecordingControlsActions, recorderReturn: Int, openLive: () -> Unit) {
    val active = state.phase == RecordingPhase.RECORDING || state.phase == RecordingPhase.PAUSED
    val paused = state.phase == RecordingPhase.PAUSED
    val entryPress = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }
    val pressEnabled = active || state.ready && state.phase == RecordingPhase.IDLE
    val entryPulse = rememberElasticPressScale(entryPress, pressEnabled)
    val controls = updateTransition(active, label = "home recording controls")
    val controlScale = controls.animateFloat(transitionSpec = {
        if (targetState) spring(dampingRatio = .62f, stiffness = 500f) else tween(180)
    }, label = "control center pop") { if (it) 1f else 0f }
    val controlAlpha = controls.animateFloat(transitionSpec = { tween(160) }, label = "control opacity") { if (it) 1f else 0f }
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        // The vector composition is 342×210 inside a 358-wide recorder slot.
        val width = maxWidth * (342f / 358)
        val scale = width.value / 342f
        val height = (210 * scale).dp
        val controlPixels = with(LocalDensity.current) { (60 * scale).dp.toPx() }
        Box(Modifier.width(width).height(height)
            .immediateCardPress(entryPress, enabled = pressEnabled) { point, bounds ->
                // Pause/save controls must not shrink the entire card.
                !active || point.y < bounds.height - controlPixels
            }.graphicsLayer {
                val pulse = (entryPulse.value - 1f) / .22f
                scaleX = 1f - pulse * .06f
                scaleY = scaleX
            }) {
            RecorderHeroArtwork(recording = state.phase == RecordingPhase.RECORDING, visible = visible, modifier = Modifier.fillMaxSize())
            Box(Modifier.matchParentSize().clickable(
                enabled = active || state.ready && state.phase == RecordingPhase.IDLE,
                interactionSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }, indication = null,
                onClickLabel = if (active) "查看当前录音" else "开始录音",
                onClick = if (active) openLive else actions.start))
            Column(Modifier.offset((28 * scale).dp, (48 * scale).dp).padding(vertical = 4.dp)) {
                Text(if (paused) "录音已暂停" else if (state.phase == RecordingPhase.SAVING) "正在保存录音" else "点按录音",
                    color = Color.White, fontSize = 12.sp)
                Text("当前录音", color = Color.White, fontSize = 23.sp, fontWeight = FontWeight.Bold)
                HomeRecordingClock(state.clock, visible, active)
            }
            // Retain the controls until their exit finishes; transform each button
            // around its own center rather than scaling or resizing the whole row.
            if (controls.currentState || controls.targetState) {
                Row(Modifier.fillMaxWidth().align(Alignment.BottomCenter).padding(horizontal = 18.dp, vertical = (9 * scale).dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    val buttonMotion = Modifier.graphicsLayer {
                        transformOrigin = androidx.compose.ui.graphics.TransformOrigin.Center
                        scaleX = controlScale.value
                        scaleY = controlScale.value
                        alpha = controlAlpha.value
                    }
                    DesignSecondaryAction(onClick = if (paused) actions.resume else actions.pause, enabled = active,
                        modifier = Modifier.weight(1f).then(buttonMotion),
                        contentPadding = PaddingValues(horizontal = 4.dp)) { Text(if (paused) "继续" else "暂停") }
                    DesignPrimaryAction(onClick = actions.end, enabled = active, modifier = Modifier.weight(1f).then(buttonMotion),
                        contentPadding = PaddingValues(horizontal = 4.dp)) { Text("结束并保存") }
                }
            }
        }
    }
}

@Composable
private fun HomeRecordingClock(clock: RecordingClock, visible: Boolean, active: Boolean) {
    val label by produceState(formatDuration(if (active) clock.elapsedAt(SystemClock.elapsedRealtime()) else 0L), clock, visible, active) {
        value = formatDuration(if (active) clock.elapsedAt(SystemClock.elapsedRealtime()) else 0L)
        while (visible && active && clock.resumedAt != null) {
            delay(200)
            value = formatDuration(clock.elapsedAt(SystemClock.elapsedRealtime()))
        }
    }
    Text(label, color = Color.White, fontSize = 21.sp,
        style = LocalTextStyle.current.copy(fontFeatureSettings = "tnum"))
}

internal fun recordingTimestamp(millis: Long): String =
    String.format(Locale.ROOT, "%02d:%02d.%02d", millis / 60_000, millis / 1_000 % 60, millis / 10 % 100)

internal fun shortDuration(millis: Long): String =
    if (millis >= 3_600_000) formatDuration(millis) else String.format(Locale.ROOT, "%02d:%02d", millis / 60_000, millis / 1_000 % 60)

internal fun formatDuration(millis: Long): String {
    val seconds = millis / 1_000
    return String.format(Locale.ROOT, "%02d:%02d:%02d", seconds / 3_600, seconds / 60 % 60, seconds % 60)
}

private fun RecordingNotice.messageResource(): Int = when (this) {
    RecordingNotice.SAVED -> R.string.recording_saved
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
