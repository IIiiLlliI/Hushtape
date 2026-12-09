package com.example.hushtape.ui

import androidx.annotation.DrawableRes
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.Crossfade
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.spring
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import kotlin.math.roundToInt
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Image
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.rememberCoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.collectLatest
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.layout
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.text
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.hushtape.R
import com.example.hushtape.ui.theme.HushtapeMotion

internal val PrototypeGray = Color(0xFFEBEBEB)
internal val PrototypeGold = Color(0xFFF5DC88)
private val DesignRowShape = DesignMetrics.CardShape

@Composable
internal fun rememberPressScale(
    interactions: MutableInteractionSource,
    pressedScale: Float,
    enabled: Boolean = true,
): State<Float> {
    val pressed by interactions.collectIsPressedAsState()
    val compress = enabled && pressed
    return animateFloatAsState(
        targetValue = if (compress) pressedScale else 1f,
        animationSpec = if (compress) HushtapeMotion.Press else HushtapeMotion.Release,
        label = "press scale",
    )
}

private fun Modifier.pressScale(scale: State<Float>) = graphicsLayer {
    scaleX = scale.value
    scaleY = scale.value
}

internal fun Modifier.cardStretch(scale: State<Float>) = graphicsLayer {
    val stretch = (scale.value - 1f) / .22f
    scaleX = 1f + stretch * .035f
    scaleY = 1f + stretch * .09f
}

// Observe the initial down event without consuming it: nested buttons also stretch
// their card, while a vertical scroll cancels the press feedback.
internal fun Modifier.immediateCardPress(source: MutableInteractionSource, enabled: Boolean = true,
    includeDown: (Offset, androidx.compose.ui.unit.IntSize) -> Boolean = { _, _ -> true }) = pointerInput(source, enabled) {
    awaitEachGesture {
        val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
        if (!enabled || !includeDown(down.position, size)) return@awaitEachGesture
        val press = PressInteraction.Press(down.position)
        source.tryEmit(press)
        var released = false
        try {
            while (true) {
                val change = awaitPointerEvent(PointerEventPass.Final).changes.firstOrNull { it.id == down.id } ?: break
                if (!change.pressed) { released = true; break }
                if ((change.position - down.position).getDistance() > viewConfiguration.touchSlop) break
            }
        } finally {
            source.tryEmit(if (released) PressInteraction.Release(press) else PressInteraction.Cancel(press))
        }
    }
}

@Composable
internal fun rememberElasticPressScale(interactions: MutableInteractionSource, enabled: Boolean = true): State<Float> {
    var expanded by remember { mutableStateOf(false) }
    LaunchedEffect(interactions, enabled) {
        if (!enabled) { expanded = false; return@LaunchedEffect }
        val presses = mutableSetOf<PressInteraction.Press>()
        interactions.interactions.collectLatest { interaction ->
            when (interaction) {
                is PressInteraction.Press -> presses.add(interaction)
                is PressInteraction.Release -> presses.remove(interaction.press)
                is PressInteraction.Cancel -> presses.remove(interaction.press)
            }
            if (presses.isNotEmpty()) expanded = true
            else { delay(110); expanded = false }
        }
    }
    return animateFloatAsState(if (enabled && expanded) 1.22f else 1f,
        spring(dampingRatio = 0.57f, stiffness = 500f), label = "elastic button")
}

@Composable
internal fun DesignArt(@DrawableRes art: Int, width: Dp, height: Dp = width, modifier: Modifier = Modifier) {
    Image(painterResource(art), null, modifier.size(width, height))
}

@Composable
internal fun DesignAction(@DrawableRes art: Int, label: String, size: Dp = 44.dp, enabled: Boolean = true, onClick: () -> Unit) {
    val interactions = remember { MutableInteractionSource() }
    val scale = rememberElasticPressScale(interactions, enabled)
    Surface(shape = CircleShape,
        color = if (size >= 54.dp) MaterialTheme.colorScheme.primaryContainer else Color.Transparent,
        modifier = Modifier.sizeIn(minWidth = 48.dp, minHeight = 48.dp).pressScale(scale)
            .immediateCardPress(interactions, enabled).clip(CircleShape).clickable(enabled = enabled, interactionSource = null, indication = null, onClick = onClick).semantics {
            contentDescription = label
            role = Role.Button
        }) {
        Box(Modifier.size(size), contentAlignment = Alignment.Center) {
            val iconSize = if (size >= 54.dp) 32.dp else 26.dp
            if (art == R.drawable.ms_pause || art == R.drawable.ms_play_arrow)
                MorphPlayPause(art == R.drawable.ms_pause, MaterialTheme.colorScheme.primary, Modifier.size(iconSize))
            else DesignArt(art, iconSize)
        }
    }
}

@Composable
internal fun DesignSection(title: String) {
    Text(title, fontSize = 17.sp, fontWeight = FontWeight.Bold)
}

@Composable
internal fun DesignSheetTitle(title: String) {
    Text(title, Modifier.padding(top = 12.dp, bottom = 12.dp), fontSize = 22.sp,
        fontWeight = FontWeight.Bold)
}

@Composable
internal fun DesignLeadingIcon(@DrawableRes art: Int, modifier: Modifier = Modifier) {
    Box(modifier.size(45.dp).background(MaterialTheme.colorScheme.primaryContainer, CircleShape),
        contentAlignment = Alignment.Center) { DesignArt(art, 26.dp) }
}

@Composable
internal fun DesignRow(title: String, subtitle: String? = null, @DrawableRes art: Int? = null,
    highlighted: Boolean = false, onClick: (() -> Unit)? = null,
    modifier: Modifier = Modifier, artModifier: Modifier = Modifier, status: String? = null,
    onLongClick: (() -> Unit)? = null,
    onLongClickLabel: String = "录音操作",
    supportingContent: (@Composable () -> Unit)? = null,
    trailing: @Composable RowScope.() -> Unit = { DesignArt(R.drawable.ms_chevron_right, 19.dp) }) {
    val color = if (highlighted) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surface
    if (onClick == null) {
        Surface(modifier = modifier, shape = DesignRowShape, color = color, shadowElevation = 0.dp) {
            DesignRowContent(title, subtitle, art, artModifier, status, supportingContent, trailing)
        }
    } else {
        val interactions = remember { MutableInteractionSource() }
        val scale = rememberElasticPressScale(interactions)
        Box(modifier.immediateCardPress(interactions).combinedClickable(interactionSource = remember { MutableInteractionSource() }, indication = null,
            onClick = onClick, onLongClickLabel = if (onLongClick != null) onLongClickLabel else null, onLongClick = onLongClick)) {
            Surface(modifier = Modifier.cardStretch(scale), shape = DesignRowShape, color = color, shadowElevation = 0.dp) {
                DesignRowContent(title, subtitle, art, artModifier, status, supportingContent, trailing)
            }
        }
    }
}

@Composable
internal fun DesignCheckRow(
    title: String,
    subtitle: String,
    @DrawableRes art: Int,
    checked: Boolean,
    enabled: Boolean = true,
    highlightSelection: Boolean = false,
    onCheckedChange: (Boolean) -> Unit,
) {
    val interactions = remember { MutableInteractionSource() }
    val scale = rememberElasticPressScale(interactions, enabled)
    val fill by animateColorAsState(
        targetValue = if (checked && highlightSelection) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surface,
        animationSpec = tween(HushtapeMotion.SelectionMillis),
        label = "selection fill",
    )
    val selectionState = stringResource(if (checked) R.string.selection_checked else R.string.selection_unchecked)
    Box(Modifier.immediateCardPress(interactions).semantics { stateDescription = selectionState }.toggleable(
        value = checked,
        enabled = enabled,
        role = Role.Checkbox,
        interactionSource = remember { MutableInteractionSource() },
        indication = null,
        onValueChange = onCheckedChange,
    )) {
        Surface(modifier = Modifier.cardStretch(scale), shape = DesignRowShape, color = fill, shadowElevation = 0.dp) {
            DesignRowContent(title, subtitle, art) {
                Checkbox(
                    checked = checked,
                    onCheckedChange = null,
                    modifier = Modifier.size(48.dp),
                    enabled = enabled,
                )
            }
        }
    }
}

@Composable
private fun DesignRowContent(title: String, subtitle: String?, @DrawableRes art: Int?,
    artModifier: Modifier = Modifier, status: String? = null, supportingContent: (@Composable () -> Unit)? = null,
    trailing: @Composable RowScope.() -> Unit) {
    Row(Modifier.fillMaxWidth().heightIn(min = 61.dp).padding(start = 8.dp, end = 14.dp, top = 8.dp, bottom = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(11.dp), verticalAlignment = Alignment.CenterVertically) {
        art?.let {
            DesignLeadingIcon(it, artModifier)
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(title, fontSize = 14.sp, lineHeight = 20.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (supportingContent != null) supportingContent()
            else if (subtitle != null || status != null) {
                val metadata = listOfNotNull(subtitle, status).joinToString(" · ")
                Crossfade(metadata, animationSpec = tween(HushtapeMotion.SelectionMillis), label = "row metadata") { text ->
                    Text(text, fontSize = 11.sp, lineHeight = 16.sp, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = if (status == null) 2 else 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
        Row(Modifier.heightIn(max = 45.dp), verticalAlignment = Alignment.CenterVertically, content = trailing)
    }
}

@Composable
internal fun DesignSelectionBar(count: Int, actionLabel: String, onClear: () -> Unit, onConfirm: () -> Unit) {
    val enabled = count > 0
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        DesignSecondaryAction(onClick = onClear, enabled = enabled) { Text("清空") }
        DesignPrimaryAction(onClick = onConfirm, enabled = enabled, modifier = Modifier.weight(1f)) {
            AnimatedContent(
                targetState = actionLabel,
                modifier = Modifier.clearAndSetSemantics { text = AnnotatedString(actionLabel) },
                transitionSpec = {
                    (fadeIn(tween(HushtapeMotion.SameLevelMillis)) togetherWith
                        fadeOut(tween(HushtapeMotion.SelectionMillis))).using(null)
                },
                contentAlignment = Alignment.Center,
                label = "selection count",
            ) { label ->
                Text(label, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

@Composable
internal fun DesignNav(selected: Int, onSelect: (Int) -> Unit) {
    val labels = listOf("录音", "转写任务", "设置")
    val icons = listOf(R.drawable.ms_dashboard, R.drawable.ms_file_open, R.drawable.ms_more)
    ElasticTabBar(selected, labels.size, onSelect,
        modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp), height = 55.dp,
        containerColor = MaterialTheme.colorScheme.surface, indicatorColor = PrototypeGray, shadowElevation = 4.dp) { index, color, modifier ->
        NavLabel(labels[index], icons[index], color, modifier)
    }
}

@Composable
internal fun ElasticTabBar(selected: Int, count: Int, onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier, height: Dp, containerColor: Color, indicatorColor: Color,
    followPosition: () -> Float? = { null }, shadowElevation: Dp = 0.dp,
    item: @Composable (Int, Color, Modifier) -> Unit) {
    val dark = MaterialTheme.colorScheme.onSurface
    val accent = MaterialTheme.colorScheme.primary
    var pressedTab by remember { mutableStateOf<Int?>(null) }
    var tapPulse by remember { mutableStateOf(false) }
    var pulseJob by remember { mutableStateOf<Job?>(null) }
    val scope = rememberCoroutineScope()
    var dragActive by remember { mutableStateOf(false) }
    val expanded = pressedTab != null || tapPulse || dragActive
    val barScale by animateFloatAsState(if (expanded) 1.025f else 1f,
        spring(dampingRatio = 0.65f, stiffness = 550f), label = "navigation press")
    val indicatorScale by animateFloatAsState(if (expanded) 1.22f else 1f,
        spring(dampingRatio = 0.57f, stiffness = 500f), label = "indicator press")
    Box(modifier.fillMaxWidth()
        .graphicsLayer { scaleX = barScale; scaleY = barScale }
        .shadow(shadowElevation, CircleShape, clip = false).background(containerColor, CircleShape)) {
        BoxWithConstraints(Modifier.padding(3.dp).fillMaxWidth()) {
            val slotWidth = maxWidth / count
            val slotPixels = with(LocalDensity.current) { slotWidth.toPx() }
            val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
            val direction = if (rtl) -1 else 1
            var dragPosition by remember { mutableStateOf<Float?>(null) }
            val position = remember { Animatable(selected.toFloat()) }
            val target = (pressedTab ?: selected).toFloat()
            val follower by rememberUpdatedState(followPosition)
            LaunchedEffect(Unit) {
                androidx.compose.runtime.snapshotFlow { follower() }.collect { external ->
                    if (!dragActive && pressedTab == null && !tapPulse) {
                        if (external != null) position.snapTo(external)
                    }
                }
            }
            val visualPosition = {
                dragPosition ?: (if (!dragActive && pressedTab == null && !tapPulse) follower() else null) ?: position.value
            }
            var releasedFrom by remember { mutableStateOf<Float?>(null) }
            LaunchedEffect(target, releasedFrom) {
                val release = releasedFrom
                if (release != null) {
                    // Keep drawing the dragged position until the spring has the same starting value.
                    position.snapTo(release)
                    dragPosition = null
                    dragActive = false
                    releasedFrom = null
                    return@LaunchedEffect
                }
                position.animateTo(target, spring(dampingRatio = 0.62f, stiffness = 410f))
            }
            val dragState = rememberDraggableState { dx ->
                if (slotPixels > 0f) {
                    dragPosition = ((dragPosition ?: position.value) + direction * dx / slotPixels)
                        .coerceIn(0f, (count - 1).toFloat())
                }
            }
            Box(Modifier.fillMaxWidth().pointerInput(rtl, slotPixels) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                    val slot = (down.position.x / (size.width.toFloat() / count))
                        .toInt().coerceIn((0 until count))
                    pressedTab = if (rtl) (count - 1) - slot else slot
                    try {
                        do {
                            val event = awaitPointerEvent(PointerEventPass.Final)
                        } while (event.changes.any { it.id == down.id && it.pressed })
                    } finally {
                        pressedTab = null
                    }
                }
            }.draggable(
                state = dragState,
                orientation = Orientation.Horizontal,
                onDragStarted = {
                    val start = dragPosition ?: position.value
                    releasedFrom = null
                    dragPosition = start
                    dragActive = true
                },
                onDragStopped = {
                    val destination = dragPosition?.roundToInt()?.coerceIn((0 until count)) ?: selected
                    releasedFrom = dragPosition ?: position.value
                    if (destination != selected) onSelect(destination)
                },
            )) {
                Box(Modifier.width(slotWidth).height(height)
                    .graphicsLayer {
                        translationX = slotWidth.toPx() * visualPosition() * direction
                        scaleX = indicatorScale
                        scaleY = indicatorScale
                    }
                    .background(indicatorColor, CircleShape))
                Row(Modifier.fillMaxWidth().selectableGroup()) {
                    repeat(count) { index ->
                        item(index, dark,
                            Modifier.weight(1f).height(height).selectable(
                                selected = index == selected,
                                interactionSource = null,
                                indication = null,
                                role = Role.Tab,
                                onClick = {
                                    if (index != selected) onSelect(index)
                                    pulseJob?.cancel()
                                    tapPulse = true
                                    pulseJob = scope.launch {
                                        delay(if (index == selected) 110 else 180)
                                        tapPulse = false
                                    }
                                },
                            ))
                    }
                }
                Box(Modifier.matchParentSize().clearAndSetSemantics { }.drawWithCache {
                    val width = size.width / count
                    val height = size.height
                    val mask = Path()
                    onDrawWithContent {
                        val offset = visualPosition() * width
                        val left = if (rtl) size.width - width - offset else offset
                        val scale = indicatorScale
                        val horizontalGrowth = width * (scale - 1f) / 2f
                        val verticalGrowth = height * (scale - 1f) / 2f
                        mask.rewind()
                        mask.addRoundRect(RoundRect(
                            Rect(left - horizontalGrowth, -verticalGrowth,
                                left + width + horizontalGrowth, height + verticalGrowth),
                            CornerRadius(height * scale / 2f),
                        ))
                        clipPath(mask) { this@onDrawWithContent.drawContent() }
                    }
                }) {
                    // Keep a separate display list for the labels without forcing an offscreen buffer.
                    Row(Modifier.matchParentSize().graphicsLayer()) {
                        repeat(count) { index ->
                            item(index, accent, Modifier.weight(1f).fillMaxHeight())
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun NavLabel(label: String, @DrawableRes art: Int, color: Color, modifier: Modifier) {
    Column(modifier.padding(top = 3.dp), horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center) {
        Image(painterResource(art), contentDescription = null, Modifier.size(24.dp),
            colorFilter = ColorFilter.tint(color))
        Text(label, color = color, fontSize = 10.sp, lineHeight = 12.sp, fontWeight = FontWeight.Medium)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun DesignSheet(onDismiss: () -> Unit, busy: Boolean = false, showHandle: Boolean = true,
    dismissRequested: Boolean = false,
    content: @Composable ColumnScope.() -> Unit) {
    val canDismiss by rememberUpdatedState(!busy)
    val confirmChange = remember { { target: SheetValue -> target != SheetValue.Hidden || canDismiss } }
    val sheet = rememberModalBottomSheetState(skipPartiallyExpanded = true, confirmValueChange = confirmChange)
    val dismiss by rememberUpdatedState(onDismiss)
    LaunchedEffect(dismissRequested) {
        if (dismissRequested && canDismiss) {
            sheet.hide()
            if (!sheet.isVisible) dismiss()
        }
    }
    ModalBottomSheet(onDismissRequest = { if (canDismiss) onDismiss() },
        sheetState = sheet,
        modifier = Modifier.padding(horizontal = 8.dp), shape = RoundedCornerShape(topStart = 40.dp, topEnd = 40.dp),
        containerColor = MaterialTheme.colorScheme.surface,
        dragHandle = if (showHandle) ({ BottomSheetDefaults.DragHandle() }) else null,
        scrimColor = Color.Black.copy(alpha = 0.28f),
        sheetGesturesEnabled = !busy) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp).padding(top = if (showHandle) 0.dp else 20.dp, bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp), content = content)
    }
}

@Composable
internal fun <T> DesignSingleChoiceSheet(
    title: String,
    options: List<T>,
    selected: T,
    @DrawableRes art: Int,
    label: (T) -> String,
    onDismiss: () -> Unit,
    onSelect: (T) -> Unit,
) {
    var closing by remember { mutableStateOf(false) }
    DesignSheet(onDismiss, showHandle = false, dismissRequested = closing) {
        Column(
            Modifier.fillMaxWidth().verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            DesignSheetTitle(title)
            for (option in options) {
                DesignMenuRow(label(option), art = art, selected = option == selected) {
                    if (!closing) {
                        onSelect(option)
                        closing = true
                    }
                }
            }
        }
    }
}

@Composable
internal fun DesignMenuRow(title: String, @DrawableRes art: Int, selected: Boolean? = null, onClick: () -> Unit) {
    val interactions = remember { MutableInteractionSource() }
    val scale by rememberPressScale(interactions, 0.97f)
    Row(Modifier.fillMaxWidth().graphicsLayer { scaleX = scale; scaleY = scale }
        .clip(CircleShape).background(if (selected == true) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainer)
        .then(if (selected != null) Modifier.semantics { this.selected = selected } else Modifier)
        .clickable(interactionSource = interactions, indication = null, role = Role.Button, onClick = onClick)
        .heightIn(min = 56.dp).padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        DesignArt(art, 20.dp)
        Text(title, Modifier.weight(1f), fontSize = 14.sp, lineHeight = 20.sp, fontWeight = FontWeight.SemiBold)
        if (selected == null) DesignArt(R.drawable.ms_chevron_right, 16.dp)
        else if (selected) DesignArt(R.drawable.ms_check_circle, 20.dp)
    }
}


@Composable
internal fun PrototypeToast(host: SnackbarHostState, modifier: Modifier = Modifier) {
    if (host.currentSnackbarData == null) return
    val density = LocalDensity.current
    val bottom = with(density) { 100.dp.roundToPx() } + WindowInsets.navigationBars.getBottom(density)
    val position = remember(bottom) { object : androidx.compose.ui.window.PopupPositionProvider {
        override fun calculatePosition(anchorBounds: androidx.compose.ui.unit.IntRect,
            windowSize: androidx.compose.ui.unit.IntSize, layoutDirection: LayoutDirection,
            popupContentSize: androidx.compose.ui.unit.IntSize): androidx.compose.ui.unit.IntOffset =
            androidx.compose.ui.unit.IntOffset((windowSize.width - popupContentSize.width) / 2,
                (windowSize.height - popupContentSize.height - bottom).coerceAtLeast(0))
    } }
    Box(modifier) {
    androidx.compose.ui.window.Popup(popupPositionProvider = position,
        properties = androidx.compose.ui.window.PopupProperties(focusable = false, clippingEnabled = false)) {
    SnackbarHost(host) { data ->
        val lift = remember(data) { Animatable(6f) }
        LaunchedEffect(data) { lift.animateTo(0f, tween(HushtapeMotion.SameLevelMillis)) }
        Surface(Modifier.graphicsLayer { translationY = lift.value.dp.toPx() }
            .padding(horizontal = 18.dp, vertical = 8.dp), shape = CircleShape,
            color = MaterialTheme.colorScheme.primary, contentColor = MaterialTheme.colorScheme.onPrimary) {
            Row(Modifier.padding(horizontal = 14.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                Image(painterResource(R.drawable.ms_check_circle), null, Modifier.size(22.dp),
                    colorFilter = ColorFilter.tint(MaterialTheme.colorScheme.onPrimary))
                Text(data.visuals.message, style = MaterialTheme.typography.labelLarge)
            }
        }
    }
    }
    }
}

