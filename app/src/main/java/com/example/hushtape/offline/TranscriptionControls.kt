package com.example.hushtape.offline

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.text.font.FontWeight
import com.example.hushtape.R
import com.example.hushtape.recording.SavedRecording
import com.example.hushtape.ui.*

@Composable
internal fun TranscriptionPrototypeState(recording: SavedRecording, job: TranscriptionJob?, queue: TranscriptionQueueState,
    supported: Boolean, speakers: Boolean, onShowTasks: () -> Unit, onStart: () -> Unit, onCancel: () -> Unit) {
    val pending = job?.pending == true
    val running = job?.status == TranscriptionStatus.Running
    val paused = job?.status == TranscriptionStatus.Paused
    val illustration = if (running) R.drawable.proto_text_running else if (pending) R.drawable.proto_text_waiting else R.drawable.proto_text_empty
    val title = when {
        paused && pending -> "转写已暂停"
        running && speakers -> "正在识别说话人"
        running -> "正在转写…"
        pending -> "等待转写中"
        job?.status == TranscriptionStatus.Failed -> "转写失败"
        job?.status == TranscriptionStatus.Done -> "未识别到语音"
        else -> "暂无转写"
    }
    val subtitle = when {
        job?.status == TranscriptionStatus.Failed -> job.failureReason ?: "这次失败未保存具体原因；重试后可查看新记录"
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
    Column(Modifier.fillMaxSize().unclippedVerticalScroll().padding(top = 16.dp),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(16.dp)) {
        Box(Modifier.size(230.dp, 200.dp)) {
            DesignArt(illustration, 230.dp, 200.dp)
            Surface(Modifier.align(Alignment.BottomEnd).padding(end = 32.dp, bottom = 12.dp).size(38.dp),
                shape = androidx.compose.foundation.shape.CircleShape, color = MaterialTheme.colorScheme.secondaryContainer) {
                Box(contentAlignment = Alignment.Center) {
                    DesignArt(if (pending) R.drawable.ms_hourglass_top else if (job?.status == TranscriptionStatus.Failed)
                        R.drawable.ms_warning else R.drawable.ms_description, 24.dp)
                }
            }
        }
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(title, fontSize = 25.sp, lineHeight = 32.sp, fontWeight = FontWeight.Bold)
            Text(subtitle, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = androidx.compose.ui.text.style.TextAlign.Center)
        }
        if (pending) {
            if (running || job.processedMillis > 0) Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                val percent = job.percent(recording.durationMillis)
                DesignProgressIndicator(progress = { percent / 100f }, modifier = Modifier.weight(1f))
                Text("$percent%", fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
            }
            Row(Modifier.fillMaxWidth().padding(top = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                DesignSecondaryAction(onClick = onShowTasks, modifier = Modifier.weight(1f).heightIn(min = 48.dp)) {
                    Icon(androidx.compose.ui.res.painterResource(R.drawable.ms_file_open), null, Modifier.size(20.dp))
                    Spacer(Modifier.width(6.dp)); Text("查看队列", fontWeight = FontWeight.SemiBold)
                }
                DesignPrimaryAction(onClick = onCancel, enabled = !queue.storageFailed, modifier = Modifier.weight(1f).heightIn(min = 48.dp)) {
                    Icon(androidx.compose.ui.res.painterResource(R.drawable.ms_pause), null, Modifier.size(20.dp))
                    Spacer(Modifier.width(6.dp)); Text("取消任务", fontWeight = FontWeight.SemiBold)
                }
            }
        } else DesignPrimaryAction(onClick = onStart, enabled = supported && !queue.storageFailed,
            modifier = Modifier.fillMaxWidth().padding(top = 12.dp).heightIn(min = 48.dp)) {
            Text(if (job?.status == TranscriptionStatus.Done || job?.status == TranscriptionStatus.Failed) "重新转写" else "开始转写")
        }
    }
}

@Composable
internal fun AutoTranscriptionPrompt(recording: Boolean) {
    val state by TranscriptionQueue.state.collectAsState()
    val context = LocalContext.current
    val supported = remember(context) { OfflineModels(context).supported }
    if (recording && state.askAboutAutomatic && !state.storageFailed && supported) Surface(
        shape = MaterialTheme.shapes.extraLarge,
        color = MaterialTheme.colorScheme.primaryContainer,
    ) {
        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        DesignArt(R.drawable.ms_autorenew, 49.dp)
        DesignSection("保存后自动转写？")
        Text("录音保存成功后自动加入离线转写队列。这个选择也适用于当前录音。")
        DesignPrimaryAction(onClick = { TranscriptionQueue.setAutomatic(true) }, modifier = Modifier.fillMaxWidth()) { Text("开启自动转写") }
        TextButton(onClick = { TranscriptionQueue.setAutomatic(false) }, modifier = Modifier.fillMaxWidth()) { Text("保持手动") }
    }
    }
}
