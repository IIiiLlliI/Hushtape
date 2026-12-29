// 详情页音频／文本标签，把 Pager 的当前位置映射到公共胶囊控件，并将点按动作回写给同一个 Pager。

package com.example.hushtape.feature.detail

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
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.example.hushtape.R
import com.example.hushtape.ui.components.ElasticTabBar
import kotlinx.coroutines.launch

/** 详情页的音频与文本分页。ElasticTabBar 提交目标页，分页器提供实际的滑动进度。 */
@Composable
internal fun AudioTextTabs(pager: PagerState) {
    val scope = rememberCoroutineScope()
    // 区分手动翻页与标签点击触发的程序滚动，避免两套动画反复覆盖选择。
    val dragged by pager.interactionSource.collectIsDraggedAsState()
    var followingSwipe by remember { mutableStateOf(false) }
    var selection by remember { mutableIntStateOf(pager.currentPage) }
    // 手拖时页签跟随 Pager。点页签先写入明确选择，等跳页动画结束才重新采纳 Pager 的最终页号。
    LaunchedEffect(pager.currentPage, dragged, pager.isScrollInProgress) {
        // 手动翻页允许更新选中项，程序滚动期间保留点击目标。
        if (dragged || !pager.isScrollInProgress) selection = pager.currentPage
    }
    // 用户松手后 Pager 可能仍在惯性滚动，保持跟随直到动画停止，避免滑块提前跳到目标页。
    LaunchedEffect(dragged, pager.isScrollInProgress) {
        if (dragged) followingSwipe = true
        else if (!pager.isScrollInProgress) followingSwipe = false
    }
    val entries = listOf(stringResource(R.string.recording_tab_audio) to R.drawable.ms_headphones, stringResource(R.string.recording_tab_text) to R.drawable.ms_subtitles)
    ElasticTabBar(
        selection, entries.size,
        // 点击先提交目标标签，再驱动分页器，过渡中经过的页面不应覆盖目标。
        onSelect = { index ->
            selection = index
            scope.launch {
                pager.animateScrollToPage(index, animationSpec = spring(dampingRatio = 0.62f, stiffness = 410f))
            }
        },
        height = 39.dp, containerColor = MaterialTheme.colorScheme.surfaceVariant,
        indicatorColor = MaterialTheme.colorScheme.surface,
        // 手动滑动时将页码和页内偏移合并为连续索引，其他时段交回 ElasticTabBar 自身动画。
        followPosition = {
            if (dragged || followingSwipe) (pager.currentPage + pager.currentPageOffsetFraction).coerceIn(
                0f,
                1f
            ) else null
        }) { index, color, modifier ->
        Row(
            modifier, verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp, Alignment.CenterHorizontally)
        ) {
            Image(
                painterResource(entries[index].second),
                null,
                Modifier.size(19.dp),
                colorFilter = ColorFilter.tint(color)
            )
            Text(entries[index].first, style = MaterialTheme.typography.labelLarge, color = color)
        }
    }
}
