package com.example.hushtape.ui

import androidx.annotation.DrawableRes
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.hushtape.R

@Composable
internal fun DesignEditableRow(title: String, subtitle: String, @DrawableRes art: Int,
    enabled: Boolean = true, onEdit: () -> Unit, onClick: (() -> Unit)? = null, onDelete: (() -> Unit)? = null) {
    val interactions = remember { MutableInteractionSource() }
    val stretch = rememberElasticPressScale(interactions, enabled)
    Surface(shape = DesignMetrics.CardShape, shadowElevation = 0.dp, modifier = Modifier.fillMaxWidth().immediateCardPress(interactions).cardStretch(stretch)) {
        Row(Modifier.clickable(enabled = enabled, interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = onClick ?: onEdit)
            .padding(start = 8.dp, end = 12.dp, top = 8.dp, bottom = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(11.dp), verticalAlignment = Alignment.CenterVertically) {
            DesignLeadingIcon(art)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(title, Modifier.weight(1f, fill = false), fontSize = 14.sp, lineHeight = 20.sp,
                        fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Box(Modifier.size(28.dp).clip(CircleShape)
                        .clickable(enabled = enabled, role = Role.Button, onClickLabel = "重命名$title", onClick = onEdit),
                        contentAlignment = Alignment.Center) { DesignArt(R.drawable.ms_edit, 18.dp) }
                }
                Text(subtitle, fontSize = 11.sp, lineHeight = 16.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            if (onDelete != null) DesignAction(R.drawable.ms_delete, "删除$title", 32.dp, enabled, onDelete)
        }
    }
}
