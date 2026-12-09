package com.example.hushtape.ui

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

internal object CategoryChipStyle {
    val Height = 38.dp
    val HorizontalInset = 14.dp
    val Brown = Color(0xFF804D37)
}

@Composable
internal fun DesignCategoryChip(title: String, onClick: () -> Unit, onLongClick: () -> Unit) {
    val interactions = remember { MutableInteractionSource() }
    val bounce = rememberElasticPressScale(interactions)
    Box(Modifier.height(CategoryChipStyle.Height).graphicsLayer { scaleX = bounce.value; scaleY = bounce.value }
        .background(Color.White, CircleShape).immediateCardPress(interactions)
        .combinedClickable(interactionSource = null, indication = null, role = Role.Button,
            onLongClickLabel = "删除最近搜索", onLongClick = onLongClick, onClick = onClick)
        .padding(horizontal = CategoryChipStyle.HorizontalInset), contentAlignment = Alignment.Center) {
        Text(title, color = CategoryChipStyle.Brown, style = MaterialTheme.typography.labelMedium,
            maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}
