// 统一页面、标题栏和滚动内容布局。根导航处理系统安全区，页面组件负责一致的边距、折叠头部和按钮语义。

package com.example.hushtape.ui.components

import androidx.annotation.DrawableRes
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.layout
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.hushtape.R
import com.example.hushtape.ui.motion.immediateCardPress
import com.example.hushtape.ui.motion.rememberElasticPressScale

// region 页面尺寸与边距

/** 页面与列表共用的边距、间距和圆角。 */
internal object LayoutMetrics {
    val PageInset = 16.dp
    val Gap = 8.dp
    val CardShape = RoundedCornerShape(32.dp)
}

/**
 * 统一页面内容边距，供页面容器和独立列表复用。
 * 系统安全区由 HushtapeApp 处理，此处只追加页面水平边距。
 */
internal fun Modifier.pageInsets(): Modifier = padding(horizontal = LayoutMetrics.PageInset)

/**
 * 为列表两侧的卡片形变保留绘制空间，外层仍按原约束占位。
 * 卡片静止边距由 contentPadding 提供，视口扩展至两侧留白以容纳按压形变。
 */
internal fun Modifier.expandedListViewport(): Modifier = layout { measurable, constraints ->
    val gutter = LayoutMetrics.PageInset.roundToPx()
    val width = constraints.maxWidth
    // 子项宽度增加左右两侧留白，放置时向起始边回移一个 gutter，保持原内容对齐。
    val child = measurable.measure(
        constraints.copy(
            minWidth = width + gutter * 2,
            maxWidth = width + gutter * 2
        )
    )
    layout(width, child.height) { child.placeRelative(-gutter, 0) }
}

// endregion

// region 页面与内容组件

/** 通用纵向页面容器。标题栏和正文由调用方提供，滚动状态保留在页面层。 */
@Composable
internal fun PageLayout(
    modifier: Modifier = Modifier,
    scrollable: Boolean = false,
    content: @Composable ColumnScope.() -> Unit,
) {
    // 普通长页面由外层滚动，内部使用 LazyColumn 的页面自行管理视口和滚动状态。
    val scroll = rememberScrollState()
    Column(
        modifier.fillMaxSize().then(if (scrollable) Modifier.verticalScroll(scroll) else Modifier)
            .pageInsets(),
        verticalArrangement = Arrangement.spacedBy(LayoutMetrics.Gap),
        content = content,
    )
}

@Composable
internal fun InlineMessage(message: String, error: Boolean = false) {
    Text(
        message, style = MaterialTheme.typography.bodySmall,
        color = if (error) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant
    )
}

/** 空状态内容，复用页面的文字层级与内容边距。 */
@Composable
internal fun EmptyState(
    title: String,
    @DrawableRes art: Int? = null,
    description: String? = null
) {
    Column(
        Modifier.fillMaxWidth().padding(vertical = 32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(LayoutMetrics.Gap)
    ) {
        art?.let { AppIcon(it, 170.dp, 150.dp) }
        Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
        description?.let { InlineMessage(it) }
    }
}

/** 在 ListRow 尾部插入 Switch，开关状态由设置页持有。 */
@Composable
internal fun SwitchRow(
    title: String, subtitle: String, @DrawableRes art: Int,
    checked: Boolean, enabled: Boolean = true, onCheckedChange: (Boolean) -> Unit
) {
    // ListRow 只负责图文布局，状态切换统一由尾部 Switch 提交。
    ListRow(title, subtitle, art, trailing = {
        Switch(checked, onCheckedChange, enabled = enabled)
    })
}

// endregion

// region 标题栏与导航操作

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun PageHeader(
    title: String, onBack: (() -> Unit)? = null, action: @Composable () -> Unit = {}
) {
    TopAppBar(
        title = {
            Text(
                title,
                modifier = Modifier.offset(x = if (onBack == null) (-16).dp else 0.dp),
                style = MaterialTheme.typography.titleLarge,
                fontSize = if (onBack == null) 25.sp else 19.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        },
        navigationIcon = {
            // 无返回回调时省略导航按钮，主页标题不预留子页的返回入口。
            if (onBack != null) Box(Modifier.padding(end = 12.dp)) {
                HeaderAction(
                    R.drawable.ms_arrow_back,
                    stringResource(R.string.recording_back),
                    filled = true,
                    onClick = onBack
                )
            }
        },
        actions = {
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) { action() }
        },
        expandedHeight = 56.dp,
        // 顶部系统边距由 HushtapeApp 消费，TopAppBar 不再次添加状态栏高度。
        windowInsets = WindowInsets(0, 0, 0, 0),
        colors = TopAppBarDefaults.topAppBarColors(
            containerColor = Color.Transparent,
            titleContentColor = MaterialTheme.colorScheme.onSurface,
            navigationIconContentColor = MaterialTheme.colorScheme.primary,
            actionIconContentColor = MaterialTheme.colorScheme.primary,
        ),
    )
}


/** 顶栏图标操作。圆形容器提供点击区域，图标仅负责绘制。 */
@Composable
internal fun HeaderAction(
    @DrawableRes art: Int, label: String, enabled: Boolean = true,
    filled: Boolean = false, modifier: Modifier = Modifier, onClick: () -> Unit
) {
    val interactions = remember { MutableInteractionSource() }
    val scale by rememberElasticPressScale(interactions, enabled)
    Surface(
        shape = CircleShape,
        color = if (filled) MaterialTheme.colorScheme.surface else Color.Transparent,
        modifier = modifier.size(40.dp).graphicsLayer { scaleX = scale; scaleY = scale }
            .immediateCardPress(interactions, enabled).clip(CircleShape).clickable(
                enabled = enabled, interactionSource = null, indication = null,
                onClickLabel = label, onClick = onClick
            )) {
        Box(
            Modifier.fillMaxSize(),
            contentAlignment = Alignment.Center
        ) {
            Image(
                painterResource(art), contentDescription = label,
                modifier = Modifier.size(if (art == R.drawable.ms_arrow_back) 24.dp else 28.dp)
            )
        }
    }
}

// endregion
