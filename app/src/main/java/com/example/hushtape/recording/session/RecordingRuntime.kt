// 进程内的录音状态中枢。服务和存储修改通过同一个 HandlerThread 串行推进；Activity 可预先更新启动状态，StateFlow 原子投影供 UI 订阅。
// 录音历史和实时波形分为两个流；短周期幅度变化无需刷新整个录音列表。

package com.example.hushtape.recording.session

import android.content.Context
import android.os.Handler
import android.os.HandlerThread
import android.system.ErrnoException
import android.system.Os
import com.example.hushtape.R
import com.example.hushtape.offline.TranscriptionQueue
import com.example.hushtape.offline.pipeline.TranscriptTimeline
import com.example.hushtape.recording.storage.BookmarkStore
import com.example.hushtape.recording.storage.FolderCatalog
import com.example.hushtape.recording.storage.RecordingFolder
import com.example.hushtape.recording.storage.RecordingFolderStore
import com.example.hushtape.recording.storage.RecordingNotice
import com.example.hushtape.recording.storage.RecordingStore
import com.example.hushtape.recording.storage.SavedRecording
import java.io.File
import java.io.IOException
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.android.asCoroutineDispatcher
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext

/** 进程级录音协调器。串行处理服务命令和存储变更，页面观察状态流。 */
internal object RecordingRuntime {
    val worker = Handler(HandlerThread("Hushtape recorder").apply { start() }.looper)
    private val dispatcher = worker.asCoroutineDispatcher()
    private val mutableState = MutableStateFlow(RecordingState())
    val state = mutableState.asStateFlow()
    private val livePeaks = MutableStateFlow<List<Float>>(emptyList())
    val liveWaveform = livePeaks.asStateFlow()
    val isWaveformObserved: Boolean get() = livePeaks.subscriptionCount.value > 0

    /**
     * 追加实时电平样本，供录音波形单独订阅。
     * 只保留最近 60 次归一化幅值，用于详情的短时间视窗。真实音频仍由 recorder 持续写入草稿。
     */
    fun addLivePeak(amplitude: Float) {
        livePeaks.value = livePeaks.value.takeLast(59) + amplitude
    }

    fun clearLivePeaks() {
        livePeaks.value = emptyList()
    }

    /**
     * 初始化录音目录和分类数据。界面重建可重复调用，恢复工作由后台线程执行。
     * 首次进入进程恢复录音与分类。分类加载失败时仍显示可读的录音，并在后续回到前台时重试。
     */
    fun prepare(context: Context, retryStorageFailure: Boolean = false) {
        val app = context.applicationContext
        worker.post {
            val current = state.value
            val shouldRetry = retryStorageFailure && current.phase == RecordingPhase.IDLE &&
                    (current.notice == RecordingNotice.STORAGE_FAILURE || !current.foldersAvailable)
            if (current.ready && !shouldRetry) return@post
            try {
                val recovery = store(app).recover()
                val restored = RecordingState(
                    ready = true,
                    recordings = recovery.recordings,
                    notice = recovery.notice,
                )
                mutableState.value = try {
                    val catalog = folderStore(app).load()
                    // 以恢复出的有效录音集合为准核对分类引用。
                    val ids = recovery.recordings.mapTo(mutableSetOf(), SavedRecording::id)
                    restored.copy(
                        folderCatalog = catalog.copy(assignments = catalog.assignments.filterKeys { it in ids }),
                        foldersAvailable = true,
                    )
                } catch (_: IOException) {
                    // 分类读取失败时保留已恢复的录音列表，标记分类暂不可用，避免用空目录覆盖已有数据。
                    restored.copy(folderCatalog = current.folderCatalog)
                }
            } catch (_: IOException) {
                mutableState.value =
                    current.copy(ready = true, notice = RecordingNotice.STORAGE_FAILURE)
            }
        }
    }

    /** 音频索引和分类目录共享文件替换策略，两个存储对象分别管理各自的文件格式。 */
    fun store(context: Context) =
        RecordingStore(recordingDirectory(context), replaceIndex = ::replaceFile)

    fun bookmarks(context: Context, id: String) = BookmarkStore(recordingDirectory(context), id)

    private fun folderStore(context: Context) =
        RecordingFolderStore(recordingDirectory(context), ::replaceFile)

    private fun recordingDirectory(context: Context) = File(context.noBackupFilesDir, "recordings")

    /** 同目录重命名是文件提交点，系统错误统一转换为存储层可处理的 IOException。 */
    private fun replaceFile(source: File, destination: File): Boolean {
        try {
            Os.rename(source.absolutePath, destination.absolutePath)
            return true
        } catch (error: ErrnoException) {
            throw IOException("Cannot atomically replace ${destination.name}", error)
        }
    }

    suspend fun addFolder(context: Context, title: String): RecordingFolder? {
        // 分类标识与展示名独立。先生成稳定标识，再在变更回调内用最新目录检查重名与保留名称。
        val folder = RecordingFolder(UUID.randomUUID().toString(), title.trim())
        val reservedTitle = context.getString(R.string.recording_uncategorized)
        return folder.takeIf {
            changeFolders(context) { state ->
                val catalog = state.folderCatalog
                if (catalog.canAdd(folder.title, reservedTitle)) catalog.add(folder) else null
            }
        }
    }

    suspend fun moveRecordingsToFolder(
        context: Context,
        ids: Set<String>,
        folderId: String?
    ): Boolean = changeFolders(context) { state ->
        // 批量归类要求所有目标仍存在，任一录音在拖动期间被删除就拒绝整个变更。
        if (ids.isEmpty() || state.recordings.count { it.id in ids } != ids.size) return@changeFolders null
        state.folderCatalog.moveAll(ids, folderId)
    }

    suspend fun removeFolder(context: Context, folderId: String): Boolean =
        changeFolders(context) { state ->
            state.folderCatalog.removeFolder(folderId)
        }

    // 服务命令和存储变更共用同一个 Handler。磁盘提交后在同一轮调度内发布快照。
    private suspend fun commit(operation: (RecordingState) -> Boolean): Boolean =
        withContext(dispatcher) {
            try {
                operation(state.value)
            } catch (_: IOException) {
                false
            }
        }

    private suspend fun changeFolders(
        context: Context,
        change: (RecordingState) -> FolderCatalog?
    ): Boolean = commit { current ->
        if (!current.foldersAvailable) return@commit false
        val updated = change(current) ?: return@commit false
        if (updated != current.folderCatalog) {
            folderStore(context).save(updated)
            update { it.copy(folderCatalog = updated) }
        }
        true
    }

    suspend fun renameDraft(context: Context, id: String, title: String): Boolean = commit { current ->
        if (current.sessionId != id || !current.phase.hasActiveSession) return@commit false
        store(context).renameDraft(id, title)
        update { it.copy(draftTitle = title) }
        true
    }

    suspend fun rename(context: Context, id: String, title: String): Boolean =
        change(context, id) { store, recording ->
            store.rename(recording, title)
        }

    // 文件删除成功后必须通知队列，详情页此时可能已经因录音消失而退出。
    suspend fun delete(context: Context, id: String): Boolean = withContext(NonCancellable + Dispatchers.Main.immediate) {
        val removed = change(context, id) { store, recording ->
            store.delete(recording)
            null
        }
        if (removed) TranscriptionQueue.cancel(id)
        removed
    }

    /** 将推理结果交给存储层，提交检查保留调用协程的取消状态。 */
    suspend fun publishTranscript(
        context: Context,
        id: String,
        timeline: TranscriptTimeline
    ): Boolean {
        val caller = currentCoroutineContext()
        return change(context, id) { store, recording ->
            store.publishTranscript(recording, timeline) { caller.isActive }
        }
    }

    private suspend fun change(
        context: Context,
        id: String,
        operation: (RecordingStore, SavedRecording) -> SavedRecording?,
    ): Boolean = commit { current ->
        val recording = current.recordings.firstOrNull { it.id == id } ?: return@commit false
        val updated = operation(store(context), recording)
        var catalog = current.folderCatalog
        if (updated == null && id in catalog.assignments) {
            catalog = catalog.copy(assignments = catalog.assignments - id)
            if (current.foldersAvailable) {
                try {
                    folderStore(context).save(catalog)
                } catch (_: IOException) {
                    // 音频删除已提交。下次恢复目录时会按有效的录音 ID 清除残留关联。
                }
            }
        }
        update { state ->
            state.copy(
                recordings = state.recordings.mapNotNull { if (it.id == id) updated else it },
                folderCatalog = catalog
            )
        }
        true
    }

    /** 状态变更通过原子更新合并，避免覆盖其他线程刚提交的字段。 */
    fun update(transform: (RecordingState) -> RecordingState) {
        mutableState.update(transform)
    }
}
