package com.example.hushtape.recording.storage

import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** 已发布录音快照。音频文件名提供稳定标识，编辑标题不影响书签和字幕关联。 */
internal data class SavedRecording(
    val file: File,
    val createdAt: Long,
    val durationMillis: Long,
    val title: String = SimpleDateFormat(
        "yyyy-MM-dd HH:mm:ss",
        Locale.ROOT
    ).format(Date(createdAt)),
    val transcriptRevision: Long = 0L,
    val hasLegacyText: Boolean = false,
) {
    // 侧车文件沿用录音标识，避免标题重复或重命名造成关联变化。
    val id: String get() = file.name
    // 无语音也会发布一份空时间轴，仍属于已经处理过的录音。
    val hasTranscriptResult get() = transcriptRevision != 0L || hasLegacyText
    val transcriptFile: File get() = File(file.parentFile, "$id.transcript.txt")
    val timelineFile: File get() = File(file.parentFile, "$id.transcript.json")
}

internal enum class RecordingNotice {
    SAVED, MICROPHONE_UNAVAILABLE, INTERRUPTED_SAVED, INTERRUPTED_LOST,
    LOW_SPACE, LOW_SPACE_SAVED, STORAGE_FAILURE, TOO_SHORT,
    RECOVERED, RECOVERED_WITH_LOSS, UNFINALIZED,
}
