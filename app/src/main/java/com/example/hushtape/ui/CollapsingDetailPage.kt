package com.example.hushtape.ui

import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.zIndex
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.*
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import kotlin.math.roundToInt

@Composable
internal fun CollapsingDetailPage(pageKey: Any? = null, header: @Composable ColumnScope.() -> Unit,
    content: @Composable ColumnScope.() -> Unit) {
    var height by remember { mutableFloatStateOf(0f) }
    var offset by rememberSaveable { mutableFloatStateOf(0f) }
    var viewportHeight by remember { mutableFloatStateOf(0f) }
    var bodyHeight by remember(pageKey) { mutableStateOf<Int?>(null) }
    val gap = with(LocalDensity.current) { DesignMetrics.Gap.toPx() }
    fun collapseLimit(): Float = bodyHeight?.let {
        (height + it + gap - viewportHeight).coerceIn(0f, height)
    } ?: height
    fun move(delta: Float): Float {
        val old = offset
        offset = (offset + delta).coerceIn(-collapseLimit(), 0f)
        return offset - old
    }
    val currentMove by rememberUpdatedState<(Float) -> Float>(::move)
    val connection = remember { object : NestedScrollConnection {
        override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset =
            if (available.y < 0) Offset(0f, currentMove(available.y)) else Offset.Zero
        override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset =
            if (available.y > 0) Offset(0f, currentMove(available.y)) else Offset.Zero
    } }
    Layout(modifier = Modifier.fillMaxSize().clipToBounds().designPageInsets().nestedScroll(connection), content = {
        Column(Modifier.fillMaxWidth().zIndex(1f),
            verticalArrangement = Arrangement.spacedBy(DesignMetrics.Gap), content = header)
        CompositionLocalProvider(LocalDetailContentExtent provides { bodyHeight = it }) {
            Column(Modifier.fillMaxSize(), content = content)
        }
    }) { children, constraints ->
        viewportHeight = constraints.maxHeight.toFloat()
        val top = children[0].measure(constraints.copy(minHeight = 0, maxHeight = Constraints.Infinity))
        height = top.height.toFloat()
        val body = children[1].measure(constraints)
        layout(constraints.maxWidth, constraints.maxHeight) {
            val y = offset.coerceIn(-collapseLimit(), 0f).roundToInt()
            top.placeRelativeWithLayer(0, y, zIndex = 1f)
            body.placeRelativeWithLayer(0, top.height + y + gap.roundToInt())
        }
    }
}
