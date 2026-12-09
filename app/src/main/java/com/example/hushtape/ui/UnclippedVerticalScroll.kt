package com.example.hushtape.ui

import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.rememberScrollableState
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.gestures.scrollable
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.layout
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.Constraints
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

internal val LocalDetailContentExtent = staticCompositionLocalOf<(Int) -> Unit> { {} }

// Scroll behind floating rounded cards without an extra rectangular clip or fill.
@Composable
internal fun Modifier.unclippedVerticalScroll(): Modifier {
    var offset by rememberSaveable { mutableFloatStateOf(0f) }
    var maximum by remember { mutableFloatStateOf(0f) }
    val scope = rememberCoroutineScope()
    val report = LocalDetailContentExtent.current
    val scroll = rememberScrollableState { delta ->
        val previous = offset
        offset = (offset - delta).coerceIn(0f, maximum)
        previous - offset
    }
    return this.scrollable(scroll, Orientation.Vertical).semantics {
        verticalScrollAxisRange = ScrollAxisRange({ offset }, { maximum })
        scrollBy { _, y -> scope.launch { scroll.scrollBy(y) }; true }
    }.layout { measurable, constraints ->
        val content = measurable.measure(constraints.copy(minHeight = 0, maxHeight = Constraints.Infinity))
        report(content.height)
        val height = if (constraints.hasBoundedHeight) constraints.maxHeight else content.height
        maximum = (content.height - height).coerceAtLeast(0).toFloat()
        layout(content.width, height) { content.placeRelativeWithLayer(0, -offset.coerceIn(0f, maximum).roundToInt()) }
    }
}
