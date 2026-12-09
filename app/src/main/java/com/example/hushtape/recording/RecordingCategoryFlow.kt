package com.example.hushtape.recording

import androidx.compose.animation.*
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.LookaheadScope
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.dp
import com.example.hushtape.R
import com.example.hushtape.ui.*
import kotlin.math.floor

@OptIn(ExperimentalLayoutApi::class, ExperimentalSharedTransitionApi::class)
@Composable
internal fun RecordingCategoryFlow(folders: List<RecordingFolder>, selected: String?, editor: RecordingClassification,
    progress: () -> Float, onEdit: () -> Unit, onAdd: () -> Unit, onSelect: (String?) -> Unit,
    onDelete: (RecordingFolder) -> Unit) {
    val categories = listOf(RecordingFolder("", "未分类")) + folders
    val positions = remember { mutableStateMapOf<String, Rect>() }
    val flowCoordinates = remember { arrayOfNulls<LayoutCoordinates>(1) }
    val animateLayout = editor.gathered.isEmpty()
    val brown = CategoryChipStyle.Brown
    val plate = brown
    val outline = with(LocalDensity.current) { 2f.toDp() }
    val showBadges = editor.editing && editor.selected.isEmpty() && editor.gathered.isEmpty()
    LookaheadScope {
        val lookahead = this
        Box(Modifier.fillMaxWidth().then(if (animateLayout) Modifier.animateContentSize() else Modifier).padding(bottom = 8.dp).onGloballyPositioned {
            flowCoordinates[0] = it
            editor.categoryViewport = it.boundsInRoot()
        }) {
            Box(Modifier.matchParentSize().drawBehind {
                categories.forEach { category -> positions[category.id]?.let { bounds ->
                    drawRoundRect(Color.White, bounds.topLeft, Size(bounds.width, bounds.height), CornerRadius(bounds.height / 2))
                } }
                movingCategoryPlate(categories, positions, progress())?.let { bounds ->
                    drawRoundRect(plate, bounds.topLeft, Size(bounds.width, bounds.height), CornerRadius(bounds.height / 2))
                }
            })
            FlowRow(Modifier.fillMaxWidth().padding(horizontal = 5.dp), horizontalArrangement = Arrangement.spacedBy(4.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)) {
                CategoryAction(if (editor.editing) R.drawable.ms_close else R.drawable.ms_grid_view,
                    if (editor.editing) "退出分类编辑" else "编辑分类", !editor.busy,
                    Modifier.then(if (animateLayout) Modifier.animateBounds(lookahead) else Modifier).padding(top = 7.dp, end = 4.dp), onEdit)
                CategoryAction(R.drawable.ms_add, "添加分类", !editor.busy && editor.gathered.isEmpty(),
                    Modifier.then(if (animateLayout) Modifier.animateBounds(lookahead) else Modifier).padding(top = 7.dp, end = 4.dp), onAdd)
                for (category in categories) key(category.id) {
                    val interactions = remember { MutableInteractionSource() }
                    val bounce = rememberElasticPressScale(interactions, !editor.busy)
                    Box(Modifier.then(if (animateLayout) Modifier.animateBounds(lookahead) else Modifier).padding(top = 7.dp, end = 4.dp)) {
                        Box(Modifier.height(CategoryChipStyle.Height).graphicsLayer { scaleX = bounce.value; scaleY = bounce.value }
                            .onGloballyPositioned {
                                val flow = flowCoordinates[0]
                                if (flow != null && flow.isAttached)
                                    positions[category.id] = Rect(flow.localPositionOf(it, Offset.Zero),
                                        flow.localPositionOf(it, Offset(it.size.width.toFloat(), it.size.height.toFloat())))
                                editor.categoryBounds[category.id] = it.boundsInRoot()
                                if (editor.gathered.isNotEmpty()) editor.updatePointer(editor.pointer)
                            }
                            .background(if (editor.hovered == category.id) plate else Color.Transparent, CircleShape)
                            .immediateCardPress(interactions)
                            .clickable(enabled = !editor.busy && editor.gathered.isEmpty(), interactionSource = null,
                                indication = null, role = Role.Tab) { onSelect(category.id.ifEmpty { null }) }
                            .padding(horizontal = CategoryChipStyle.HorizontalInset), contentAlignment = Alignment.Center) {
                            CategoryLabel(category.title, brown, editor.hovered == category.id, { flowCoordinates[0] }) {
                                movingCategoryPlate(categories, positions, progress())
                            }
                        }
                        CategoryDeleteBadge(showBadges && category.id.isNotEmpty(), !editor.busy,
                            brown, outline, Modifier.align(Alignment.TopEnd).offset(7.dp, (-7).dp),
                            "删除分类${category.title}") { onDelete(category) }
                    }
                    DisposableEffect(category.id) { onDispose { positions.remove(category.id); editor.categoryBounds.remove(category.id) } }
                }
            }
        }
    }
}

@Composable
private fun CategoryAction(art: Int, label: String, enabled: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val interactions = remember { MutableInteractionSource() }
    val bounce = rememberElasticPressScale(interactions, enabled)
    Box(modifier.size(38.dp).graphicsLayer { scaleX = bounce.value; scaleY = bounce.value }
        .background(Color(0xFF804D37), CircleShape).immediateCardPress(interactions, enabled)
        .clickable(enabled = enabled, interactionSource = null, indication = null, role = Role.Button,
            onClickLabel = label, onClick = onClick), contentAlignment = Alignment.Center) { Icon(androidx.compose.ui.res.painterResource(art), null, Modifier.size(24.dp), tint = Color.White) }
}

@Composable
private fun CategoryDeleteBadge(visible: Boolean, enabled: Boolean, brown: Color,
    outline: androidx.compose.ui.unit.Dp, modifier: Modifier, label: String, onDelete: () -> Unit) {
    AnimatedVisibility(visible, modifier = modifier,
        enter = fadeIn(tween(160)) + scaleIn(spring(dampingRatio = .65f), initialScale = .45f),
        exit = fadeOut(tween(120)) + scaleOut(tween(120), targetScale = .45f)) {
        Box(Modifier.size(18.dp).background(brown, CircleShape).border(BorderStroke(outline, Color.White), CircleShape)
            .clickable(enabled = visible && enabled, interactionSource = null, indication = null,
                role = Role.Button, onClickLabel = label, onClick = onDelete), contentAlignment = Alignment.Center) {
            Icon(androidx.compose.ui.res.painterResource(R.drawable.ms_close), null, Modifier.size(12.dp), tint = Color.White)
        }
    }
}

private fun movingCategoryPlate(categories: List<RecordingFolder>, positions: Map<String, Rect>, progress: Float): Rect? {
    val p = progress.coerceIn(0f, categories.lastIndex.toFloat())
    val first = floor(p).toInt()
    val a = positions[categories[first].id] ?: return null
    val b = positions[categories[(first + 1).coerceAtMost(categories.lastIndex)].id] ?: a
    val f = p - first
    return Rect(a.topLeft + (b.topLeft - a.topLeft) * f, a.bottomRight + (b.bottomRight - a.bottomRight) * f)
}

@Composable
private fun CategoryLabel(label: String, brown: Color, hovered: Boolean, flow: () -> LayoutCoordinates?, plate: () -> Rect?) {
    var origin by remember { mutableStateOf(Offset.Zero) }
    val mask = remember { Path() }
    Box(contentAlignment = Alignment.Center) {
        Text(label, color = brown, style = MaterialTheme.typography.labelMedium)
        Text(label, color = Color.White, style = MaterialTheme.typography.labelMedium,
            modifier = Modifier.onGloballyPositioned { item -> flow()?.takeIf { it.isAttached }?.let { origin = it.localPositionOf(item, Offset.Zero) } }
                .clearAndSetSemantics { }.drawWithContent {
                    if (hovered) drawContent()
                    else plate()?.let { bounds ->
                        mask.rewind()
                        mask.addRoundRect(RoundRect(Rect(bounds.topLeft - origin, bounds.bottomRight - origin),
                            CornerRadius(bounds.height / 2)))
                        clipPath(mask) { this@drawWithContent.drawContent() }
                    }
                }.graphicsLayer())
    }
}
