package com.example.hushtape.ui

import androidx.annotation.DrawableRes
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.layout.layout
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.hushtape.R

internal object DesignMetrics {
    val PageInset = 16.dp
    val Gap = 8.dp
    val CardShape = RoundedCornerShape(32.dp)
}

// RecordingApp owns system insets; page content owns this horizontal inset.
internal fun Modifier.designPageInsets(): Modifier = padding(horizontal = DesignMetrics.PageInset)

// Let the scrolling viewport include the page gutters. Cards keep their resting
// inset via contentPadding, with actual space to grow beyond their normal bounds.
internal fun Modifier.expandedListViewport(): Modifier = layout { measurable, constraints ->
    val gutter = DesignMetrics.PageInset.roundToPx()
    val width = constraints.maxWidth
    val child = measurable.measure(constraints.copy(minWidth = width + gutter * 2, maxWidth = width + gutter * 2))
    layout(width, child.height) { child.placeRelative(-gutter, 0) }
}

@Composable
internal fun DesignPage(
    modifier: Modifier = Modifier,
    scrollable: Boolean = false,
    content: @Composable ColumnScope.() -> Unit,
) {
    val scroll = rememberScrollState()
    Column(
        modifier.fillMaxSize().then(if (scrollable) Modifier.verticalScroll(scroll) else Modifier).designPageInsets(),
        verticalArrangement = Arrangement.spacedBy(DesignMetrics.Gap),
        content = content,
    )
}

@Composable
internal fun DesignMessage(message: String, error: Boolean = false) {
    Text(message, style = MaterialTheme.typography.bodySmall,
        color = if (error) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant)
}

@Composable
internal fun DesignEmptyState(title: String, @DrawableRes art: Int? = null, description: String? = null) {
    Column(Modifier.fillMaxWidth().padding(vertical = 32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(DesignMetrics.Gap)) {
        art?.let { DesignArt(it, 170.dp, 150.dp) }
        Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
        description?.let { DesignMessage(it) }
    }
}

@Composable
internal fun DesignSwitchRow(title: String, subtitle: String, @DrawableRes art: Int,
    checked: Boolean, enabled: Boolean = true, onCheckedChange: (Boolean) -> Unit) {
    DesignRow(title, subtitle, art, trailing = {
        Switch(checked, onCheckedChange, enabled = enabled)
    })
}

@Composable
internal fun DesignHeader(title: String, onBack: (() -> Unit)? = null, leading: @Composable () -> Unit = {},
    action: @Composable () -> Unit = {}) {
    DesignTopBar(onBack = onBack, action = action) {
        Row(Modifier.offset(x = if (onBack == null) (-16).dp else 0.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            leading()
            Text(title, style = MaterialTheme.typography.titleLarge, fontSize = if (onBack == null) 25.sp else 19.sp, fontWeight = FontWeight.Bold,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun DesignTopBar(onBack: (() -> Unit)? = null, action: @Composable () -> Unit = {},
    title: @Composable () -> Unit) {
    TopAppBar(
        title = title,
        navigationIcon = {
            if (onBack != null) Box(Modifier.padding(end = 12.dp)) {
                DesignHeaderAction(R.drawable.ms_arrow_back, "返回", filled = true, onClick = onBack)
            }
        },
        actions = { Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) { action() } },
        expandedHeight = 56.dp,
        windowInsets = WindowInsets(0, 0, 0, 0),
        colors = TopAppBarDefaults.topAppBarColors(
            containerColor = Color.Transparent,
            titleContentColor = MaterialTheme.colorScheme.onSurface,
            navigationIconContentColor = MaterialTheme.colorScheme.primary,
            actionIconContentColor = MaterialTheme.colorScheme.primary,
        ),
    )
}



@Composable
internal fun DesignHeaderAction(@DrawableRes art: Int, label: String, enabled: Boolean = true,
    filled: Boolean = false, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val interactions = remember { MutableInteractionSource() }
    val scale by rememberElasticPressScale(interactions, enabled)
    Surface(
        shape = CircleShape, color = if (filled) MaterialTheme.colorScheme.surface else Color.Transparent,
        modifier = modifier.size(40.dp).graphicsLayer { scaleX = scale; scaleY = scale }
            .immediateCardPress(interactions, enabled).clip(CircleShape).clickable(enabled = enabled, interactionSource = null, indication = null,
                onClickLabel = label, onClick = onClick)) {
        Box(Modifier.fillMaxSize(),
            contentAlignment = Alignment.Center) {
            Image(painterResource(art), contentDescription = label,
                modifier = Modifier.size(if (art == R.drawable.ms_arrow_back) 24.dp else 28.dp))
        }
    }
}
