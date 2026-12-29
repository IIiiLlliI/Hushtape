// 背景运行设置提示入口。选择打开设置时，调用方通过系统 Intent 导航到应用详情。

package com.example.hushtape.ui.components

import android.content.Context
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.platform.LocalContext
import com.example.hushtape.R

/** 后台录音提示。AppBottomSheet 负责窗口关闭，ConfirmationContent 提供确认与取消操作。 */
@Composable
internal fun BackgroundRecordingPrompt(onSettings: () -> Unit) {
    val context = LocalContext.current
    val preferences = remember {
        context.getSharedPreferences(
            "background_recording_guidance",
            Context.MODE_PRIVATE
        )
    }
    var visible by rememberSaveable { mutableStateOf(!preferences.getBoolean("shown", false)) }

    // 提示确认状态与系统后台运行权限分别维护，确认提示不代表系统设置已变更。
    fun acknowledge() {
        preferences.edit().putBoolean("shown", true).apply(); visible = false
    }
    if (visible) AppBottomSheet(onDismiss = ::acknowledge, showHandle = false) {
        ConfirmationContent(
            "允许完全后台行为",
            "为避免锁屏后录音或转写被系统中断，请进入本应用的耗电／电池设置，选择“允许完全后台行为”或“不限制”。不同手机的名称可能不同。",
            "前往应用设置",
            R.drawable.ms_settings,
            dismiss = "稍后设置",
            onDismiss = ::acknowledge,
            onConfirm = { acknowledge(); onSettings() })
    }
}
