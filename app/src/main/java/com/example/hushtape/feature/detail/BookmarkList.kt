package com.example.hushtape.feature.detail

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.example.hushtape.R
import com.example.hushtape.feature.recordingTimestamp
import com.example.hushtape.recording.session.RecordingRuntime
import com.example.hushtape.recording.storage.BookmarkStore
import com.example.hushtape.recording.storage.RecordingBookmark
import com.example.hushtape.ui.components.AppBottomSheet
import com.example.hushtape.ui.components.ConfirmationContent
import com.example.hushtape.ui.components.EditableRow
import java.io.IOException
import java.util.UUID
import kotlinx.coroutines.*

internal class BookmarkEditor(private val store: BookmarkStore, private val scope: CoroutineScope) {
    var values by mutableStateOf<List<RecordingBookmark>>(emptyList())
        private set
    var enteringIds by mutableStateOf(emptySet<String>())
    var ready by mutableStateOf(false)
        private set
    var busy by mutableStateOf(false)
        private set
    var error by mutableStateOf(false)
        private set

    suspend fun load() {
        try {
            values = withContext(Dispatchers.IO) { store.load() }
            ready = true
        } catch (_: IOException) {
            error = true
        }
    }

    fun add(time: Long) {
        val mark = RecordingBookmark(UUID.randomUUID().toString(), time.coerceAtLeast(0), "标记 ${values.size + 1}")
        save(values + mark, mark.id)
    }

    fun remove(mark: RecordingBookmark) = save(values - mark)

    fun rename(mark: RecordingBookmark, title: String) =
        save(values.map { if (it.id == mark.id) it.copy(title = title.trim()) else it })

    private fun save(next: List<RecordingBookmark>, addedId: String? = null) {
        if (!ready || busy) return
        busy = true
        error = false
        scope.launch {
            try {
                withContext(Dispatchers.IO) { store.save(next) }
                if (addedId != null) enteringIds += addedId
                values = next.sortedBy { it.time }
            } catch (_: IOException) {
                error = true
            } finally {
                busy = false
            }
        }
    }
}

@Composable
internal fun rememberBookmarkEditor(id: String): BookmarkEditor {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val editor = remember(id) { BookmarkEditor(RecordingRuntime.bookmarks(context, id), scope) }
    LaunchedEffect(editor) { editor.load() }
    return editor
}

/**
 * 标记列表内容，使用可编辑行分离定位、改名与删除操作。
 *
 * editor.values 是已提交的标记，displayed 额外保留退出动画中的行。
 * 回放页提供 seek，实时详情页复用同一列表编辑草稿标记。
 */
@Composable
internal fun BookmarkRows(editor: BookmarkEditor, seek: ((Long) -> Unit)? = null) {
    var editing by remember { mutableStateOf<RecordingBookmark?>(null) }
    var title by remember { mutableStateOf("") }
    if (editor.error) Text("标记读取或保存失败", color = MaterialTheme.colorScheme.error)
    // 数据删除后保留退场中的行，动画结束再移除。按 ID 查找可避免每行遍历整个列表。
    val current = remember(editor.values) { editor.values.associateBy { it.id } }
    val displayed = remember(editor) { mutableStateListOf<RecordingBookmark>() }
    LaunchedEffect(current) {
        val leaving = displayed.filterNot { it.id in current }
        displayed.clear()
        displayed.addAll(editor.values)
        displayed.addAll(leaving)
    }
    for (row in displayed.sortedBy { it.time }) key(row.id) {
        val bookmark = current[row.id] ?: row
        val present = bookmark.id in current
        val transition =
            remember { androidx.compose.animation.core.MutableTransitionState(bookmark.id !in editor.enteringIds) }
        // 数据是否存在决定目标可见性，退出完成前保留行内容供 AnimatedVisibility 绘制。
        transition.targetState = present
        LaunchedEffect(transition.isIdle, transition.currentState) {
            if (transition.isIdle) {
                if (!transition.currentState) displayed.remove(row)
                // 清除已完成入场的标识，后续重组不重复播放新增动画。
                editor.enteringIds = editor.enteringIds - bookmark.id
            }
        }
        AnimatedVisibility(
            visibleState = transition,
            enter = fadeIn(tween(260)) + slideInVertically(tween(260)) { it / 2 },
            exit = fadeOut(tween(180)) + slideOutVertically(tween(180)) { it }
        ) {
            // 编辑入口复制当前标题作为草稿，取消弹窗不修改编辑器的标记集合。
            val update = { editing = bookmark; title = bookmark.title }
            EditableRow(
                bookmark.title,
                recordingTimestamp(bookmark.time),
                R.drawable.ms_turned_in, enabled = !editor.busy && present, onEdit = update,
                // 回放页提供 seek 时整行定位播放头，实时录音页没有可跳转音源，改为打开编辑入口。
                onClick = { if (seek != null) seek(bookmark.time) else update() },
                onDelete = { editor.remove(bookmark) })
        }
    }
    if (editor.values.isNotEmpty()) Spacer(Modifier.height(61.dp))
    val bookmark = editing
    if (bookmark != null) AppBottomSheet({ editing = null }, busy = editor.busy, showHandle = false) {
        ConfirmationContent(
            "重命名标记",
            "标记位置 ${recordingTimestamp(bookmark.time)}",
            "保存名称",
            R.drawable.ms_edit,
            busy = editor.busy,
            confirmEnabled = title.isNotBlank(),
            onDismiss = { editing = null },
            onConfirm = {
                // 按标识替换目标项，允许多个标记具有相同时间或名称。
                editor.rename(bookmark, title)
                editing = null
            },
            input = {
                OutlinedTextField(
                    title,
                    { title = it.take(100) },
                    label = { Text("新名称") },
                    enabled = !editor.busy,
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                    shape = MaterialTheme.shapes.large
                )
            })
    }
}
