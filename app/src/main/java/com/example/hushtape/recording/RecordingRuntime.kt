package com.example.hushtape.recording
import kotlinx.coroutines.flow.update

import android.content.Context
import android.os.Handler
import android.os.HandlerThread
import android.system.ErrnoException
import android.system.Os
import com.example.hushtape.R
import com.example.hushtape.offline.TranscriptTimeline
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.isActive
import kotlinx.coroutines.suspendCancellableCoroutine
import java.io.File
import java.io.IOException
import java.util.UUID
import kotlin.coroutines.resume

/** One worker owns the recorder, disk operations, and writes to the projected UI state. */
internal object RecordingRuntime {
    val worker = Handler(HandlerThread("Hushtape recorder").apply { start() }.looper)
    private val mutableState = MutableStateFlow(RecordingState())
    val state = mutableState.asStateFlow()
    private val livePeaks = MutableStateFlow<List<Float>>(emptyList())
    val liveWaveform = livePeaks.asStateFlow()
    val isWaveformObserved: Boolean get() = livePeaks.subscriptionCount.value > 0

    fun addLivePeak(amplitude: Float) {
        livePeaks.value = livePeaks.value.takeLast(59) + amplitude
    }

    fun clearLivePeaks() {
        livePeaks.value = emptyList()
    }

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
                    val ids = recovery.recordings.mapTo(mutableSetOf(), SavedRecording::id)
                    restored.copy(
                        folderCatalog = catalog.copy(assignments = catalog.assignments.filterKeys { it in ids }),
                        foldersAvailable = true,
                    )
                } catch (_: IOException) {
                    restored.copy(folderCatalog = current.folderCatalog)
                }
            } catch (_: IOException) {
                mutableState.value = current.copy(ready = true, notice = RecordingNotice.STORAGE_FAILURE)
            }
        }
    }

    fun store(context: Context) = RecordingStore(recordingDirectory(context), replaceIndex = ::replaceFile)

    private fun folderStore(context: Context) = RecordingFolderStore(recordingDirectory(context), ::replaceFile)

    private fun recordingDirectory(context: Context) = File(context.noBackupFilesDir, "recordings")

    private fun replaceFile(source: File, destination: File): Boolean {
        try {
            Os.rename(source.absolutePath, destination.absolutePath)
            return true
        } catch (error: ErrnoException) {
            throw IOException("Cannot atomically replace ${destination.name}", error)
        }
    }

    suspend fun addFolder(context: Context, title: String): RecordingFolder? {
        val folder = RecordingFolder(UUID.randomUUID().toString(), title.trim())
        val reservedTitle = context.getString(R.string.recording_uncategorized)
        return folder.takeIf {
            changeFolders(context) { state ->
                val catalog = state.folderCatalog
                if (catalog.canAdd(folder.title, reservedTitle)) catalog.add(folder) else null
            }
        }
    }

    suspend fun moveToFolder(context: Context, recordingId: String, folderId: String?): Boolean = changeFolders(context) { state ->
        if (state.recordings.any { it.id == recordingId }) state.folderCatalog.move(recordingId, folderId) else null
    }

    suspend fun moveRecordingsToFolder(context: Context, ids: Set<String>, folderId: String?): Boolean = changeFolders(context) { state ->
        if (ids.isNotEmpty() && ids.all { id -> state.recordings.any { it.id == id } }) state.folderCatalog.moveAll(ids, folderId) else null
    }

    suspend fun removeFolder(context: Context, folderId: String): Boolean = changeFolders(context) { state ->
        state.folderCatalog.removeFolder(folderId)
    }

    private suspend fun changeFolders(context: Context, change: (RecordingState) -> FolderCatalog?): Boolean =
        suspendCancellableCoroutine { continuation ->
            val app = context.applicationContext
            worker.post {
                val current = state.value
                val updated = if (current.foldersAvailable) change(current) else null
                if (updated == null) {
                    continuation.resume(false)
                    return@post
                }
                try {
                    if (updated != current.folderCatalog) {
                        folderStore(app).save(updated)
                        update { it.copy(folderCatalog = updated) }
                    }
                    continuation.resume(true)
                } catch (_: IOException) {
                    continuation.resume(false)
                }
            }
        }

    suspend fun renameDraft(context: Context, id: String, title: String): Boolean = suspendCancellableCoroutine { result ->
        val app = context.applicationContext
        worker.post {
            if (!result.isActive) return@post
            val current = state.value
            if (current.sessionId != id || current.phase !in listOf(RecordingPhase.RECORDING, RecordingPhase.PAUSED)) {
                result.resume(false)
                return@post
            }
            try {
                store(app).renameDraft(id, title)
                update { it.copy(draftTitle = title) }
                result.resume(true)
            } catch (_: IOException) {
                result.resume(false)
            }
        }
    }

    suspend fun rename(context: Context, id: String, title: String): Boolean = change(context, id) { store, recording ->
        store.rename(recording, title)
    }

    suspend fun delete(context: Context, id: String): Boolean = change(context, id) { store, recording ->
        store.delete(recording)
        null
    }

    suspend fun publishTranscript(context: Context, id: String, timeline: TranscriptTimeline): Boolean {
        val caller = currentCoroutineContext()
        return change(context, id) { store, recording -> store.publishTranscript(recording, timeline) { caller.isActive } }
    }

    suspend fun renameSpeaker(context: Context, id: String, revision: Long, speaker: Int, name: String): Boolean =
        change(context, id) { store, recording -> store.editTranscript(recording, revision) { it.rename(speaker, name) } }

    suspend fun reviewSpeakers(context: Context, id: String, revision: Long): Boolean =
        change(context, id) { store, recording -> store.editTranscript(recording, revision) { it.copy(reviewSpeakers = false) } }

    private suspend fun change(
        context: Context,
        id: String,
        operation: (RecordingStore, SavedRecording) -> SavedRecording?,
    ): Boolean = suspendCancellableCoroutine { continuation ->
        val app = context.applicationContext
        worker.post {
            if (!continuation.isActive) return@post
            val current = state.value.recordings.firstOrNull { it.id == id }
            if (current == null) {
                continuation.resume(false)
                return@post
            }
            try {
                val updated = operation(store(app), current)
                val catalog = state.value.folderCatalog
                val nextCatalog = if (updated == null) catalog.copy(assignments = catalog.assignments - id) else catalog
                if (nextCatalog != catalog && state.value.foldersAvailable) {
                    try {
                        folderStore(app).save(nextCatalog)
                    } catch (_: IOException) {
                        // Deletion already committed; recovery also filters IDs whose audio is gone.
                    }
                }
                update { state ->
                    state.copy(
                        recordings = state.recordings.mapNotNull { if (it.id == id) updated else it },
                        folderCatalog = nextCatalog,
                    )
                }
                continuation.resume(true)
            } catch (_: IOException) {
                continuation.resume(false)
            }
        }
    }

    fun update(transform: (RecordingState) -> RecordingState) {
        mutableState.update(transform)
    }
}
