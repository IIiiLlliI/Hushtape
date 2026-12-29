package com.example.hushtape.navigation

import androidx.compose.animation.*
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.tween
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.dp
import androidx.navigation3.ui.LocalNavAnimatedContentScope
import androidx.navigation3.ui.NavDisplay
import com.example.hushtape.ui.theme.HushtapeMotion

private const val Duration = HushtapeMotion.PageMillis

internal fun pushTransition() =
    slideInHorizontally(tween(Duration)) { it } togetherWith ExitTransition.None

internal fun popTransition() =
    EnterTransition.None togetherWith fadeOut(tween(Duration), targetAlpha = 1f)

internal fun entranceFor(route: Route): Map<String, Any> = when (route) {
    is Live -> NavDisplay.transitionSpec {
        (slideInVertically(tween(Duration)) { (it * .35f).toInt() } + fadeIn(tween(Duration))) togetherWith
            ExitTransition.None
    }
    Search -> NavDisplay.transitionSpec {
        // 搜索框自行形变，保留相同时长让主页在其下方完成交接。
        fadeIn(tween(Duration), initialAlpha = 1f) togetherWith ExitTransition.None
    }
    else -> emptyMap()
}

@Composable
internal fun searchEntrance(): State<Float> {
    val progress = rememberSaveable { mutableFloatStateOf(1f) }
    LaunchedEffect(Unit) {
        if (progress.floatValue > 0f) {
            androidx.compose.animation.core.animate(progress.floatValue, 0f, animationSpec = tween(Duration)) {
                value, _ -> progress.floatValue = value
            }
        }
    }
    return progress
}

// NavDisplay 负责驱动和取消转场。父页被覆盖时保持原位，只有出栈页移动。
@Composable
internal fun Modifier.backMotion(active: Boolean, removed: Boolean): Modifier {
    val transition = LocalNavAnimatedContentScope.current.transition
    val progress = transition.animateFloat({ tween(Duration, easing = LinearEasing) }, "back") {
        if (it == EnterExitState.PostExit) 1f else 0f
    }
    // 手势松开时才出栈。缓存这一帧的进度，让余下的动画从手指离开的位置继续。
    val release = remember(removed) { if (removed) progress.value else 0f }
    return graphicsLayer {
        val frame = backFrame(progress.value, release, active, removed, size.width, 40.dp.toPx())
        translationX = frame.offset
        scaleX = 1f - frame.feedback * .1f
        scaleY = scaleX
        clip = frame.feedback > 0f
        if (clip) shape = RoundedCornerShape((24f * frame.feedback).dp)
    }
}

internal data class BackFrame(val offset: Float, val feedback: Float)

internal fun backFrame(
    progress: Float, release: Float, active: Boolean, removed: Boolean, width: Float, dragLimit: Float
): BackFrame {
    if (!removed && !active) return BackFrame(0f, 0f)
    if (removed && release == 0f) return BackFrame(width * FastOutSlowInEasing.transform(progress), 0f)

    val drag = if (removed) release else progress
    val offset = dragLimit * drag
    val feedback = (drag / .65f).coerceIn(0f, 1f)
    if (!removed) return BackFrame(offset, feedback)

    val remaining = if (release >= 1f) 1f else ((progress - release) / (1f - release)).coerceIn(0f, 1f)
    val exit = FastOutSlowInEasing.transform(remaining)
    return BackFrame(offset + (width - offset) * exit, feedback + (1f - feedback) * exit)
}

internal fun Modifier.blockInputUnless(active: Boolean): Modifier {
    if (active) return this
    return clearAndSetSemantics { }.pointerInput(Unit) {
        awaitPointerEventScope {
            while (true) {
                awaitPointerEvent(PointerEventPass.Initial).changes.forEach { it.consume() }
            }
        }
    }
}
