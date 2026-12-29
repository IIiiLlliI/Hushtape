package com.example.hushtape.feature

/**
 * 首页录音卡片与实时详情页共享的会话命令。MainActivity 负责权限检查和服务通信。
 * 回调仅发出请求，两个页面都以 RecordingState.phase 为准更新按钮和时钟。
 */
internal class RecordingControls(
    val start: () -> Unit, val pause: () -> Unit,
    val resume: () -> Unit, val end: () -> Unit
)
