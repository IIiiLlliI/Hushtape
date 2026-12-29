package com.example.hushtape.feature

import com.example.hushtape.offline.TranscriptionStatus
import com.example.hushtape.recording.storage.SavedRecording
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

/** 汇总录音已有字幕和转写任务状态，供列表行说明区展示。 */
internal fun recordingStatus(recording: SavedRecording, status: TranscriptionStatus?): String =
    // 任务状态优先于本地字幕，重新转写期间仍能显示当前进度状态。
    when (status) {
        TranscriptionStatus.Running -> "转写中"
        TranscriptionStatus.Waiting -> "等待转写"
        TranscriptionStatus.Paused -> "转写已暂停"
        TranscriptionStatus.Done -> "已转写"
        else -> if (recording.hasTranscriptResult) "已转写" else "未转写"
    }

/** 按本地日历边界区分今天和昨天，避免直接按经过的小时数判断日期。 */
internal fun recordingDate(millis: Long): String {
    val date = Calendar.getInstance().apply { timeInMillis = millis }
    val now = Calendar.getInstance()
    val yesterday = (now.clone() as Calendar).apply { add(Calendar.DAY_OF_YEAR, -1) }
    fun Calendar.sameDay(other: Calendar) = get(Calendar.YEAR) == other.get(Calendar.YEAR) &&
            get(Calendar.DAY_OF_YEAR) == other.get(Calendar.DAY_OF_YEAR)

    val time = SimpleDateFormat("HH:mm", Locale.ROOT).format(Date(millis))
    return when {
        date.sameDay(now) -> "今天 $time"
        date.sameDay(yesterday) -> "昨天 $time"
        else -> SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.ROOT).format(Date(millis))
    }
}
