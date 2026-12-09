package com.example.hushtape.recording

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
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.hushtape.R
import com.example.hushtape.ui.DesignHeaderAction

@Composable
internal fun SearchHeader(query: String, onQuery: (String) -> Unit, onBack: () -> Unit, onSearch: () -> Unit,
    source: Rect?, progress: () -> Float) {
    var target by remember { mutableStateOf<Rect?>(null) }
    val paper = MaterialTheme.colorScheme.surface
    val ink = MaterialTheme.colorScheme.onSurface
    val hint = MaterialTheme.colorScheme.onSurfaceVariant
    val accent = MaterialTheme.colorScheme.primary
    Row(Modifier.fillMaxWidth().height(56.dp), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Box(Modifier.graphicsLayer { alpha = progress() }) {
            DesignHeaderAction(R.drawable.ms_arrow_back, "返回", filled = true,
                onClick = onBack)
        }
        Box(Modifier.weight(1f).height(40.dp).onGloballyPositioned { target = it.boundsInRoot() }) {
            Canvas(Modifier.matchParentSize()) {
                val p = progress().coerceIn(0f, 1f)
                val start = source
                val end = target
                val dx = if (start != null && end != null) (start.left - end.left) * (1f - p) else 0f
                val dy = if (start != null && end != null) (start.top - end.top) * (1f - p) else 0f
                val w = if (start != null) start.width + (size.width - start.width) * p else size.width
                val h = if (start != null) start.height + (size.height - start.height) * p else size.height
                drawRoundRect(paper, Offset(dx, dy), Size(w, h), CornerRadius(h / 2))
            }
            Image(painterResource(R.drawable.ms_search), null, Modifier.align(Alignment.CenterStart).padding(start = 14.dp)
                .size(28.dp).graphicsLayer {
                    val start = source
                    val end = target
                    val p = progress().coerceIn(0f, 1f)
                    if (start != null && end != null) {
                        translationX = (start.center.x - end.left - 28.dp.toPx()) * (1f - p)
                        translationY = (start.center.y - end.top - 20.dp.toPx()) * (1f - p)
                        scaleX = 1f
                        scaleY = scaleX
                    }
                })
            Row(Modifier.fillMaxSize().padding(start = 48.dp, end = 12.dp)
                .graphicsLayer { alpha = ((progress() - .3f) / .7f).coerceIn(0f, 1f) }
                .drawWithContent { clipRect(right = size.width * progress()) { this@drawWithContent.drawContent() } },
                verticalAlignment = Alignment.CenterVertically) {
                BasicTextField(query, onValueChange = onQuery, singleLine = true, modifier = Modifier.weight(1f),
                    textStyle = MaterialTheme.typography.bodyMedium.copy(color = ink, fontSize = 14.sp),
                    cursorBrush = SolidColor(accent), keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(onSearch = { onSearch() }),
                    decorationBox = { input ->
                        Box { if (query.isEmpty()) Text("搜索录音标题或字幕", color = hint, fontSize = 14.sp, maxLines = 1); input() }
                    })
                if (query.isNotEmpty()) TextButton(onClick = { onQuery("") }, contentPadding = PaddingValues(0.dp)) { Text("清除") }
            }
        }
    }
}
