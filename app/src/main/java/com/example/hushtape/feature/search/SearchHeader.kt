// 搜索页的输入、返回和提交交互。首层把查询值与输入焦点交给调用页面管理，复用公共标题栏的视觉规则。

package com.example.hushtape.feature.search

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.hushtape.R
import com.example.hushtape.ui.components.HeaderAction

/**
 * 搜索页顶栏，返回入口与文本输入框共用从首页搜索按钮过渡的几何参数。
 *
 * 首页搜索按钮提供来源边界，输入框提供目标边界。Canvas 负责背景形变，
 * 放大镜图标独立平移，输入与清空操作始终由同一 BasicTextField 所在的内容层承载。
 */
@Composable
internal fun SearchHeader(
    query: String, onQuery: (String) -> Unit, onBack: () -> Unit, onSearch: () -> Unit,
    source: Rect?, progress: () -> Float
) {
    // source 和 target 都是根布局中的像素边界，目标由当前搜索框测量结果更新。
    var target by remember { mutableStateOf<Rect?>(null) }
    val paper = MaterialTheme.colorScheme.surface
    val ink = MaterialTheme.colorScheme.onSurface
    val hint = MaterialTheme.colorScheme.onSurfaceVariant
    val accent = MaterialTheme.colorScheme.primary
    Row(
        Modifier.fillMaxWidth().height(56.dp), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Box(Modifier.graphicsLayer { alpha = progress() }) {
            HeaderAction(
                R.drawable.ms_arrow_back, stringResource(R.string.recording_back), filled = true,
                onClick = onBack
            )
        }
        Box(Modifier.weight(1f).height(40.dp).onGloballyPositioned { target = it.boundsInRoot() }) {
            // 背景与图标分别绘制，以同一过渡进度对齐来源和目标边界。
            Canvas(Modifier.matchParentSize()) {
                val p = progress().coerceIn(0f, 1f)
                val start = source
                val end = target
                val dx =
                    if (start != null && end != null) (start.left - end.left) * (1f - p) else 0f
                val dy = if (start != null && end != null) (start.top - end.top) * (1f - p) else 0f
                val w =
                    if (start != null) start.width + (size.width - start.width) * p else size.width
                val h =
                    if (start != null) start.height + (size.height - start.height) * p else size.height
                drawRoundRect(paper, Offset(dx, dy), Size(w, h), CornerRadius(h / 2))
            }
            Image(
                painterResource(R.drawable.ms_search),
                null,
                Modifier.align(Alignment.CenterStart).padding(start = 14.dp)
                    .size(28.dp).graphicsLayer {
                        val start = source
                        val end = target
                        val p = progress().coerceIn(0f, 1f)
                        // 图标以两端中心点的差值计算平移，缺少任一布局边界时保留目标位置。
                        if (start != null && end != null) {
                            translationX = (start.center.x - end.left - 28.dp.toPx()) * (1f - p)
                            translationY = (start.center.y - end.top - 20.dp.toPx()) * (1f - p)
                            scaleX = 1f
                            scaleY = scaleX
                        }
                    })
            Row(
                Modifier.fillMaxSize().padding(start = 48.dp, end = 12.dp)
                .graphicsLayer { alpha = ((progress() - .3f) / .7f).coerceIn(0f, 1f) }
                .drawWithContent { clipRect(right = size.width * progress()) { this@drawWithContent.drawContent() } },
                verticalAlignment = Alignment.CenterVertically
            ) {
                // 输入框状态由搜索页持有，动画重绘不重置查询内容。
                BasicTextField(
                    query,
                    onValueChange = onQuery,
                    singleLine = true,
                    modifier = Modifier.weight(1f),
                    textStyle = MaterialTheme.typography.bodyMedium.copy(
                        color = ink,
                        fontSize = 14.sp
                    ),
                    cursorBrush = SolidColor(accent),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(onSearch = { onSearch() }),
                    // 占位文字只在查询为空时绘制，输入节点始终保留，避免首字符输入时重建焦点。
                    decorationBox = { input ->
                        Box {
                            if (query.isEmpty()) Text(
                                "搜索录音标题或字幕",
                                color = hint,
                                fontSize = 14.sp,
                                maxLines = 1
                            ); input()
                        }
                    })
                // 清空只提交空查询，页面保留输入框和最近搜索入口。
                if (query.isNotEmpty()) TextButton(
                    onClick = { onQuery("") },
                    contentPadding = PaddingValues(0.dp)
                ) { Text("清除") }
            }
        }
    }
}
