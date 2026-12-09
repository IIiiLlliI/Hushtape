package com.example.hushtape.ui

import androidx.annotation.DrawableRes
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.ui.draw.clip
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
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.text.font.FontWeight

@Composable
internal fun PlaybackButton(label: String, @DrawableRes art: Int? = null, text: String? = null,
    primary: Boolean = false, mirrored: Boolean = false, enabled: Boolean = true,
    size: androidx.compose.ui.unit.Dp = if (primary) 64.dp else 48.dp,
    iconSize: androidx.compose.ui.unit.Dp = if (primary) 36.dp else 28.dp,
    whiteBackground: Boolean = false, shadowElevation: androidx.compose.ui.unit.Dp = 0.dp, onClick: () -> Unit) {
    val interactions = remember { MutableInteractionSource() }
    val scale by rememberElasticPressScale(interactions, enabled)
    val foreground = if (primary) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.primary
    Surface(shape = CircleShape, shadowElevation = shadowElevation,
        color = if (primary) MaterialTheme.colorScheme.primary else if (whiteBackground) MaterialTheme.colorScheme.surface else MaterialTheme.colorScheme.secondaryContainer,
        modifier = Modifier.size(size)
            .graphicsLayer { scaleX = scale; scaleY = scale; alpha = if (enabled) 1f else 0.4f }
            .immediateCardPress(interactions, enabled).clip(CircleShape).clickable(enabled = enabled, interactionSource = null, indication = null, onClick = onClick)
            .semantics { contentDescription = label }) {
        Box(contentAlignment = Alignment.Center) {
            if (art == com.example.hushtape.R.drawable.ms_pause || art == com.example.hushtape.R.drawable.ms_play_arrow)
                MorphPlayPause(art == com.example.hushtape.R.drawable.ms_pause, foreground, Modifier.size(iconSize))
            else if (art != null) Image(painterResource(art), null,
                Modifier.size(iconSize).graphicsLayer { scaleX = if (mirrored) -1f else 1f },
                colorFilter = ColorFilter.tint(foreground))
            else Text(text.orEmpty(), color = foreground, fontSize = 14.sp, fontWeight = FontWeight.Bold)
        }
    }
}
