package com.example.hushtape.ui.components

import androidx.annotation.DrawableRes
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.hushtape.R
import com.example.hushtape.ui.motion.rememberPressScale

/**
 * 底部弹窗。主动关闭时保留组件至隐藏动画结束，避免提前移除导致动画中断。
 *
 * ModalBottomSheet 提供遮罩、拖动手柄和圆角容器。内容列统一控制边距与子项间距，
 * 标题、滚动区域和操作按钮由 [content] 提供。录音书签和单选菜单共用此容器。
 *
 * @param onDismiss 通知调用方从组合中移除弹窗。
 * @param busy 为 true 时禁用拖动并拒绝关闭请求。
 * @param dismissRequested 主动关闭请求。忙碌期间的请求会被丢弃，解除忙碌不会自动重试。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun AppBottomSheet(
    onDismiss: () -> Unit, busy: Boolean = false, showHandle: Boolean = true,
    dismissRequested: Boolean = false,
    content: @Composable ColumnScope.() -> Unit
) {
    // 弹窗状态长期持有关闭判断函数，通过 rememberUpdatedState 读取最新的忙碌状态。
    val canDismiss by rememberUpdatedState(!busy)
    val confirmChange =
        remember { { target: SheetValue -> target != SheetValue.Hidden || canDismiss } }
    val sheet = rememberModalBottomSheetState(
        skipPartiallyExpanded = true,
        confirmValueChange = confirmChange
    )
    // 隐藏动画可能跨越多次重组，动画结束时调用最新的关闭回调。
    val dismiss by rememberUpdatedState(onDismiss)
    LaunchedEffect(dismissRequested) {
        if (dismissRequested && canDismiss) {
            sheet.hide()
            // 隐藏可能被阻止，确认弹窗已不可见后再通知页面移除它。
            if (!sheet.isVisible) dismiss()
        }
    }
    // 手势关闭从 onDismissRequest 返回，主动关闭由上方协程在 hide 完成后通知调用方。
    ModalBottomSheet(
        onDismissRequest = { if (canDismiss) onDismiss() },
        sheetState = sheet,
        modifier = Modifier.padding(horizontal = 8.dp),
        shape = RoundedCornerShape(topStart = 40.dp, topEnd = 40.dp),
        containerColor = MaterialTheme.colorScheme.surface,
        dragHandle = if (showHandle) ({ BottomSheetDefaults.DragHandle() }) else null,
        scrimColor = Color.Black.copy(alpha = 0.28f),
        sheetGesturesEnabled = !busy
    ) {
        // 隐藏手柄时由内容列补足顶部留白，避免首项紧贴圆角边缘。
        Column(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .padding(top = if (showHandle) 0.dp else 20.dp, bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp), content = content
        )
    }
}

/**
 * 单选弹窗，按选项与 [selected] 的相等性标记选中项。
 *
 * 播放倍速和离线识别语言选择共用此布局。[AppBottomSheet] 承载可滚动的标题和选项列表，
 * 每个选项由 [MenuRow] 显示，展示文本来自 [label]，回调保留原始选项类型。
 *
 * [onSelect] 在收起动画开始前提交选项，收起期间忽略重复点击。
 * 调用方在 [onDismiss] 中移除弹窗。
 */
@Composable
internal fun <T> SingleChoiceSheet(
    title: String,
    options: List<T>,
    selected: T,
    @DrawableRes art: Int,
    label: (T) -> String,
    onDismiss: () -> Unit,
    onSelect: (T) -> Unit,
) {
    // 收起期间菜单仍在屏幕上，忽略后续点击，防止重复提交。
    var closing by remember { mutableStateOf(false) }
    AppBottomSheet(onDismiss, showHandle = false, dismissRequested = closing) {
        // 标题与选项共用滚动容器，长列表滚动时标题随内容移出视口。
        Column(
            Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            SheetTitle(title)
            for (option in options) {
                MenuRow(label(option), art = art, selected = option == selected) {
                    if (!closing) {
                        onSelect(option)
                        closing = true
                    }
                }
            }
        }
    }
}

/**
 * [selected] 为 null 时显示导航箭头，否则提供单选语义并在选中时显示对勾。
 *
 * 行首为 [AppIcon]，中间标题占用剩余宽度。行尾区分普通入口、已选项和未选项，
 * 未选项不显示尾部图标。[SingleChoiceSheet] 传入明确的布尔值。
 */
@Composable
internal fun MenuRow(
    title: String,
    @DrawableRes art: Int,
    selected: Boolean? = null,
    onClick: () -> Unit
) {
    val interactions = remember { MutableInteractionSource() }
    // 菜单行复用 clickable 的交互源，按下时整行收缩，不使用卡片的弹性拉伸。
    val scale by rememberPressScale(interactions, 0.97f)
    Row(Modifier
        .fillMaxWidth()
        .graphicsLayer { scaleX = scale; scaleY = scale }
        .clip(CircleShape)
        .background(if (selected == true) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainer)
        .then(if (selected != null) Modifier.semantics { this.selected = selected } else Modifier)
        .clickable(
            interactionSource = interactions,
            indication = null,
            role = Role.Button,
            onClick = onClick
        )
        .heightIn(min = 56.dp)
        .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        AppIcon(art, 20.dp)
        Text(
            title,
            Modifier.weight(1f),
            fontSize = 14.sp,
            lineHeight = 20.sp,
            fontWeight = FontWeight.SemiBold
        )
        if (selected == null) AppIcon(R.drawable.ms_chevron_right, 16.dp)
        else if (selected) AppIcon(R.drawable.ms_check_circle, 20.dp)
    }
}
