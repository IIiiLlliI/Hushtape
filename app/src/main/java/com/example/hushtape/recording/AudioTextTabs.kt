package com.example.hushtape.recording

import androidx.compose.animation.core.spring
import androidx.compose.foundation.Image
import androidx.compose.foundation.interaction.collectIsDraggedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.pager.PagerState
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import com.example.hushtape.R
import com.example.hushtape.ui.ElasticTabBar
import kotlinx.coroutines.launch

@Composable
internal fun AudioTextTabs(pager: PagerState) {
    val scope = rememberCoroutineScope()
    val dragged by pager.interactionSource.collectIsDraggedAsState()
    var followingSwipe by remember { mutableStateOf(false) }
    var selection by remember { mutableIntStateOf(pager.currentPage) }
    LaunchedEffect(pager.currentPage, dragged, pager.isScrollInProgress) {
        if (dragged || !pager.isScrollInProgress) selection = pager.currentPage
    }
    LaunchedEffect(dragged, pager.isScrollInProgress) {
        if (dragged) followingSwipe = true
        else if (!pager.isScrollInProgress) followingSwipe = false
    }
    val entries = listOf("音频" to R.drawable.ms_headphones, "文本" to R.drawable.ms_subtitles)
    ElasticTabBar(selection, entries.size,
        onSelect = { index -> selection = index; scope.launch { pager.animateScrollToPage(index,
            animationSpec = spring(dampingRatio = 0.62f, stiffness = 410f)) } },
        height = 39.dp, containerColor = MaterialTheme.colorScheme.surfaceVariant,
        indicatorColor = MaterialTheme.colorScheme.surface,
        followPosition = { if (dragged || followingSwipe) (pager.currentPage + pager.currentPageOffsetFraction).coerceIn(0f, 1f) else null }) { index, color, modifier ->
        Row(modifier, verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp, Alignment.CenterHorizontally)) {
            Image(painterResource(entries[index].second), null, Modifier.size(19.dp), colorFilter = ColorFilter.tint(color))
            Text(entries[index].first, style = MaterialTheme.typography.labelLarge, color = color)
        }
    }
}
