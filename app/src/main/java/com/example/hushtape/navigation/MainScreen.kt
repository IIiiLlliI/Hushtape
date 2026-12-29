package com.example.hushtape.navigation

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.updateTransition
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Scaffold
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.unit.Dp
import com.example.hushtape.feature.settings.SettingsScreen
import com.example.hushtape.feature.transcription.TasksScreen
import com.example.hushtape.recording.session.RecordingState
import com.example.hushtape.ui.motion.elasticVerticalOverscroll
import com.example.hushtape.ui.theme.HushtapeMotion

@Composable
internal fun MainScreen(
    state: RecordingState,
    active: Boolean,
    navigate: (Route) -> Unit,
    home: @Composable (Dp, Boolean) -> Unit
) {
    var tab by rememberSaveable { mutableStateOf(MainTab.Home) }
    BackHandler(enabled = active && tab != MainTab.Home) { tab = MainTab.Home }

    Scaffold(
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        bottomBar = {
            Box(Modifier.windowInsetsPadding(WindowInsets.navigationBars)) {
                MainNavigationBar(tab) { tab = it }
            }
        }
    ) { insets ->
        val bottom = insets.calculateBottomPadding()
        val transition = updateTransition(tab, label = "main tab")
        val opacity = MainTab.entries.map { item ->
            transition.animateFloat({ tween(HushtapeMotion.SameLevelMillis) }, "tab $item") {
                if (item == it) 1f else 0f
            }
        }

        // 标签常驻以保留列表和编辑状态。淡出结束后不再摆放旧页。
        Layout(content = {
            for (item in MainTab.entries) key(item) {
                val index = item.ordinal
                val selected = active && item == tab
                Box(
                    Modifier.fillMaxSize()
                        .graphicsLayer { alpha = opacity[index].value }
                        .then(if (item == MainTab.Tasks) Modifier else Modifier.elasticVerticalOverscroll(selected))
                        .blockInputUnless(selected)
                ) {
                    when (item) {
                        MainTab.Home -> home(bottom, selected)
                        MainTab.Tasks -> TasksScreen(
                            state, bottomClearance = bottom, active = selected,
                            onBatch = { navigate(Batch) },
                            onOpen = { navigate(Detail(it, showText = true)) }
                        )
                        MainTab.Settings -> SettingsScreen(
                            bottomClearance = bottom,
                            onExport = { navigate(Selection) },
                            onModels = { navigate(Models) },
                            onNoticeAppearance = { navigate(NoticeSettings) }
                        )
                    }
                }
            }
        }) { children, constraints ->
            val pages = children.map { it.measure(constraints) }
            layout(constraints.maxWidth, constraints.maxHeight) {
                for (index in pages.indices) {
                    if (index != tab.ordinal && opacity[index].value > 0f) pages[index].placeRelative(0, 0)
                }
                pages[tab.ordinal].placeRelative(0, 0, zIndex = 1f)
            }
        }
    }
}
