package com.example.hushtape.ui.components

import androidx.annotation.DrawableRes
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.semantics.text
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.hushtape.R
import com.example.hushtape.ui.motion.cardStretch
import com.example.hushtape.ui.motion.immediateCardPress
import com.example.hushtape.ui.motion.rememberElasticPressScale
import com.example.hushtape.ui.theme.HushtapeMotion

/**
 * 带可选图标和尾部操作区的列表行。默认说明由 [subtitle] 和 [status] 拼接。
 *
 * [ListRowContent] 负责图标、标题、说明和尾部控件的布局。
 * 可点击行额外包裹手势层，由外层 Box 识别点击和长按，内层 Surface 执行形变。
 *
 * @param highlighted 控制卡片底色，独立于按压动画。
 * @param onClick 为空时整行不处理点击或长按，尾部控件仍可自行响应。
 * @param supportingContent 自定义标题下方的内容。提供后会替代副标题和状态文字。
 * @param trailing 行尾内容，默认显示向右箭头。
 */
@Composable
internal fun ListRow(
    title: String, subtitle: String? = null, @DrawableRes art: Int? = null,
    highlighted: Boolean = false, onClick: (() -> Unit)? = null,
    modifier: Modifier = Modifier, artModifier: Modifier = Modifier, status: String? = null,
    onLongClick: (() -> Unit)? = null,
    onLongClickLabel: String = "录音操作",
    supportingContent: (@Composable () -> Unit)? = null,
    trailing: @Composable RowScope.() -> Unit = { AppIcon(R.drawable.ms_chevron_right, 19.dp) }
) {
    val color =
        if (highlighted) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surface
    // 静态行省略整行手势层，尾部开关等子控件保留自己的输入处理。
    if (onClick == null) {
        Surface(
            modifier = modifier,
            shape = LayoutMetrics.CardShape,
            color = color,
            shadowElevation = 0.dp
        ) {
            ListRowContent(title, subtitle, art, artModifier, status, supportingContent, trailing)
        }
    } else {
        val interactions = remember { MutableInteractionSource() }
        val scale = rememberElasticPressScale(interactions)
        // 形变和点击使用独立的交互源，避免同一次按下被两处重复发送给动画。
        Box(
            modifier
                .immediateCardPress(interactions)
                .combinedClickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = onClick,
                    onLongClickLabel = if (onLongClick != null) onLongClickLabel else null,
                    onLongClick = onLongClick
                )
        ) {
            // 仅拉伸卡片内容，外层 Box 的手势范围与列表占位保持不变。
            Surface(
                modifier = Modifier.cardStretch(scale),
                shape = LayoutMetrics.CardShape,
                color = color,
                shadowElevation = 0.dp
            ) {
                ListRowContent(
                    title,
                    subtitle,
                    art,
                    artModifier,
                    status,
                    supportingContent,
                    trailing
                )
            }
        }
    }
}

/**
 * 整行共用一个勾选事件入口。[onCheckedChange] 仅提交变更，勾选状态由 [checked] 决定。
 *
 * 录音历史、批量转写和导出页面共用。复用 [ListRowContent] 的图文布局，
 * 用 Checkbox 替换普通行的尾部箭头。外层 Box 统一提供勾选语义和点击区域。
 */
@Composable
internal fun CheckRow(
    title: String,
    subtitle: String,
    @DrawableRes art: Int,
    checked: Boolean,
    enabled: Boolean = true,
    onCheckedChange: (Boolean) -> Unit,
) {
    val interactions = remember { MutableInteractionSource() }
    val scale = rememberElasticPressScale(interactions, enabled)
    val selectionState =
        stringResource(if (checked) R.string.selection_checked else R.string.selection_unchecked)
    Box(
        Modifier
            .immediateCardPress(interactions)
            .semantics { stateDescription = selectionState }
            .toggleable(
                value = checked,
                enabled = enabled,
                role = Role.Checkbox,
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onValueChange = onCheckedChange,
            )
    ) {
        Surface(
            modifier = Modifier.cardStretch(scale),
            shape = LayoutMetrics.CardShape,
            color = MaterialTheme.colorScheme.surface,
            shadowElevation = 0.dp
        ) {
            ListRowContent(title, subtitle, art) {
                Checkbox(
                    checked = checked,
                    // 整行已处理切换事件，复选框只展示状态。
                    onCheckedChange = null,
                    modifier = Modifier.size(48.dp),
                    enabled = enabled,
                )
            }
        }
    }
}

/**
 * [ListRow] 和 [CheckRow] 的共享内容布局，不持有点击或选择状态。
 *
 * 行首为可选的 [LeadingIcon]，中间为标题和辅助内容，行尾由 [trailing] 填充。
 * 外层组件提供卡片背景、形变和手势处理。
 */
@Composable
private fun ListRowContent(
    title: String,
    subtitle: String?,
    @DrawableRes art: Int?,
    artModifier: Modifier = Modifier,
    status: String? = null,
    supportingContent: (@Composable () -> Unit)? = null,
    trailing: @Composable RowScope.() -> Unit
) {
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 61.dp)
            .padding(start = 8.dp, end = 14.dp, top = 8.dp, bottom = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(11.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        art?.let {
            LeadingIcon(it, artModifier)
        }
        // 仅文字列参与剩余宽度分配，长标题截断时仍保留尾部操作区。
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                title,
                fontSize = 14.sp,
                lineHeight = 20.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            // 自定义辅助内容接管整个说明区，不参与默认文本的淡入淡出。
            if (supportingContent != null) supportingContent()
            else if (subtitle != null || status != null) {
                val metadata = listOfNotNull(subtitle, status).joinToString(" · ")
                // 副标题和状态合并为同一个动画目标，避免两段文字独立切换时出现新旧状态混排。
                Crossfade(
                    metadata,
                    animationSpec = tween(HushtapeMotion.SelectionMillis),
                    label = "row metadata"
                ) { text ->
                    // 过渡期间旧文本和新文本同时存在，各自绘制 Crossfade 传入的快照。
                    Text(
                        text,
                        fontSize = 11.sp,
                        lineHeight = 16.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = if (status == null) 2 else 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
        Row(
            Modifier.heightIn(max = 45.dp),
            verticalAlignment = Alignment.CenterVertically,
            content = trailing
        )
    }
}

/**
 * 录音历史的多选操作栏，由 [SecondaryButton] 清空选择，[PrimaryButton] 提交操作。
 *
 * 存储失败时仍可清空选择，确认按钮单独受 [canConfirm] 控制。
 */
@Composable
internal fun SelectionBar(
    count: Int,
    actionLabel: String,
    onClear: () -> Unit,
    onConfirm: () -> Unit,
    canConfirm: Boolean = true
) {
    val enabled = count > 0
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        SecondaryButton(onClick = onClear, enabled = enabled) { Text("清空") }
        PrimaryButton(
            onClick = onConfirm,
            enabled = enabled && canConfirm,
            modifier = Modifier.weight(1f)
        ) {
            AnimatedContent(
                targetState = actionLabel,
                // 文案过渡期间只向无障碍服务暴露最新标签，避免同时朗读新旧文本。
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
