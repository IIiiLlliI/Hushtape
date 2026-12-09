package com.example.hushtape.recording

import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

internal data class SavedRecording(
    val file: File,
    val createdAt: Long,
    val durationMillis: Long,
    val title: String = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.ROOT).format(Date(createdAt)),
    val transcriptPreview: String = "",
    val transcriptRevision: Long = 0L,
) {
    val id: String get() = file.name
    val transcriptFile: File get() = File(file.parentFile, "$id.transcript.txt")
    val timelineFile: File get() = File(file.parentFile, "$id.transcript.json")
}

internal data class RecordingClock(val recordedMillis: Long = 0, val resumedAt: Long? = null) {
    fun elapsedAt(now: Long): Long = recordedMillis + (resumedAt?.let { now - it } ?: 0L)

    fun pauseAt(now: Long) = RecordingClock(recordedMillis = elapsedAt(now))

    fun resumeAt(now: Long) = copy(resumedAt = now)
}

internal enum class RecordingPhase { IDLE, STARTING, RECORDING, PAUSED, SAVING }

internal enum class RecordingNotice {
    SAVED, MICROPHONE_UNAVAILABLE, INTERRUPTED_SAVED, INTERRUPTED_LOST,
    LOW_SPACE, LOW_SPACE_SAVED, STORAGE_FAILURE, TOO_SHORT,
    RECOVERED, RECOVERED_WITH_LOSS, UNFINALIZED,
}

internal data class RecordingState(
    val ready: Boolean = false,
    val phase: RecordingPhase = RecordingPhase.IDLE,
    val sessionId: String? = null,
    val draftTitle: String? = null,
    val clock: RecordingClock = RecordingClock(),
    val recordings: List<SavedRecording> = emptyList(),
    val notice: RecordingNotice? = null,
    val folderCatalog: FolderCatalog = FolderCatalog(),
    val foldersAvailable: Boolean = false,
)
