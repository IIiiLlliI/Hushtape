package com.example.hushtape.navigation

import androidx.compose.runtime.remember
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.performTextInput
import androidx.test.espresso.Espresso.pressBack
import com.example.hushtape.HushtapeApp
import com.example.hushtape.feature.RecordingControls
import com.example.hushtape.recording.playback.RecordingPlayback
import com.example.hushtape.recording.session.RecordingClock
import com.example.hushtape.recording.session.RecordingPhase
import com.example.hushtape.recording.session.RecordingState
import com.example.hushtape.ui.theme.HushtapeTheme
import org.junit.Rule
import org.junit.Test

class NavigationTest {
    @get:Rule val compose = createComposeRule()

    @Test
    fun recordingCardFollowsSessionWithoutLeavingHome() {
        val idle = RecordingState(ready = true)
        val state = mutableStateOf(idle)
        val recording = idle.copy(
            phase = RecordingPhase.RECORDING, sessionId = "session", clock = RecordingClock(5000)
        )
        val actions = RecordingControls(
            start = { state.value = idle.copy(phase = RecordingPhase.STARTING) },
            pause = { state.value = state.value.copy(phase = RecordingPhase.PAUSED) },
            resume = { state.value = state.value.copy(phase = RecordingPhase.RECORDING) },
            end = { state.value = recording.copy(phase = RecordingPhase.SAVING) }
        )
        compose.setContent {
            HushtapeTheme {
                HushtapeApp(state.value, 0, true, true, remember { RecordingPlayback() }, actions, {})
            }
        }
        compose.onNode(SemanticsMatcher("开始录音") {
            it.config.getOrElseNullable(SemanticsActions.OnClick) { null }?.label == "开始录音"
        }).performClick()
        // 录音插画持续请求下一帧，测试按阶段推进时钟。
        compose.mainClock.autoAdvance = false
        compose.mainClock.advanceTimeBy(400)
        compose.onNodeWithText("正在启动录音").assertIsDisplayed()
        compose.runOnUiThread { state.value = recording }
        compose.mainClock.advanceTimeBy(800)
        compose.onNodeWithText("正在录音").assertIsDisplayed()
        compose.onNodeWithText("暂停").assertIsDisplayed()
        compose.onNodeWithText("00:00:05").assertIsDisplayed()
        compose.runOnUiThread { state.value = recording.copy(clock = RecordingClock(6000)) }
        compose.mainClock.advanceTimeBy(250)
        compose.onNodeWithText("00:00:06").assertIsDisplayed()
        compose.onNodeWithText("暂停").performClick()
        compose.mainClock.advanceTimeBy(500)
        compose.onNodeWithText("录音已暂停").assertIsDisplayed()
        compose.onNodeWithText("00:00:06").assertIsDisplayed()
        compose.onNodeWithText("继续").performClick()
        compose.mainClock.advanceTimeBy(500)
        compose.onNodeWithText("暂停").assertIsDisplayed()
        compose.onNodeWithText("结束并保存").performClick()
        compose.mainClock.advanceTimeBy(500)
        compose.onNodeWithText("正在保存录音").assertIsDisplayed()
        compose.runOnUiThread { state.value = idle }
        compose.mainClock.autoAdvance = true
        compose.onNodeWithText("点按录音").assertIsDisplayed()
        compose.onNodeWithText("暂停").assertDoesNotExist()
    }

    @Test
    fun searchAndNestedSettingsRestoreTheirParent() {
        val restoration = StateRestorationTester(compose)
        restoration.setContent {
            HushtapeTheme {
                HushtapeApp(
                    state = RecordingState(ready = true),
                    message = 0,
                    visible = true,
                    notificationsEnabled = true,
                    playback = remember { RecordingPlayback() },
                    recordingActions = RecordingControls({}, {}, {}, {}),
                    onNotificationSettings = {}
                )
            }
        }
        compose.onNodeWithContentDescription("全库搜索").performClick()
        compose.onNodeWithText("搜索录音标题或字幕").assertIsDisplayed()
        compose.onNode(hasSetTextAction()).performTextInput("meeting")
        // 查询在 Dispatchers.IO 上完成，Compose 空闲时后台任务仍可能尚未返回。
        compose.waitUntil(timeoutMillis = 20_000) {
            compose.onAllNodesWithText("没有匹配的结果").fetchSemanticsNodes().isNotEmpty()
        }
        compose.onNodeWithText("没有匹配的结果").assertIsDisplayed()
        compose.onNodeWithContentDescription("返回").performClick()

        compose.onNodeWithText("转写任务").performClick()
        compose.onNodeWithText("批量转写").performClick()
        compose.onNodeWithText("没有符合条件的录音").assertIsDisplayed()
        pressBack()
        compose.onNodeWithText("批量转写").assertIsDisplayed()

        compose.onNodeWithText("设置").performClick()
        compose.onNodeWithText("定制录音常驻通知").performClick()
        compose.onNodeWithContentDescription("选择通知图标").performClick()
        restoration.emulateSavedInstanceStateRestore()
        compose.onNodeWithText("选择通知图标").assertIsDisplayed()
        compose.onNodeWithContentDescription("返回").performClick()
        compose.onNodeWithContentDescription("选择通知图标").assertIsDisplayed()
        compose.onNodeWithContentDescription("返回").performClick()
        compose.onNodeWithText("导出录音").performClick()
        compose.onNodeWithText("选择录音").assertIsDisplayed()

        pressBack()
        compose.onNodeWithText("导出录音").assertIsDisplayed()
        pressBack()
        compose.onNodeWithContentDescription("全库搜索").assertIsDisplayed()
    }
}
