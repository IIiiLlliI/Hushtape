// 录音通知可用图标及持久化外观。通用属性通过本地偏好载入，服务监听变化并刷新正在显示的通知。

package com.example.hushtape.recording.notification

import android.content.Context
import androidx.annotation.DrawableRes
import com.example.hushtape.R
import com.example.hushtape.recording.session.RecordingPhase

/** 通知图标目录。设置页负责选择，录音服务使用同一资源生成系统通知。 */
internal data class NoticeIcon(val key: String, val label: String, @param:DrawableRes val resource: Int)

// 顺序决定图标网格的展示位置。持久化使用 key，调整排列时保留既有键值。
internal val recordingNoticeIcons = listOf(
    NoticeIcon("alarm", "闹钟", R.drawable.ms_alarm),
    NoticeIcon("arrow_back", "返回", R.drawable.ms_arrow_back),
    NoticeIcon("assignment", "任务", R.drawable.ms_assignment),
    NoticeIcon("audio_file", "音频", R.drawable.ms_audio_file),
    NoticeIcon("autorenew", "自动循环", R.drawable.ms_autorenew),
    NoticeIcon("bookmark", "书签", R.drawable.ms_bookmark),
    NoticeIcon("bookmark_add", "添加书签", R.drawable.ms_bookmark_add),
    NoticeIcon("bookmark_added", "已标记", R.drawable.ms_bookmark_added),
    NoticeIcon("cancel", "取消", R.drawable.ms_cancel),
    NoticeIcon("check", "完成", R.drawable.ms_check),
    NoticeIcon("check_circle", "完成圆圈", R.drawable.ms_check_circle),
    NoticeIcon("chevron_right", "向右", R.drawable.ms_chevron_right),
    NoticeIcon("compress", "压缩", R.drawable.ms_compress),
    NoticeIcon("dashboard", "面板", R.drawable.ms_dashboard),
    NoticeIcon("delete", "删除", R.drawable.ms_delete),
    NoticeIcon("deployed_code", "模型", R.drawable.ms_deployed_code),
    NoticeIcon("description", "文档", R.drawable.ms_description),
    NoticeIcon("done_all", "全部完成", R.drawable.ms_done_all),
    NoticeIcon("edit", "编辑", R.drawable.ms_edit),
    NoticeIcon("error", "错误", R.drawable.ms_error),
    NoticeIcon("file_open", "打开文件", R.drawable.ms_file_open),
    NoticeIcon("graphic_eq", "音频均衡", R.drawable.ms_graphic_eq),
    NoticeIcon("grid_view", "网格", R.drawable.ms_grid_view),
    NoticeIcon("headphones", "耳机", R.drawable.ms_headphones),
    NoticeIcon("history", "历史", R.drawable.ms_history),
    NoticeIcon("hourglass_top", "沙漏", R.drawable.ms_hourglass_top),
    NoticeIcon("ios_share", "分享", R.drawable.ms_ios_share),
    NoticeIcon("language", "语言", R.drawable.ms_language),
    NoticeIcon("link", "链接", R.drawable.ms_link),
    NoticeIcon("memory", "芯片", R.drawable.ms_memory),
    NoticeIcon("mic", "麦克风", R.drawable.ms_mic),
    NoticeIcon("more", "更多", R.drawable.ms_more),
    NoticeIcon("more_vert", "更多纵向", R.drawable.ms_more_vert),
    NoticeIcon("pause", "暂停", R.drawable.ms_pause),
    NoticeIcon("pause_circle", "暂停圆圈", R.drawable.ms_pause_circle),
    NoticeIcon("play_arrow", "播放", R.drawable.ms_play_arrow),
    NoticeIcon("record_voice_over", "说话人", R.drawable.ms_record_voice_over),
    NoticeIcon("restart_alt", "重新开始", R.drawable.ms_restart_alt),
    NoticeIcon("schedule", "时钟", R.drawable.ms_schedule),
    NoticeIcon("search", "搜索", R.drawable.ms_search),
    NoticeIcon("settings", "设置", R.drawable.ms_settings),
    NoticeIcon("speed", "速度", R.drawable.ms_speed),
    NoticeIcon("stop", "停止", R.drawable.ms_stop),
    NoticeIcon("storage", "存储", R.drawable.ms_storage),
    NoticeIcon("subtitles", "字幕", R.drawable.ms_subtitles),
    NoticeIcon("task_alt", "任务完成", R.drawable.ms_task_alt),
    NoticeIcon("translate", "翻译", R.drawable.ms_translate),
    NoticeIcon("turned_in", "标记", R.drawable.ms_turned_in),
    NoticeIcon("verified", "认证", R.drawable.ms_verified),
    NoticeIcon("warning", "警告", R.drawable.ms_warning),
)

internal fun recordingNoticePreferences(context: Context) =
    context.applicationContext.getSharedPreferences("recording_notification", Context.MODE_PRIVATE)

/** 通知外观快照。标题、状态文案和图标同时供设置预览与前台服务使用。 */
internal data class RecordingNoticeAppearance(
    val title: String = "",
    val text: String = "",
    val iconKey: String = "mic"
) {
    // 偏好只保存稳定的图标键。旧键无法匹配时回退到麦克风图标。
    val icon
        get() = recordingNoticeIcons.firstOrNull { it.key == iconKey }
            ?: recordingNoticeIcons.first { it.key == "mic" }

    fun title(context: Context) = title.ifBlank { context.getString(R.string.app_name) }
    /** 自定义正文优先，留空时按会话阶段选择系统通知文案，预览与前台服务共用此规则。 */
    fun text(context: Context, phase: RecordingPhase) = text.ifBlank {
        context.getString(
            when (phase) {
                RecordingPhase.PAUSED -> R.string.recording_paused
                RecordingPhase.RECORDING -> R.string.recording_active
                else -> R.string.recording_starting
            }
        )
    }
}

/** 从录音通知专用偏好恢复配置，页面和服务共享读取入口。 */
internal fun loadRecordingNotice(context: Context): RecordingNoticeAppearance {
    val prefs = recordingNoticePreferences(context)
    return RecordingNoticeAppearance(
        prefs.getString("title", "").orEmpty(), prefs.getString("text", "").orEmpty(),
        prefs.getString("icon", "mic").orEmpty()
    )
}

internal fun saveRecordingNotice(context: Context, appearance: RecordingNoticeAppearance): Boolean =
    recordingNoticePreferences(context).edit().putString("title", appearance.title.trim().take(80))
        .putString("text", appearance.text.trim().take(200)).putString("icon", appearance.icon.key)
        .commit()
