// 设置里负责语言、VAD、说话人区分和模型目录入口的表单。语言范围取自所选引擎，录音偏好与模型偏好分别委托给已有存储。

package com.example.hushtape.feature.settings

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.example.hushtape.R
import com.example.hushtape.offline.ModelDownloads
import com.example.hushtape.offline.OfflineModels
import com.example.hushtape.offline.TranscriptionQueue
import com.example.hushtape.offline.models.TranscriptionLanguage
import com.example.hushtape.offline.models.TranscriptionOptions
import com.example.hushtape.ui.components.AppIcon
import com.example.hushtape.ui.components.ListRow
import com.example.hushtape.ui.components.PageHeader
import com.example.hushtape.ui.components.PageLayout
import com.example.hushtape.ui.components.SectionTitle
import com.example.hushtape.ui.components.SingleChoiceSheet
import com.example.hushtape.ui.components.SwitchRow

/** 设置页。录音通知、自动转写和模型参数分别由各自的状态源管理。 */
@Composable
internal fun SettingsScreen(
    onExport: () -> Unit, onModels: () -> Unit, bottomClearance: Dp = 0.dp,
    onNoticeAppearance: () -> Unit
) {
    val context = LocalContext.current
    val models = remember(context) { OfflineModels(context) }
    // 设置标签常驻，进度变化无需重新渲染开关或语言选项。
    val queue = TranscriptionQueue.state.collectAsState()
    val automatic by remember { derivedStateOf { queue.value.automatic } }
    val storageFailed by remember { derivedStateOf { queue.value.storageFailed } }
    val catalog = ModelDownloads.state.collectAsState()
    val model by remember { derivedStateOf { catalog.value.selected } }
    // 语言、语音检测和说话人配置随选中模型重新读取，防止沿用上一个后端的选项。
    var options by remember(models, model) { mutableStateOf(models.transcriptionOptions(model)) }
    // 语言入口受识别后端能力限制，切换模型时同步刷新选项。
    val canChooseLanguage = models.supported && model.languageOptions.size > 1
    var choosingLanguage by remember(model) { mutableStateOf(false) }
    LaunchedEffect(models) { ModelDownloads.initialize(context) }

    /** 更新本地展示和持久化选项，新建任务从存储读取配置。 */
    fun update(next: TranscriptionOptions) {
        options = next
        models.setTranscriptionOptions(next, model)
    }

    PageLayout(Modifier.padding(bottom = bottomClearance), scrollable = true) {
        PageHeader(stringResource(R.string.settings_navigation))
        Spacer(Modifier.height(5.dp))
        SectionTitle("显示与通知")
        ListRow(
            "定制录音常驻通知",
            "标题、文本和图标",
            R.drawable.ms_mic,
            onClick = onNoticeAppearance
        )
        ListRow("导出录音", "选择一条或多条录音", R.drawable.ms_airline_stops, onClick = onExport)
        Spacer(Modifier.height(8.dp))
        SectionTitle("离线转写")
        if (!models.supported) Text(stringResource(R.string.offline_models_missing))
        // 自动转写开关控制新录音是否入队，后续开关修改模型推理选项，二者保存位置不同。
        SwitchRow(
            stringResource(R.string.transcription_auto), "保存成功后加入任务队列", R.drawable.ms_autorenew,
            automatic, enabled = models.supported && !storageFailed,
            onCheckedChange = TranscriptionQueue::setAutomatic
        )
        SwitchRow(
            stringResource(R.string.transcription_vad), "跳过静音和非语音段", R.drawable.ms_graphic_eq,
            options.vad, enabled = models.supported
        ) { update(options.copy(vad = it)) }
        SwitchRow(
            "识别说话人", "文字完成后区分不同说话人", R.drawable.ms_record_voice_over,
            options.speakers, enabled = models.supported
        ) { update(options.copy(speakers = it)) }
        // 单语言后端保留只读说明，只有可切换时才同时提供点击入口和行尾箭头。
        ListRow(
            stringResource(R.string.transcription_language),
            if (model.languageOptions.size == 1) "由模型识别语言" else options.language.displayName,
            R.drawable.ms_language,
            onClick = if (canChooseLanguage) ({ choosingLanguage = true }) else null,
            trailing = { if (canChooseLanguage) AppIcon(R.drawable.ms_chevron_right, 19.dp) })
        ListRow(
            stringResource(R.string.offline_models_title),
            "当前使用 ${model.displayName} · ${if (model.bundled) "内置" else "已下载"}",
            R.drawable.ms_deployed_code,
            highlighted = true,
            onClick = onModels
        )
    }
    // 单选弹窗仅列出当前模型声明的语言，提交后保留同一模型的其他选项。
    if (choosingLanguage) SingleChoiceSheet(
        title = stringResource(R.string.transcription_language),
        options = model.languageOptions,
        selected = options.language,
        art = R.drawable.ms_equalizer,
        label = { it.displayName },
        onDismiss = { choosingLanguage = false },
        onSelect = { update(options.copy(language = it)) },
    )
}


private val TranscriptionLanguage.displayName: String
    get() = when (this) {
        TranscriptionLanguage.Auto -> "自动识别"
        TranscriptionLanguage.Chinese -> "普通话"
        TranscriptionLanguage.English -> "英语"
        TranscriptionLanguage.Japanese -> "日语"
        TranscriptionLanguage.Korean -> "韩语"
        TranscriptionLanguage.Cantonese -> "粤语"
    }
