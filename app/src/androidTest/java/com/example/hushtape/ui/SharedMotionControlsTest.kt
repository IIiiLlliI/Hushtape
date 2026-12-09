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
import com.example.hushtape.recording.ExportSelection
import com.example.hushtape.recording.RecordingHistory
import com.example.hushtape.recording.RecordingState
import com.example.hushtape.recording.SavedRecording
import com.example.hushtape.ui.theme.HushtapeMotion
import com.example.hushtape.ui.theme.HushtapeTheme
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class SharedMotionControlsTest {
    private class TestMotionScale : MotionDurationScale {
        override var scaleFactor by mutableFloatStateOf(1f)
    }

    private val motionScale = TestMotionScale()

    @get:Rule
    val compose = createComposeRule(effectContext = motionScale)

    @Test
    fun pressScaleInterpolatesReversesAndHonorsDisabledAnimations() {
        val icon = MutableInteractionSource()
        val row = MutableInteractionSource()
        lateinit var iconScale: State<Float>
        lateinit var rowScale: State<Float>
        compose.setContent {
            val iconAnimation = rememberPressScale(icon, HushtapeMotion.IconPressedScale)
            val rowAnimation = rememberPressScale(row, HushtapeMotion.RowPressedScale)
            SideEffect {
                iconScale = iconAnimation
                rowScale = rowAnimation
            }
        }

        val press = PressInteraction.Press(Offset.Zero)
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

    @Test
    fun homeSearchAndRecordingRowClickOnceAndScrollDoesNotOpen() {
        val recordings = sampleRecordings(30)
        var searches = 0
        var opens = 0
        compose.setContent {
            HushtapeTheme {
                RecordingHistory(RecordingState(ready = true, recordings = recordings), null, {}, { _, _ -> opens++ }) {
                    DesignAction(R.drawable.proto_search, "全库搜索") { searches++ }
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
        row.performTouchInput { swipeUp(startY = height * 0.9f, endY = height * 0.1f, durationMillis = 300) }
        assertTrue(row.fetchSemanticsNode().boundsInRoot.top < topBefore)
        compose.runOnIdle { assertEquals(1, opens) }
    }

    @Test
    fun exportRowHasOneCheckboxAndSelectionKeepsListBounds() {
        val recordings = sampleRecordings(30)
        var updates = 0
        compose.setContent {
            var selected by remember { mutableStateOf(emptyList<String>()) }
            HushtapeTheme {
                ExportSelection(recordings, selected, {
                    updates++
                    selected = it
                }, onBack = {}, onExport = {})
            }
        }
        val list = compose.onNode(hasScrollAction())
        val initialBounds = list.fetchSemanticsNode().boundsInRoot
        val checkbox = SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Checkbox)
        val first = hasText("录音 0") and checkbox
        val row = compose.onNode(first)
        compose.onAllNodes(first).assertCountEquals(1)
        row.assertIsOff()
        compose.onNode(first and SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "未选中")).assertExists()
        compose.onNodeWithText("导出所选 0 条").assertIsNotEnabled()

        row.performTouchInput { click(Offset(width * 0.35f, centerY)) }
        row.assertIsOn()
        compose.onNode(first and SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "已选中")).assertExists()
        compose.onNodeWithText("导出所选 1 条").assertIsEnabled()
        assertEquals(initialBounds, list.fetchSemanticsNode().boundsInRoot)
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

    private fun sampleRecordings(count: Int) = List(count) { index ->
        SavedRecording(File("recording-$index.m4a"), 0L, 60_000L, "录音 $index")
    }
}
