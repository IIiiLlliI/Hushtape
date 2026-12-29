package com.example.hushtape.ui.components

import androidx.annotation.DrawableRes
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.hushtape.R
import com.example.hushtape.ui.motion.immediateCardPress
import com.example.hushtape.ui.motion.pressScale
import com.example.hushtape.ui.motion.rememberElasticPressScale

/**
 * 公共装饰图标，按指定宽高绘制 drawable，默认使用正方形。
 * [IconAction]、[LeadingIcon] 和 [MenuRow] 由外层按钮或行文本提供无障碍描述。
 */
@Composable
internal fun AppIcon(
    @DrawableRes art: Int,
    width: Dp,
    height: Dp = width,
    modifier: Modifier = Modifier
) {
    Image(painterResource(art), null, modifier.size(width, height))
}

/**
 * 圆形操作按钮，播放和暂停图标之间使用形变动画。
 *
 * 外层 Surface 提供圆形背景和点击区域，内层 Box 居中放置单个图标。
 * 播放状态由 [art] 指定，播放与暂停共用 [MorphPlayPause]，其他资源由 [AppIcon] 绘制。
 *
 * @param label 供屏幕阅读器朗读的操作名称。
 * @param size 按钮内容区尺寸。外层至少保留 48 dp 的触控区域，达到 54 dp 时使用大图标和底色。
 */
@Composable
internal fun IconAction(
    @DrawableRes art: Int,
    label: String,
    size: Dp = 44.dp,
    enabled: Boolean = true,
    onClick: () -> Unit
) {
    val interactions = remember { MutableInteractionSource() }
    val scale = rememberElasticPressScale(interactions, enabled)
    Surface(
        shape = CircleShape,
        color = if (size >= 54.dp) MaterialTheme.colorScheme.primaryContainer else Color.Transparent,
        modifier = Modifier
            // 最小触控尺寸独立于内容尺寸，缩放只作用于图层。
            .sizeIn(minWidth = 48.dp, minHeight = 48.dp)
            .pressScale(scale)
            .immediateCardPress(interactions, enabled)
            .clip(CircleShape)
            // 按压反馈已由 immediateCardPress 驱动，点击层关闭默认涟漪。
            .clickable(
                enabled = enabled,
                interactionSource = null,
                indication = null,
                onClick = onClick
            )
            .semantics {
                contentDescription = label
                role = Role.Button
            }) {
        Box(Modifier.size(size), contentAlignment = Alignment.Center) {
            val iconSize = if (size >= 54.dp) 32.dp else 26.dp
            // 播放与暂停保留同一个动画组件实例，切换资源时仅更新目标状态。
            if (art == R.drawable.ms_pause || art == R.drawable.ms_play_arrow)
                MorphPlayPause(
                    art == R.drawable.ms_pause,
                    MaterialTheme.colorScheme.primary,
                    Modifier.size(iconSize)
                )
            else AppIcon(art, iconSize)
        }
    }
}

/**
 * 录音历史、转写任务和设置页共用的分组标题。
 * 仅绘制标题文字，与相邻列表项的间距由父布局控制。
 */
@Composable
internal fun SectionTitle(title: String) {
    Text(title, fontSize = 17.sp, fontWeight = FontWeight.Bold)
}

/**
 * 底部弹窗内容区标题，包含上下留白。
 * 由 [SingleChoiceSheet] 或自定义弹窗内容显式插入，[AppBottomSheet] 不预留标题栏。
 */
@Composable
internal fun SheetTitle(title: String) {
    Text(
        title, Modifier.padding(top = 12.dp, bottom = 12.dp), fontSize = 22.sp,
        fontWeight = FontWeight.Bold
    )
}

/**
 * [ListRowContent] 与可编辑行共用的圆形前置图标。
 * 外层 Box 接收调用方的修饰符，内部 [AppIcon] 保持固定尺寸。
 */
@Composable
internal fun LeadingIcon(@DrawableRes art: Int, modifier: Modifier = Modifier) {
    Box(
        modifier
            .size(45.dp)
            .background(MaterialTheme.colorScheme.primaryContainer, CircleShape),
        contentAlignment = Alignment.Center
    ) { AppIcon(art, 26.dp) }
}
