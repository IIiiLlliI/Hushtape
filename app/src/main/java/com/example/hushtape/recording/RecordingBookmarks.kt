package com.example.hushtape.recording

import android.util.AtomicFile
import com.example.hushtape.R
import com.example.hushtape.ui.*
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.*
import java.io.*
import java.util.UUID

internal val bookmarkFileLock = Any()

internal data class RecordingBookmark(val id: String, val time: Long, val title: String)
internal fun writeBookmarks(output: OutputStream, values: List<RecordingBookmark>) {
    val data = DataOutputStream(output)
    data.writeInt(1); data.writeInt(values.size)
    for (value in values) { require(value.time >= 0 && value.title.length <= 100); data.writeUTF(value.id); data.writeLong(value.time); data.writeUTF(value.title) }
    data.flush()
}
internal fun readBookmarks(input: InputStream): List<RecordingBookmark> {
    val data = DataInputStream(input)
    if (data.readInt() != 1) throw IOException("Invalid bookmark version")
    val count = data.readInt()
    if (count !in 0..10000) throw IOException("Invalid bookmark count")
    return List(count) { RecordingBookmark(data.readUTF(), data.readLong(), data.readUTF()).also {
        if (it.time < 0 || it.title.length > 100) throw IOException("Invalid bookmark")
    } }.sortedBy { it.time }
}

internal class BookmarkEditor {
    var values by mutableStateOf<List<RecordingBookmark>>(emptyList())
    var enteringIds by mutableStateOf(setOf<String>())
    var ready by mutableStateOf(false)
    var busy by mutableStateOf(false)
    var error by mutableStateOf(false)
    lateinit var save: (List<RecordingBookmark>) -> Unit

    fun add(time: Long) {
        save(values + RecordingBookmark(UUID.randomUUID().toString(), time.coerceAtLeast(0), "标记 ${values.size + 1}"))
    }
}

@Composable
internal fun rememberBookmarkEditor(id: String): BookmarkEditor {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val editor = remember(id) { BookmarkEditor() }
    val directory = remember(context) { File(context.noBackupFilesDir, "recordings") }
    val file = remember(id) { AtomicFile(File(directory, "$id.bookmarks")) }
    LaunchedEffect(id) {
        try {
            editor.values = withContext(Dispatchers.IO) {
                synchronized(bookmarkFileLock) {
                    try { file.openRead().use(::readBookmarks) }
                    catch (_: FileNotFoundException) { emptyList() }
                }
            }
            editor.ready = true
        } catch (_: IOException) { editor.error = true }
    }
    editor.save = save@{ next ->
        if (!editor.ready || editor.busy) return@save
        val addedIds = next.mapTo(hashSetOf()) { it.id } - editor.values.mapTo(hashSetOf()) { it.id }
        editor.busy = true
        editor.error = false
        scope.launch {
            try {
                withContext(Dispatchers.IO) {
                    if (next.size > 10000) throw IOException("Too many bookmarks")
                    synchronized(bookmarkFileLock) {
                        if (!File(directory, id).isFile && !File(directory, "$id.part").isFile)
                            throw IOException("Recording no longer exists")
                        val stream = file.startWrite()
                        try {
                            writeBookmarks(stream, next)
                            file.finishWrite(stream)
                        } catch (e: Exception) {
                            file.failWrite(stream)
                            throw e
                        }
                    }
                }
                editor.enteringIds = editor.enteringIds + addedIds
                editor.values = next.sortedBy { it.time }
            } catch (e: CancellationException) {
                throw e
            } catch (_: IOException) {
                editor.error = true
            } finally {
                editor.busy = false
            }
        }
    }
    return editor
}

@Composable
internal fun BookmarkRows(editor: BookmarkEditor, live: Boolean, seek: ((Long) -> Unit)? = null) {
    var editing by remember { mutableStateOf<RecordingBookmark?>(null) }
    var title by remember { mutableStateOf("") }
    if (editor.error) Text("标记读取或保存失败", color = MaterialTheme.colorScheme.error)
    val displayed = remember(editor) { mutableStateListOf<RecordingBookmark>() }
    SideEffect {
        editor.values.forEach { current ->
            val index = displayed.indexOfFirst { it.id == current.id }
            if (index < 0) displayed.add(current)
            else if (displayed[index] != current) displayed[index] = current
        }
    }
    for (bookmark in displayed.sortedBy { it.time }) key(bookmark.id) {
        val present = editor.values.any { it.id == bookmark.id }
        val transition = remember { androidx.compose.animation.core.MutableTransitionState(bookmark.id !in editor.enteringIds) }
        transition.targetState = present
        LaunchedEffect(transition.isIdle, transition.currentState) {
            if (transition.isIdle) {
                if (!transition.currentState) displayed.removeAll { it.id == bookmark.id }
                editor.enteringIds = editor.enteringIds - bookmark.id
            }
        }
        androidx.compose.animation.AnimatedVisibility(visibleState = transition,
            enter = androidx.compose.animation.fadeIn(androidx.compose.animation.core.tween(260)) +
                androidx.compose.animation.slideInVertically(androidx.compose.animation.core.tween(260)) { it / 2 },
            exit = androidx.compose.animation.fadeOut(androidx.compose.animation.core.tween(180)) +
                androidx.compose.animation.slideOutVertically(androidx.compose.animation.core.tween(180)) { it }) {
            val update = { editing = bookmark; title = bookmark.title }
            DesignEditableRow(bookmark.title,
                String.format(java.util.Locale.ROOT, "%02d:%02d.%02d", bookmark.time / 60000, bookmark.time / 1000 % 60, bookmark.time % 1000 / 10),
                R.drawable.ms_turned_in, enabled = !editor.busy && present, onEdit = update,
                onClick = { if (seek != null) seek(bookmark.time) else update() },
                onDelete = { editor.save(editor.values - bookmark) })
        }
    }
    if (editor.values.isNotEmpty()) Spacer(Modifier.height(61.dp))
    val bookmark = editing
    if (bookmark != null) DesignSheet({ editing = null }, busy = editor.busy, showHandle = false) {
        DesignConfirmationContent("重命名标记", "标记位置 ${recordingTimestamp(bookmark.time)}", "保存名称",
            R.drawable.ms_edit, busy = editor.busy, confirmEnabled = title.isNotBlank(),
            onDismiss = { editing = null }, onConfirm = {
            editor.save(editor.values.map { if (it.id == bookmark.id) it.copy(title = title.trim()) else it })
            editing = null
        }, input = {
            OutlinedTextField(title, { title = it.take(100) }, label = { Text("新名称") }, enabled = !editor.busy,
                singleLine = true, modifier = Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.large)
        })
    }
}
