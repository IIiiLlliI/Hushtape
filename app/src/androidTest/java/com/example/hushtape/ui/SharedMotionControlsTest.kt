// 使用 Compose 测试时钟和语义树检查共用控件的点击、拖动和状态反馈，避免依赖手工截图判断状态。

package com.example.hushtape.ui

import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeUp
import com.example.hushtape.R
import com.example.hushtape.feature.RecordingSelectionScreen
import com.example.hushtape.feature.home.RecordingList
import com.example.hushtape.recording.session.RecordingState
import com.example.hushtape.recording.storage.SavedRecording
import com.example.hushtape.ui.components.IconAction
import com.example.hushtape.ui.motion.rememberPressScale
import com.example.hushtape.ui.theme.HushtapeMotion
import com.example.hushtape.ui.theme.HushtapeTheme
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

/** Compose 交互回归测试，共用控件的动画状态与点击语义分别断言。 */
class SharedMotionControlsTest {
    private class TestMotionScale : MotionDurationScale {
        override var scaleFactor by mutableFloatStateOf(1f)
    }

    private val motionScale = TestMotionScale()

    @get:Rule
    val compose = createComposeRule(effectContext = motionScale)

    /** 验证按压过渡、中途反向及禁用动画时的最终倍率。 */
    @Test
    fun pressScaleInterpolatesReversesAndHonorsDisabledAnimations() {
        val icon = MutableInteractionSource()
        val row = MutableInteractionSource()
        lateinit var iconScale: State<Float>
        lateinit var rowScale: State<Float>
        compose.setContent {
            val iconAnimation = rememberPressScale(icon, HushtapeMotion.IconPressedScale)
            val rowAnimation = rememberPressScale(row, HushtapeMotion.RowPressedScale)
            // 将组合内的动画状态暴露给测试线程，断言统一在 Compose 空闲时读取。
            SideEffect {
                iconScale = iconAnimation
                rowScale = rowAnimation
            }
        }

        val press = PressInteraction.Press(Offset.Zero)
        // 冻结自动推进后按帧控制时间，分别观察按压中间态与取消后的回弹方向。
        compose.mainClock.autoAdvance = false
        compose.runOnIdle {
            assertTrue(icon.tryEmit(press))
            assertTrue(row.tryEmit(press))
        }
        compose.mainClock.advanceTimeBy(48)
        val midway = compose.runOnIdle { iconScale.value }
        assertTrue(midway > HushtapeMotion.IconPressedScale && midway < 1f)

        compose.runOnIdle { assertTrue(icon.tryEmit(PressInteraction.Cancel(press))) }
        compose.mainClock.advanceTimeByFrame()
        val afterCancel = compose.runOnIdle { iconScale.value }
        assertTrue(afterCancel > HushtapeMotion.IconPressedScale && afterCancel < 1f)
        compose.mainClock.advanceTimeBy(144)
        compose.runOnIdle { assertTrue(iconScale.value > afterCancel) }
        compose.mainClock.advanceTimeBy(144)
        compose.runOnIdle {
            assertEquals(1f, iconScale.value, 0.001f)
            assertEquals(HushtapeMotion.RowPressedScale, rowScale.value, 0.001f)
            // 单独验证系统关闭动画时的目标值，避免仅覆盖正常时长下的插值。
            motionScale.scaleFactor = 0f
            assertTrue(icon.tryEmit(press))
            assertTrue(row.tryEmit(PressInteraction.Release(press)))
        }
        compose.mainClock.advanceTimeBy(48)
        compose.runOnIdle {
            assertEquals(HushtapeMotion.IconPressedScale, iconScale.value, 0.001f)
            assertEquals(1f, rowScale.value, 0.001f)
        }
    }

    /** 区分点击与滚动，避免嵌套按钮和外层卡片重复导航。 */
    @Test
    fun homeSearchAndRecordingRowClickOnceAndScrollDoesNotOpen() {
        val recordings = sampleRecordings(30)
        var searches = 0
        var opens = 0
        compose.setContent {
            HushtapeTheme {
                RecordingList(
                    RecordingState(ready = true, recordings = recordings),
                    null,
                    {},
                    { _, _ -> opens++ }) {
                    IconAction(R.drawable.proto_search, "全库搜索") { searches++ }
                }
            }
        }
        compose.onNodeWithContentDescription("全库搜索").performTouchInput { click() }
        compose.onNodeWithText("录音 0").performTouchInput { click() }
        compose.runOnIdle {
            assertEquals(1, searches)
            assertEquals(1, opens)
        }
        val row = compose.onNodeWithText("录音 3")
        val topBefore = row.fetchSemanticsNode().boundsInRoot.top
        row.performTouchInput {
            swipeUp(
                startY = height * 0.9f,
                endY = height * 0.1f,
                durationMillis = 300
            )
        }
        assertTrue(row.fetchSemanticsNode().boundsInRoot.top < topBefore)
        compose.runOnIdle { assertEquals(1, opens) }
    }

    /** 导出行只提供一个复选语义节点，勾选不能改变列表边界。 */
    @Test
    fun exportRowHasOneCheckboxAndSelectionKeepsListBounds() {
        val recordings = sampleRecordings(30)
        var updates = 0
        compose.setContent {
            var selected by remember { mutableStateOf(emptyList<String>()) }
            HushtapeTheme {
                RecordingSelectionScreen(recordings, selected, {
                    updates++
                    selected = it
                }, onBack = {}, transcribe = false, onConfirm = {})
            }
        }
        val list = compose.onNode(hasScrollAction())
        // 记录选择前的列表边界，切换操作栏文案后仍需保持同一滚动视口。
        val initialBounds = list.fetchSemanticsNode().boundsInRoot
        val checkbox = SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Checkbox)
        val first = hasText("录音 0") and checkbox
        val row = compose.onNode(first)
        // 整行只允许一个复选语义节点，防止内部 Checkbox 与行容器重复响应。
        compose.onAllNodes(first).assertCountEquals(1)
        row.assertIsOff()
        compose.onNode(
            first and SemanticsMatcher.expectValue(
                SemanticsProperties.StateDescription,
                "未选中"
            )
        ).assertExists()
        compose.onNodeWithText("导出所选 0 条").assertIsNotEnabled()

        row.performTouchInput { click(Offset(width * 0.35f, centerY)) }
        row.assertIsOn()
        compose.onNode(
            first and SemanticsMatcher.expectValue(
                SemanticsProperties.StateDescription,
                "已选中"
            )
        ).assertExists()
        compose.onNodeWithText("导出所选 1 条").assertIsEnabled()
        assertEquals(initialBounds, list.fetchSemanticsNode().boundsInRoot)
        // 从行内另一处再次点击，验证尾部控件和文字区域使用同一勾选状态。
        row.performTouchInput { click(Offset(width * 0.93f, centerY)) }
        row.assertIsOff()
        compose.runOnIdle { assertEquals(2, updates) }

        compose.onNodeWithContentDescription("全选").performClick()
        row.assertIsOn()
        compose.onNodeWithText("导出所选 30 条").assertIsEnabled()
        compose.onNodeWithText("清空").performClick()
        row.assertIsOff()
        compose.onNodeWithText("导出所选 0 条").assertIsNotEnabled()
        assertEquals(initialBounds, list.fetchSemanticsNode().boundsInRoot)
        compose.runOnIdle { assertEquals(4, updates) }
    }

    @Test
    fun batchSelectionExcludesCompletedRecordingsAndClearsRemovedIds() {
        val available = mutableStateOf(sampleRecordings(3))
        val done = sampleRecordings(4).last().copy(transcriptRevision = 1)
        var submitted = emptyList<String>()
        compose.setContent {
            var selected by remember { mutableStateOf(emptyList<String>()) }
            HushtapeTheme {
                RecordingSelectionScreen(
                    available.value + done, selected, { selected = it }, onBack = {}, transcribe = true,
                    onConfirm = { submitted = it }
                )
            }
        }
        compose.onNodeWithContentDescription("全选").performClick()
        compose.onNodeWithText("加入队列（3）").assertIsEnabled()
        compose.runOnIdle { available.value = available.value.drop(1) }
        compose.onNodeWithText("加入队列（2）").performClick()
        compose.runOnIdle { assertEquals(listOf("recording-1.m4a", "recording-2.m4a"), submitted) }
    }

    private fun sampleRecordings(count: Int) = List(count) { index ->
        SavedRecording(File("recording-$index.m4a"), 0L, 60_000L, "录音 $index")
    }
}
