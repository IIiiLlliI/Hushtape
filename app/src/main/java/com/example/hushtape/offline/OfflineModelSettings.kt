package com.example.hushtape.offline

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.example.hushtape.R
import com.example.hushtape.ui.*

@Composable
internal fun OfflineModelSettings(onExport: () -> Unit, onModels: () -> Unit, bottomClearance: Dp = 0.dp,
    onNoticeAppearance: () -> Unit = {}) {
    val context = LocalContext.current
    val models = remember(context) { OfflineModels(context) }
    val queue by TranscriptionQueue.state.collectAsState()
    val catalog by ModelDownloads.state.collectAsState()
    val model = catalog.selected
    var options by remember(models, model) { mutableStateOf(models.transcriptionOptions(model)) }
    val canChooseLanguage = models.supported && model.languageOptions.size > 1
    var choosingLanguage by remember(model) { mutableStateOf(false) }
    LaunchedEffect(models) { ModelDownloads.initialize(context) }

    fun update(next: TranscriptionOptions) {
        options = next
        models.setTranscriptionOptions(next, model)
    }

    DesignPage(Modifier.padding(bottom = bottomClearance), scrollable = true) {
        DesignHeader("设置")
        Spacer(Modifier.height(5.dp))
        DesignSection("显示与通知")
        DesignRow("定制录音常驻通知", "标题、文本和图标", R.drawable.ms_mic, onClick = onNoticeAppearance)
        DesignRow("导出录音", "选择一条或多条录音", R.drawable.ms_airline_stops, onClick = onExport)
        Spacer(Modifier.height(8.dp))
        DesignSection("离线转写")
        if (!models.supported) Text("此安装包或设备没有可用的离线模型。")
        DesignSwitchRow("保存后自动转写", "保存成功后加入任务队列", R.drawable.ms_autorenew,
            queue.automatic, enabled = models.supported && !queue.storageFailed,
            onCheckedChange = TranscriptionQueue::setAutomatic)
        DesignSwitchRow("语音活动检测", "跳过静音和非语音段", R.drawable.ms_graphic_eq,
            options.vad, enabled = models.supported) { update(options.copy(vad = it)) }
        DesignSwitchRow("识别说话人", "文字完成后区分不同说话人", R.drawable.ms_record_voice_over,
            options.speakers, enabled = models.supported) { update(options.copy(speakers = it)) }
        DesignRow("转写语言",
            if (model.languageOptions.size == 1) "由模型识别语言" else options.language.displayName,
            R.drawable.ms_language, onClick = if (canChooseLanguage) ({ choosingLanguage = true }) else null,
            trailing = { if (canChooseLanguage) DesignArt(R.drawable.ms_chevron_right, 19.dp) })
        DesignRow("离线模型", "当前使用 ${model.displayName} · ${if (model.bundled) "内置" else "已下载"}", R.drawable.ms_deployed_code,
            highlighted = true, onClick = onModels)
    }
    if (choosingLanguage) DesignSingleChoiceSheet(
        title = "转写语言",
        options = model.languageOptions,
        selected = options.language,
        art = R.drawable.ms_equalizer,
        label = { it.displayName },
        onDismiss = { choosingLanguage = false },
        onSelect = { update(options.copy(language = it)) },
    )
}


private val TranscriptionLanguage.displayName: String get() = when (this) {
    TranscriptionLanguage.Auto -> "自动识别"
    TranscriptionLanguage.Chinese -> "普通话"
    TranscriptionLanguage.English -> "英语"
    TranscriptionLanguage.Japanese -> "日语"
    TranscriptionLanguage.Korean -> "韩语"
    TranscriptionLanguage.Cantonese -> "粤语"
}
