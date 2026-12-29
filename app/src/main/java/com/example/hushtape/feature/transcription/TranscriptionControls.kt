// 录音详情的转写状态和首次自动转写提示。控制按钮借用真实任务状态；确认只改变后续调度设置。

package com.example.hushtape.feature.transcription

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.hushtape.R
import com.example.hushtape.offline.OfflineModels
import com.example.hushtape.offline.TranscriptionJob
import com.example.hushtape.offline.TranscriptionQueue
import com.example.hushtape.offline.TranscriptionQueueState
import com.example.hushtape.offline.TranscriptionStatus
import com.example.hushtape.recording.storage.SavedRecording
import com.example.hushtape.ui.components.AppIcon
import com.example.hushtape.ui.components.AppProgressIndicator
import com.example.hushtape.ui.components.ConfirmationSheet
import com.example.hushtape.ui.components.PrimaryButton
import com.example.hushtape.ui.components.SecondaryButton
import com.example.hushtape.ui.components.SectionTitle
import com.example.hushtape.ui.motion.unclippedVerticalScroll

/**
 * 详情页的转写状态区。任务阶段决定状态文案、进度和可用操作，队列持有执行状态。
 *
 * DetailScreen 在文本页没有可展示结果或任务仍在执行时挂载此组件。
 * 任务状态决定操作按钮，队列故障和麦克风占用只影响当前可执行的操作与提示。
 */
@Composable
internal fun TranscriptionControls(
    recording: SavedRecording,
    job: TranscriptionJob?,
    queue: TranscriptionQueueState,
    supported: Boolean,
    speakers: Boolean,
    onShowTasks: () -> Unit,
    onStart: () -> Unit,
    onCancel: () -> Unit
) {
    // pending 决定可用操作，running 和 paused 区分执行阶段。暂停中的任务仍由队列持有。
    val pending = job?.pending == true
    val running = job?.status == TranscriptionStatus.Running
    val paused = job?.status == TranscriptionStatus.Paused
    val illustration =
        if (running) R.drawable.proto_text_running else if (pending) R.drawable.proto_text_waiting else R.drawable.proto_text_empty
    val title = when {
        paused -> "转写已暂停"
        running && speakers -> "正在识别说话人"
        running -> "正在转写…"
        pending -> "等待转写中"
        job?.status == TranscriptionStatus.Failed -> "转写失败"
        job?.status == TranscriptionStatus.Done -> "未识别到语音"
        else -> "暂无转写"
    }
    // 副标题同时反映任务失败原因和队列限制，录音占用导致的暂停与用户主动暂停分别提示。
    val subtitle = when {
        job?.status == TranscriptionStatus.Failed -> job.failureReason
            ?: "这次失败未保存具体原因；重试后可查看新记录"

        !supported -> "此安装包或设备没有可用的离线模型"
        queue.storageFailed -> "队列保存失败，请检查存储空间"
        queue.serviceFailed && pending -> "系统暂时无法启动转写服务"
        paused && queue.waitingForMicrophone -> "请先暂停当前录音，再到队列手动继续转写"
        paused -> "可在任务队列手动继续转写"
        running && speakers -> "文字已完成，正在区分不同说话人"
        running -> "正在将录音转换为文字，请稍候"
        pending -> "轮到此录音时将自动开始"
        job?.status == TranscriptionStatus.Done -> "这条录音没有可转写的语音"
        else -> "开始离线转写后，文字会显示在这里"
    }
    // 文本页状态区包含插画、任务说明、进度和操作区。滚动容器允许按钮按压效果超出边缘。
    Column(
        Modifier.fillMaxSize().unclippedVerticalScroll().padding(top = 16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        Box(Modifier.size(230.dp, 200.dp)) {
            AppIcon(illustration, 230.dp, 200.dp)
            Surface(
                Modifier.align(Alignment.BottomEnd).padding(end = 32.dp, bottom = 12.dp)
                    .size(38.dp),
                shape = androidx.compose.foundation.shape.CircleShape,
                color = MaterialTheme.colorScheme.secondaryContainer
            ) {
                Box(contentAlignment = Alignment.Center) {
                    AppIcon(
                        if (pending) R.drawable.ms_hourglass_top else if (job?.status == TranscriptionStatus.Failed)
                            R.drawable.ms_warning else R.drawable.ms_description, 24.dp
                    )
                }
            }
        }
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(title, fontSize = 25.sp, lineHeight = 32.sp, fontWeight = FontWeight.Bold)
            Text(
                subtitle,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = androidx.compose.ui.text.style.TextAlign.Center
            )
        }
        if (pending) {
            if (running || job.processedMillis > 0) Row(
                Modifier.fillMaxWidth().padding(horizontal = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                // 进度取自任务的统一百分比计算，与任务列表使用同一完成条件。
                val percent = job.percent(recording.durationMillis)
                AppProgressIndicator(
                    progress = { percent / 100f },
                    modifier = Modifier.weight(1f)
                )
                Text("$percent%", fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
            }
            // 在队任务可进入完整队列或请求取消。取消需由详情页另行确认，避免直接删除检查点。
            Row(
                Modifier.fillMaxWidth().padding(top = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                SecondaryButton(
                    onClick = onShowTasks,
                    modifier = Modifier.weight(1f).heightIn(min = 48.dp)
                ) {
                    Icon(
                        androidx.compose.ui.res.painterResource(R.drawable.ms_file_open),
                        null,
                        Modifier.size(20.dp)
                    )
                    Spacer(Modifier.width(6.dp)); Text("查看队列", fontWeight = FontWeight.SemiBold)
                }
                PrimaryButton(
                    onClick = onCancel,
                    enabled = !queue.storageFailed,
                    modifier = Modifier.weight(1f).heightIn(min = 48.dp)
                ) {
                    Icon(
                        androidx.compose.ui.res.painterResource(R.drawable.ms_pause),
                        null,
                        Modifier.size(20.dp)
                    )
                    Spacer(Modifier.width(6.dp)); Text("取消任务", fontWeight = FontWeight.SemiBold)
                }
            }
        } else PrimaryButton(
            onClick = onStart, enabled = supported && !queue.storageFailed,
            // 未入队时复用同一提交入口执行首次转写和重试，队列存储失败时禁止继续提交。
            modifier = Modifier.fillMaxWidth().padding(top = 12.dp).heightIn(min = 48.dp)
        ) {
            Text(if (job?.status == TranscriptionStatus.Done || job?.status == TranscriptionStatus.Failed) stringResource(R.string.transcription_restart) else "开始转写")
        }
    }
}

/** 首次自动转写提示，用户选择写回队列偏好，后续录音沿用该配置。 */
@Composable
internal fun AutoTranscriptionPrompt(recording: Boolean) {
    val state by TranscriptionQueue.state.collectAsState()
    val context = LocalContext.current
    val supported = remember(context) { OfflineModels(context).supported }
    if (recording && state.askAboutAutomatic && !state.storageFailed && supported) Surface(
        shape = MaterialTheme.shapes.extraLarge,
        color = MaterialTheme.colorScheme.primaryContainer,
    ) {
        Column(
            Modifier.fillMaxWidth().padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            AppIcon(R.drawable.ms_autorenew, 49.dp)
            SectionTitle("保存后自动转写？")
            Text("录音保存成功后自动加入离线转写队列。这个选择也适用于当前录音。")
            PrimaryButton(
                onClick = { TranscriptionQueue.setAutomatic(true) },
                modifier = Modifier.fillMaxWidth()
            ) { Text(stringResource(R.string.transcription_auto_enable)) }
            TextButton(
                onClick = { TranscriptionQueue.setAutomatic(false) },
                modifier = Modifier.fillMaxWidth()
            ) { Text(stringResource(R.string.transcription_auto_manual)) }
        }
    }
}

@Composable
internal fun CancelTranscriptionSheet(onDismiss: () -> Unit, onConfirm: () -> Unit) {
    // “继续转写”仅关闭确认窗，队列中的任务始终保留到用户确认取消。
    ConfirmationSheet(
        "取消转写？",
        "已保存的原音仍可正常播放。之后可从近期结果重试，任务会加入队尾。",
        "取消任务",
        dismiss = stringResource(R.string.transcription_retry_service),
        art = R.drawable.ms_cancel,
        onDismiss = onDismiss,
        onConfirm = onConfirm
    )
}
