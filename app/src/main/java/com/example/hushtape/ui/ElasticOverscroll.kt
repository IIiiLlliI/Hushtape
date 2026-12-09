package com.example.hushtape.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.foundation.gestures.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlin.math.abs

// Parent scrollable consumes only the distance its scrolling children cannot use.
// Pointer observation adds a spring release even with zero fling velocity or empty content.
@Composable
internal fun Modifier.elasticVerticalOverscroll(allowUpward: Boolean, enabled: Boolean = true,
    onBottomRebound: () -> Unit = {}): Modifier {
    var offset by remember { mutableFloatStateOf(0f) }
    var touching by remember { mutableStateOf(false) }
    var bounce by remember { mutableStateOf<Job?>(null) }
    val scope = rememberCoroutineScope()
    val limit = with(LocalDensity.current) { 140.dp.toPx() }
    val threshold = with(LocalDensity.current) { 48.dp.toPx() }
    val afterBottom by rememberUpdatedState(onBottomRebound)
    LaunchedEffect(enabled) { if (!enabled) { bounce?.cancel(); offset = 0f; touching = false } }
    val scroll = rememberScrollableState { delta ->
        if (!enabled || !touching || (!allowUpward && delta < 0 && offset <= 0f)) 0f
        else {
            val previous = offset
            offset = (offset + delta * .45f / (1f + abs(offset) / limit))
                .coerceIn(if (allowUpward) -limit else 0f, limit)
            if (previous != offset) delta else 0f
        }
    }
    val noFling = remember { object : FlingBehavior {
        override suspend fun ScrollScope.performFling(initialVelocity: Float): Float = 0f
    } }
    return this.pointerInput(enabled) {
        if (!enabled) return@pointerInput
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
            bounce?.cancel()
            touching = true
            try {
                do {
                    val event = awaitPointerEvent(PointerEventPass.Final)
                } while (event.changes.any { it.id == down.id && it.pressed })
            } finally {
                touching = false
                val loadMore = offset < -threshold
                if (offset != 0f) bounce = scope.launch {
                    Animatable(offset).animateTo(0f, spring(dampingRatio = .68f, stiffness = 350f)) { offset = value }
                    if (loadMore) afterBottom()
                }
            }
        }
    }.scrollable(scroll, Orientation.Vertical, enabled = enabled, flingBehavior = noFling)
        .graphicsLayer { translationY = offset }
}
