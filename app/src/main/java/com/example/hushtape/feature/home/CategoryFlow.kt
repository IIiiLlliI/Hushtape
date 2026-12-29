// 首页分类的布局和命中投影。拖拽命中依赖可见根坐标，移动底板绘制依赖父布局局部坐标，转换发生在页面层。

package com.example.hushtape.feature.home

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
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.LookaheadScope
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.dp
import com.example.hushtape.R
import com.example.hushtape.recording.storage.RecordingFolder
import com.example.hushtape.ui.components.CategoryChipStyle
import com.example.hushtape.ui.motion.immediateCardPress
import com.example.hushtape.ui.motion.rememberElasticPressScale
import kotlin.math.floor

/**
 * 分类栏。分类标签、选中底板与编辑操作共用布局坐标，拖放命中区域交给分类编辑器。
 *
 * FlowRow 负责分类换行。底板和文字高亮共用 movingCategoryPlate 的插值矩形，
 * 删除按钮单独参与命中测试，分类移动由上层 RecordingList 提交。
 */
@OptIn(ExperimentalLayoutApi::class, ExperimentalSharedTransitionApi::class)
@Composable
internal fun CategoryFlow(
    folders: List<RecordingFolder>, selected: String?, editor: ClassificationEditor,
    progress: () -> Float, onEdit: () -> Unit, onAdd: () -> Unit, onSelect: (String?) -> Unit,
    onDelete: (RecordingFolder) -> Unit
) {
    // 默认入口与用户分类共用分页顺序，底板插值按此顺序查找相邻标签。
    val categories = listOf(RecordingFolder("", "未分类")) + folders
    // positions 用于移动底板的局部坐标；editor 的 categoryBounds 是指针命中用的根坐标。布局变化时分别更新。
    val positions = remember { mutableStateMapOf<String, Rect>() }
    val flowCoordinates = remember { arrayOfNulls<LayoutCoordinates>(1) }
    // 拖动录音期间固定目标布局，防止分类位置变化使指针命中错误目标。
    val animateLayout = editor.gathered.isEmpty()
    val outline = with(LocalDensity.current) { 2f.toDp() }
    val showBadges = editor.editing && editor.selected.isEmpty() && editor.gathered.isEmpty()
    LookaheadScope {
        val lookahead = this
        Box(
            Modifier.fillMaxWidth()
                .then(if (animateLayout) Modifier.animateContentSize() else Modifier)
                // 分类换行改变容器高度，放置完成后同步更新当前可见投放区域。
                .padding(bottom = 8.dp).onGloballyPositioned {
                flowCoordinates[0] = it
                editor.categoryViewport = it.boundsInRoot()
            }) {
            // 背景层不参与标签测量，先按各项边界绘制底色，再叠加随分页移动的选中底板。
            Box(Modifier.matchParentSize().drawBehind {
                categories.forEach { category ->
                    positions[category.id]?.let { bounds ->
                        drawRoundRect(
                            Color.White,
                            bounds.topLeft,
                            Size(bounds.width, bounds.height),
                            CornerRadius(bounds.height / 2)
                        )
                    }
                }
                movingCategoryPlate(categories, positions, progress())?.let { bounds ->
                    drawRoundRect(
                        CategoryChipStyle.Brown,
                        bounds.topLeft,
                        Size(bounds.width, bounds.height),
                        CornerRadius(bounds.height / 2)
                    )
                }
            })
            // 编辑和新增入口与分类项共同换行，但不计入分页索引。
            FlowRow(
                Modifier.fillMaxWidth().padding(horizontal = 5.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                CategoryAction(
                    if (editor.editing) R.drawable.ms_close else R.drawable.ms_grid_view,
                    if (editor.editing) "退出分类编辑" else "编辑分类", !editor.busy,
                    Modifier.then(if (animateLayout) Modifier.animateBounds(lookahead) else Modifier)
                        .padding(top = 7.dp, end = 4.dp), onEdit
                )
                CategoryAction(
                    R.drawable.ms_add, "添加分类", !editor.busy && editor.gathered.isEmpty(),
                    Modifier.then(if (animateLayout) Modifier.animateBounds(lookahead) else Modifier)
                        .padding(top = 7.dp, end = 4.dp), onAdd
                )
                for (category in categories) key(category.id) {
                    val interactions = remember { MutableInteractionSource() }
                    val bounce = rememberElasticPressScale(interactions, !editor.busy)
                    Box(
                        Modifier.then(if (animateLayout) Modifier.animateBounds(lookahead) else Modifier)
                            .padding(top = 7.dp, end = 4.dp)
                    ) {
                        Box(
                            Modifier.height(CategoryChipStyle.Height)
                                .graphicsLayer { scaleX = bounce.value; scaleY = bounce.value }
                                .onGloballyPositioned {
                                    // 将标签的两个角转换到分类栏坐标系，换行后底板可同时跟随横向和纵向位移。
                                    val flow = flowCoordinates[0]
                                    if (flow != null && flow.isAttached)
                                        positions[category.id] = Rect(
                                            flow.localPositionOf(it, Offset.Zero),
                                            flow.localPositionOf(
                                                it,
                                                Offset(
                                                    it.size.width.toFloat(),
                                                    it.size.height.toFloat()
                                                )
                                            )
                                        )
                                    editor.categoryBounds[category.id] = it.boundsInRoot()
                                    // 分类位置发生变化时按当前指针重新命中，即使指针静止也能更新悬停目标。
                                    if (editor.gathered.isNotEmpty()) editor.updatePointer(editor.pointer)
                                }
                                .background(
                                    if (editor.hovered == category.id) CategoryChipStyle.Brown else Color.Transparent,
                                    CircleShape
                                )
                                .immediateCardPress(interactions)
                                .clickable(
                                    enabled = !editor.busy && editor.gathered.isEmpty(),
                                    interactionSource = null,
                                    indication = null,
                                    role = Role.Tab
                                ) { onSelect(category.id.ifEmpty { null }) }
                                .padding(horizontal = CategoryChipStyle.HorizontalInset),
                            contentAlignment = Alignment.Center) {
                            CategoryLabel(
                                category.title,
                                editor.hovered == category.id,
                                { flowCoordinates[0] }) {
                                movingCategoryPlate(categories, positions, progress())
                            }
                        }
                        // 删除入口位于标签上层，独立处理点击，不触发分页。
                        CategoryDeleteBadge(
                            showBadges && category.id.isNotEmpty(), !editor.busy,
                            outline, Modifier.align(Alignment.TopEnd).offset(7.dp, (-7).dp),
                            "删除分类${category.title}"
                        ) { onDelete(category) }
                    }
                    // 分类移除时同时清理绘制缓存与投放区域，避免旧坐标被下次拖动命中。
                    DisposableEffect(category.id) {
                        onDispose {
                            positions.remove(category.id); editor.categoryBounds.remove(
                            category.id
                        )
                        }
                    }
                }
            }
        }
    }
}

/** 分类栏的独立操作按钮，与分类选择区分开处理点击。 */
@Composable
private fun CategoryAction(
    art: Int,
    label: String,
    enabled: Boolean,
    modifier: Modifier,
    onClick: () -> Unit
) {
    val interactions = remember { MutableInteractionSource() }
    val bounce = rememberElasticPressScale(interactions, enabled)
    Box(modifier.size(38.dp).graphicsLayer { scaleX = bounce.value; scaleY = bounce.value }
        .background(Color(0xFF804D37), CircleShape).immediateCardPress(interactions, enabled)
        .clickable(
            enabled = enabled, interactionSource = null, indication = null, role = Role.Button,
            onClickLabel = label, onClick = onClick
        ), contentAlignment = Alignment.Center) {
        Icon(
            androidx.compose.ui.res.painterResource(art),
            null,
            Modifier.size(24.dp),
            tint = Color.White
        )
    }
}

/** 编辑模式的删除入口，删除确认由录音库容器承载。 */
@Composable
private fun CategoryDeleteBadge(
    visible: Boolean, enabled: Boolean,
    outline: androidx.compose.ui.unit.Dp, modifier: Modifier, label: String, onDelete: () -> Unit
) {
    AnimatedVisibility(
        visible, modifier = modifier,
        enter = fadeIn(tween(160)) + scaleIn(spring(dampingRatio = .65f), initialScale = .45f),
        exit = fadeOut(tween(120)) + scaleOut(tween(120), targetScale = .45f)
    ) {
        Box(
            Modifier.size(18.dp).background(CategoryChipStyle.Brown, CircleShape)
                .border(BorderStroke(outline, Color.White), CircleShape)
                .clickable(
                    // 退出动画完成前按钮仍在组合中，点击资格必须与可见目标同步撤销。
                    enabled = visible && enabled, interactionSource = null, indication = null,
                    role = Role.Button, onClickLabel = label, onClick = onDelete
                ), contentAlignment = Alignment.Center
        ) {
            Icon(
                androidx.compose.ui.res.painterResource(R.drawable.ms_close),
                null,
                Modifier.size(12.dp),
                tint = Color.White
            )
        }
    }
}

/** 根据分页进度计算选中底板的位置与尺寸，适配宽度不同的分类。 */
private fun movingCategoryPlate(
    categories: List<RecordingFolder>,
    positions: Map<String, Rect>,
    progress: Float
): Rect? {
    val p = progress.coerceIn(0f, categories.lastIndex.toFloat())
    val first = floor(p).toInt()
    val a = positions[categories[first].id] ?: return null
    val b = positions[categories[(first + 1).coerceAtMost(categories.lastIndex)].id] ?: a
    // 相邻分类矩形共用分页器的小数进度，宽度和位置同步插值。
    val f = p - first
    return Rect(
        a.topLeft + (b.topLeft - a.topLeft) * f,
        a.bottomRight + (b.bottomRight - a.bottomRight) * f
    )
}

/** 分类文字层，跟随选中区域更新前景色。 */
@Composable
private fun CategoryLabel(
    label: String,
    hovered: Boolean,
    flow: () -> LayoutCoordinates?,
    plate: () -> Rect?
) {
    var origin by remember { mutableStateOf(Offset.Zero) }
    val mask = remember { Path() }
    Box(contentAlignment = Alignment.Center) {
        // 两层文字共用字号和对齐。普通层保留完整标签，高亮层只显示选中底板覆盖的部分。
        Text(label, color = CategoryChipStyle.Brown, style = MaterialTheme.typography.labelMedium)
        Text(
            label, color = Color.White, style = MaterialTheme.typography.labelMedium,
            modifier = Modifier.onGloballyPositioned { item ->
                flow()?.takeIf { it.isAttached }
                    ?.let { origin = it.localPositionOf(item, Offset.Zero) }
            }
                .clearAndSetSemantics { }.drawWithContent {
                    if (hovered) drawContent()
                    else plate()?.let { bounds ->
                        // 底板矩形相对分类栏，裁剪路径相对文字图层，减去文字原点后再构造遮罩。
                        mask.rewind()
                        mask.addRoundRect(
                            RoundRect(
                                Rect(bounds.topLeft - origin, bounds.bottomRight - origin),
                                CornerRadius(bounds.height / 2)
                            )
                        )
                        clipPath(mask) { this@drawWithContent.drawContent() }
                    }
                }.graphicsLayer()
        )
    }
}
