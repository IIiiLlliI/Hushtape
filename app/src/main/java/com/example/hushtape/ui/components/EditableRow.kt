// 标记或可编辑项目的共用行，统一标题、编辑入口及尾部动作的结构。

package com.example.hushtape.ui.components

import androidx.annotation.DrawableRes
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
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.hushtape.R
import com.example.hushtape.ui.motion.cardStretch
import com.example.hushtape.ui.motion.immediateCardPress
import com.example.hushtape.ui.motion.rememberElasticPressScale

/** 可编辑列表行。行首图标、主副标题、编辑入口和尾部操作共享卡片背景。 */
@Composable
internal fun EditableRow(
    title: String,
    subtitle: String,
    @DrawableRes art: Int,
    enabled: Boolean = true,
    onEdit: () -> Unit,
    onClick: (() -> Unit)? = null,
    onDelete: (() -> Unit)? = null
) {
    val interactions = remember { MutableInteractionSource() }
    val stretch = rememberElasticPressScale(interactions, enabled)
    Surface(
        shape = LayoutMetrics.CardShape,
        shadowElevation = 0.dp,
        modifier = Modifier.fillMaxWidth().immediateCardPress(interactions).cardStretch(stretch)
    ) {
        // 整行形变作用在内容容器上，内部操作仍各自处理点击。
        Row(
            Modifier.clickable(
                enabled = enabled,
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                // 回放标记使用自定义整行定位操作，未提供时整行与铅笔入口共用编辑回调。
                onClick = onClick ?: onEdit
            )
                .padding(start = 8.dp, end = 12.dp, top = 8.dp, bottom = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(11.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            LeadingIcon(art)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                // 编辑入口与标题同行，副标题独占下方文字区域。
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Text(
                        title,
                        Modifier.weight(1f, fill = false),
                        fontSize = 14.sp,
                        lineHeight = 20.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    // 编辑图标拥有独立点击语义，避免点击铅笔同时触发整行的播放定位。
                    Box(
                        Modifier.size(28.dp).clip(CircleShape)
                            .clickable(
                                enabled = enabled,
                                role = Role.Button,
                                onClickLabel = "重命名$title",
                                onClick = onEdit
                            ),
                        contentAlignment = Alignment.Center
                    ) { AppIcon(R.drawable.ms_edit, 18.dp) }
                }
                Text(
                    subtitle,
                    fontSize = 11.sp,
                    lineHeight = 16.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            // 删除入口仅在调用方提供操作时占位，草稿名称行无需保留空白按钮。
            if (onDelete != null) IconAction(
                R.drawable.ms_delete,
                "删除$title",
                32.dp,
                enabled,
                onDelete
            )
        }
    }
}
