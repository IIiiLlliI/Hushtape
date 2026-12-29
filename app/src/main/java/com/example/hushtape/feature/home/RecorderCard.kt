package com.example.hushtape.feature.home

import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.updateTransition
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.hushtape.R
import com.example.hushtape.feature.RecordingControls
import com.example.hushtape.feature.formatDuration
import com.example.hushtape.feature.recordingTime
import com.example.hushtape.recording.session.RecordingClock
import com.example.hushtape.recording.session.RecordingPhase
import com.example.hushtape.recording.session.RecordingState
import com.example.hushtape.ui.components.PrimaryButton
import com.example.hushtape.ui.components.SecondaryButton
import com.example.hushtape.ui.motion.immediateCardPress
import com.example.hushtape.ui.motion.rememberElasticPressScale

/**
 * 录音库头部的主录音卡片。
 *
 * RecorderArtwork 绘制底图，整卡点击层承载状态文字和 HomeRecordingClock。
 * 底部操作行叠放在点击层上方，暂停、继续和保存均有独立的触控区域。
 *
 * 空闲时点击卡片请求开始录音，录制中或暂停时打开当前会话。保存期间禁用入口。
 * 暂停保留操作行和计时结果，只有录制状态驱动底图的录音动画。
 */
@Composable
internal fun RecorderCard(
    state: RecordingState,
    visible: Boolean,
    actions: RecordingControls,
    openLive: () -> Unit
) {
    // 录音暂停仍属于活动会话，保留详情入口和底部操作，停止底图的录音动画。
    val active = state.phase.hasActiveSession
    val paused = state.phase == RecordingPhase.PAUSED
    val entryPress = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }
    val pressEnabled = active || state.ready && state.phase == RecordingPhase.IDLE
    val entryPulse = rememberElasticPressScale(entryPress, pressEnabled)
    // 两个按钮共用显隐进度。入场缩放使用弹簧，退场缩放与透明度分别计时。
    val controls = updateTransition(active, label = "home recording controls")
    val controlScale = controls.animateFloat(transitionSpec = {
        if (targetState) spring(dampingRatio = .62f, stiffness = 500f) else tween(180)
    }, label = "control center pop") { if (it) 1f else 0f }
    val controlAlpha = controls.animateFloat(
        transitionSpec = { tween(160) },
        label = "control opacity"
    ) { if (it) 1f else 0f }
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        // 主视觉设计尺寸为 342 × 210，外层槽宽为 358。插画、文字偏移和操作区按同一宽度比例缩放。
        val width = maxWidth * (342f / 358)
        val scale = width.value / 342f
        val height = (210 * scale).dp
        // 触摸落点以像素计，底部操作区高度需从缩放后的 dp 转为像素。
        val controlPixels = with(LocalDensity.current) { (60 * scale).dp.toPx() }
        Box(
            Modifier.width(width).height(height)
            .immediateCardPress(entryPress, enabled = pressEnabled) { point, bounds ->
                // 暂停和保存按钮独立响应，避免整张卡片随之缩放。
                !active || point.y < bounds.height - controlPixels
            }.graphicsLayer {
                // 弹性倍率从 1 到 1.22 映射为整卡收缩 6%，与底部按钮自身的按压反馈分开。
                val pulse = (entryPulse.value - 1f) / .22f
                scaleX = 1f - pulse * .06f
                scaleY = scaleX
            }) {
            RecorderArtwork(
                recording = state.phase == RecordingPhase.RECORDING,
                visible = visible,
                modifier = Modifier.fillMaxSize()
            )
            // 透明点击层覆盖插画，按压动画由外层手势源驱动，点击层只提交操作并提供读屏标签。
            Box(
                Modifier.matchParentSize().clickable(
                    enabled = pressEnabled,
                    interactionSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() },
                    indication = null,
                    onClickLabel = if (active) "查看当前录音" else stringResource(R.string.recording_start),
                    onClick = if (active) openLive else actions.start
                )
            )
            Column(Modifier.offset((28 * scale).dp, (48 * scale).dp).padding(vertical = 4.dp)) {
                Text(
                    when (state.phase) {
                        RecordingPhase.IDLE -> "点按录音"
                        RecordingPhase.STARTING -> "正在启动录音"
                        RecordingPhase.RECORDING -> "正在录音"
                        RecordingPhase.PAUSED -> stringResource(R.string.recording_paused)
                        RecordingPhase.SAVING -> stringResource(R.string.recording_saving)
                    },
                    color = Color.White, fontSize = 12.sp
                )
                Text(
                    "当前录音",
                    color = Color.White,
                    fontSize = 23.sp,
                    fontWeight = FontWeight.Bold
                )
                HomeRecordingClock(state.clock, visible, active)
            }
            // 退出动画结束前保留控件，各按钮绕自身中心变换，整行尺寸保持不变。
            if (controls.currentState || controls.targetState) {
                Row(
                    Modifier.fillMaxWidth().align(Alignment.BottomCenter)
                        .padding(horizontal = 18.dp, vertical = (9 * scale).dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    // 在每个等宽按钮的图层上应用变换，避免缩放改变 Row 的测量宽度和按钮间距。
                    val buttonMotion = Modifier.graphicsLayer {
                        transformOrigin = androidx.compose.ui.graphics.TransformOrigin.Center
                        scaleX = controlScale.value
                        scaleY = controlScale.value
                        alpha = controlAlpha.value
                    }
                    // 退出动画仍在绘制时 active 已为 false，禁止再次暂停或重复保存。
                    SecondaryButton(
                        onClick = if (paused) actions.resume else actions.pause, enabled = active,
                        modifier = Modifier.weight(1f).then(buttonMotion),
                        contentPadding = PaddingValues(horizontal = 4.dp)
                    ) { Text(if (paused) stringResource(R.string.recording_resume) else stringResource(R.string.recording_pause)) }
                    PrimaryButton(
                        onClick = actions.end,
                        enabled = active,
                        modifier = Modifier.weight(1f).then(buttonMotion),
                        contentPadding = PaddingValues(horizontal = 4.dp)
                    ) { Text(stringResource(R.string.recording_end)) }
                }
            }
        }
    }
}

/**
 * 首页按整秒显示时长，与实时详情页共享 RecordingClock，独立控制刷新频率。
 * 会话切换或页面重新可见时立即重算，未录制时显示零值。
 */
@Composable
private fun HomeRecordingClock(clock: RecordingClock, visible: Boolean, active: Boolean) {
    val label = if (active) recordingTime(clock, visible, precise = false) else formatDuration(0L)
    Text(
        label, color = Color.White, fontSize = 21.sp,
        // 使用等宽数字，防止秒数变化带动相邻字符横向跳动。
        style = LocalTextStyle.current.copy(fontFeatureSettings = "tnum")
    )
}
