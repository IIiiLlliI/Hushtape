package com.example.hushtape.navigation

import androidx.navigation3.runtime.NavKey
import kotlinx.serialization.Serializable

internal sealed interface Route : NavKey

@Serializable internal data object Main : Route
@Serializable internal data object Search : Route
@Serializable internal data class Live(val sessionId: String) : Route
@Serializable internal data class Detail(
    val id: String,
    val showText: Boolean = false,
    val positionMillis: Long? = null
) : Route

@Serializable internal data class Tasks(val recordingId: String) : Route
@Serializable internal data object Batch : Route
@Serializable internal data object Models : Route
@Serializable internal data class ModelDetail(val modelId: String) : Route
@Serializable internal data object NoticeSettings : Route
@Serializable internal data object NoticeIcons : Route
@Serializable internal data object Selection : Route
@Serializable internal data class Export(val ids: List<String>) : Route

// 同一录音返回原详情，其他录音从主页重新打开，避免把旧播放器和搜索来源带过去。
internal fun MutableList<NavKey>.openTaskResult(id: String) {
    val tasks = last() as Tasks
    if (tasks.recordingId == id) {
        removeAt(lastIndex)
    } else {
        while (size > 1) removeAt(lastIndex)
        add(Detail(id, showText = true))
    }
}
