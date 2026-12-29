// 计时由累计录制时长加本次运行区间组成，传入单调时钟，暂停区间自然被排除。

package com.example.hushtape.recording.session

import com.example.hushtape.recording.storage.FolderCatalog
import com.example.hushtape.recording.storage.RecordingNotice
import com.example.hushtape.recording.storage.SavedRecording

/** 会话时钟。暂停时冻结有效录音时长，恢复后从累计值继续计时。 */
internal data class RecordingClock(val recordedMillis: Long = 0, val resumedAt: Long? = null) {
    // now 和 resumedAt 必须来自同一种单调时钟。
    fun elapsedAt(now: Long): Long = recordedMillis + (resumedAt?.let { now - it } ?: 0L)

    fun pauseAt(now: Long) = RecordingClock(recordedMillis = elapsedAt(now))

    fun resumeAt(now: Long) = copy(resumedAt = now)
}

internal enum class RecordingPhase {
    IDLE, STARTING, RECORDING, PAUSED, SAVING;

    val hasActiveSession get() = this == RECORDING || this == PAUSED
    // 空闲和暂停都可回放或手动转写。暂停收音时自动调度仍由队列禁止。
    val allowsAudioProcessing get() = this == IDLE || this == PAUSED
}

/** RecordingRuntime 发布给页面的状态快照。会话字段与历史列表同源，实时峰值独立更新。 */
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
