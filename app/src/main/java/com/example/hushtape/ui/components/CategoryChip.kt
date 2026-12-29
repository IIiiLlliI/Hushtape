// 分类胶囊的公用样式和点按、长按入口；手势回调由历史页解释成导航或分类编辑。

package com.example.hushtape.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.hushtape.ui.motion.immediateCardPress
import com.example.hushtape.ui.motion.rememberElasticPressScale

/** 分类栏的尺寸与配色约定，供分类标签和选中背景共用。 */
internal object CategoryChipStyle {
    val Height = 38.dp
    val HorizontalInset = 14.dp
    val Brown = Color(0xFF804D37)
}

/** 分类标签。文字与按压动画由标签绘制，分类排列和当前位置由 CategoryFlow 管理。 */
@Composable
internal fun CategoryChip(title: String, onClick: () -> Unit, onLongClick: () -> Unit) {
    val interactions = remember { MutableInteractionSource() }
    // 交互源在重组间复用，避免按下和释放分别发往不同的动画实例。
    val bounce = rememberElasticPressScale(interactions)
    Box(
        Modifier.height(CategoryChipStyle.Height)
            .graphicsLayer { scaleX = bounce.value; scaleY = bounce.value }
            .background(Color.White, CircleShape).immediateCardPress(interactions)
            // 最近搜索使用短按回填和长按删除，删除确认由搜索页处理。
            .combinedClickable(
                interactionSource = null, indication = null, role = Role.Button,
                onLongClickLabel = "删除最近搜索", onLongClick = onLongClick, onClick = onClick
            )
            .padding(horizontal = CategoryChipStyle.HorizontalInset),
        contentAlignment = Alignment.Center) {
        Text(
            title, color = CategoryChipStyle.Brown, style = MaterialTheme.typography.labelMedium,
            maxLines = 1, overflow = TextOverflow.Ellipsis
        )
    }
}
