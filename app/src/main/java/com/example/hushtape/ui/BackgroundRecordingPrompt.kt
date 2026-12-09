package com.example.hushtape.ui

import android.content.Context
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.platform.LocalContext
import com.example.hushtape.R

@Composable
internal fun BackgroundRecordingPrompt(onSettings: () -> Unit) {
    val context = LocalContext.current
    val preferences = remember { context.getSharedPreferences("background_recording_guidance", Context.MODE_PRIVATE) }
    var visible by rememberSaveable { mutableStateOf(!preferences.getBoolean("shown", false)) }
    fun acknowledge() { preferences.edit().putBoolean("shown", true).apply(); visible = false }
    if (visible) DesignSheet(onDismiss = ::acknowledge, showHandle = false) {
        DesignConfirmationContent("允许完全后台行为", "为避免锁屏后录音或转写被系统中断，请进入本应用的耗电／电池设置，选择“允许完全后台行为”或“不限制”。不同手机的名称可能不同。",
            "前往应用设置", R.drawable.ms_settings, dismiss = "稍后设置", onDismiss = ::acknowledge,
            onConfirm = { acknowledge(); onSettings() })
    }
}
