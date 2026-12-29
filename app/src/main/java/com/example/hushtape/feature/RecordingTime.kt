package com.example.hushtape.feature

import android.os.SystemClock
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import com.example.hushtape.recording.session.RecordingClock
import java.util.Locale
import kotlinx.coroutines.delay

/** 首页只显示整秒，实时详情保留百分秒。暂停和隐藏期间停止轮询。 */
@Composable
internal fun recordingTime(clock: RecordingClock, visible: Boolean, precise: Boolean): String {
    fun label(): String {
        val elapsed = clock.elapsedAt(SystemClock.elapsedRealtime())
        return if (precise) recordingTimestamp(elapsed) else formatDuration(elapsed)
    }
    val time by produceState(label(), clock, visible, precise) {
        value = label()
        while (visible && clock.resumedAt != null) {
            delay(if (precise) 35L else 200L)
            value = label()
        }
    }
    return time
}

/** 实时详情与书签共用的时间码。输入单位为毫秒，输出为累计分钟、秒和百分之一秒。 */
internal fun recordingTimestamp(millis: Long): String =
    String.format(
        Locale.ROOT,
        "%02d:%02d.%02d",
        millis / 60_000,
        millis / 1_000 % 60,
        millis / 10 % 100
    )

/** 列表时长不足一小时时省略小时位，达到一小时后与首页时钟共用完整格式。 */
internal fun shortDuration(millis: Long): String =
    if (millis >= 3_600_000) formatDuration(millis) else String.format(
        Locale.ROOT,
        "%02d:%02d",
        millis / 60_000,
        millis / 1_000 % 60
    )

/** 将累计毫秒数格式化为时、分、秒，小时数不按自然日回绕。 */
internal fun formatDuration(millis: Long): String {
    val seconds = millis / 1_000
    return String.format(
        Locale.ROOT,
        "%02d:%02d:%02d",
        seconds / 3_600,
        seconds / 60 % 60,
        seconds % 60
    )
}
