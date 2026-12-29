// 回放控制按钮的共用造型、按压反馈与语义。快进、倍速和播放等具体动作由上层回调提供。

package com.example.hushtape.ui.components

import androidx.annotation.DrawableRes
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.hushtape.ui.motion.immediateCardPress
import com.example.hushtape.ui.motion.rememberElasticPressScale

/** 详情页的圆形回放控件。外层处理点击、按压和无障碍语义，内容区按操作类型决定图标。 */
@Composable
internal fun PlaybackButton(
    label: String,
    @DrawableRes art: Int? = null,
    text: String? = null,
    primary: Boolean = false,
    mirrored: Boolean = false,
    enabled: Boolean = true,
    size: androidx.compose.ui.unit.Dp = if (primary) 64.dp else 48.dp,
    iconSize: androidx.compose.ui.unit.Dp = if (primary) 36.dp else 28.dp,
    whiteBackground: Boolean = false,
    shadowElevation: androidx.compose.ui.unit.Dp = 0.dp,
    onClick: () -> Unit
) {
    val interactions = remember { MutableInteractionSource() }
    val scale by rememberElasticPressScale(interactions, enabled)
    // 主操作决定图标前景色，Surface 统一管理圆形底色和触控范围。
    val foreground =
        if (primary) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.primary
    Surface(
        shape = CircleShape, shadowElevation = shadowElevation,
        color = if (primary) MaterialTheme.colorScheme.primary else if (whiteBackground) MaterialTheme.colorScheme.surface else MaterialTheme.colorScheme.secondaryContainer,
        modifier = Modifier.size(size)
            .graphicsLayer { scaleX = scale; scaleY = scale; alpha = if (enabled) 1f else 0.4f }
            .immediateCardPress(interactions, enabled).clip(CircleShape).clickable(
                enabled = enabled,
                interactionSource = null,
                indication = null,
                onClick = onClick
            )
            .semantics { contentDescription = label }) {
        // 内容区由图标资源或倍速文本占用，外层按钮统一处理点击与无障碍标签。
        Box(contentAlignment = Alignment.Center) {
            // 播放和暂停复用 MorphPlayPause，其他操作维持静态图标。
            if (art == com.example.hushtape.R.drawable.ms_pause || art == com.example.hushtape.R.drawable.ms_play_arrow)
                MorphPlayPause(
                    art == com.example.hushtape.R.drawable.ms_pause,
                    foreground,
                    Modifier.size(iconSize)
                )
            else if (art != null) Image(
                painterResource(art), null,
                Modifier.size(iconSize).graphicsLayer { scaleX = if (mirrored) -1f else 1f },
                colorFilter = ColorFilter.tint(foreground)
            )
            else Text(
                text.orEmpty(),
                color = foreground,
                fontSize = 14.sp,
                fontWeight = FontWeight.Bold
            )
        }
    }
}
