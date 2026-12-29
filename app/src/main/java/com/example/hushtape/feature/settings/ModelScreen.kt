// 模型目录和详情页面。展示字段来自 AsrModel，操作按钮以真实下载、校验、选中和队列状态为准。

package com.example.hushtape.feature.settings

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.hushtape.R
import com.example.hushtape.offline.ModelDownloadState
import com.example.hushtape.offline.ModelDownloads
import com.example.hushtape.offline.OfflineModels
import com.example.hushtape.offline.TranscriptionQueue
import com.example.hushtape.offline.models.AsrModel
import com.example.hushtape.ui.components.AppBottomSheet
import com.example.hushtape.ui.components.AppIcon
import com.example.hushtape.ui.components.AppProgressIndicator
import com.example.hushtape.ui.components.AppSnackbar
import com.example.hushtape.ui.components.ConfirmationContent
import com.example.hushtape.ui.components.InlineMessage
import com.example.hushtape.ui.components.ListRow
import com.example.hushtape.ui.components.PageHeader
import com.example.hushtape.ui.components.PageLayout
import com.example.hushtape.ui.components.PrimaryButton
import com.example.hushtape.ui.components.SecondaryButton
import com.example.hushtape.ui.components.SectionTitle
import java.util.Locale
import kotlinx.coroutines.launch

/**
 * 模型列表与详情共用下载状态。列表负责导航，详情组合参数、安装进度和模型操作。
 *
 * 目录模式展示当前模型摘要和所有候选，详情模式复用摘要卡并追加参数与操作区。
 * 用户正在浏览的模型、默认模型和下载中的模型可能是三个不同的目录项。
 */
@Composable
internal fun ModelScreen(
    onBack: () -> Unit, detailModel: AsrModel? = null,
    onOpenModel: (AsrModel) -> Unit = {}, onModelSelected: () -> Unit = {}
) {
    val context = LocalContext.current
    val models = remember(context) { OfflineModels(context) }
    val state by ModelDownloads.state.collectAsState()
    var deleting by rememberSaveable { mutableStateOf(false) }
    val snack = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    // 详情标识解析为目录项，选择状态独立来自 ModelDownloads。
    val model = detailModel
    LaunchedEffect(models) { ModelDownloads.initialize(context) }
    // 以进入页面时的默认模型为比较基准。仅详情页观察到实际切换后才通知上层返回。
    var previousSelected by remember { mutableStateOf(state.selected) }
    LaunchedEffect(state.selected) {
        if (model != null && previousSelected != state.selected && model == state.selected) onModelSelected()
        previousSelected = state.selected
    }
    Scaffold(
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        containerColor = androidx.compose.ui.graphics.Color.Transparent,
        snackbarHost = { AppSnackbar(snack) }) { padding ->
        PageLayout(Modifier.padding(padding), scrollable = true) {
            PageHeader(if (model == null) stringResource(R.string.offline_models_title) else "模型详情", onBack)
            // 目录页展示当前使用项并允许进入详情，详情页展示正在浏览的项，两者不一定相同。
            ModelDetailCard(
                model ?: state.selected, state,
                heading = if (model == null) "当前模型" else stringResource(R.string.offline_models_title),
                subtitle = if (model == null) "音频与字幕仅保存在本机" else null,
                onClick = if (model == null) ({ onOpenModel(state.selected) }) else null
            )
            if (!models.supported) {
                Text(stringResource(R.string.offline_models_missing))
            } else if (model == null) {
                SectionTitle("可用模型")
                // 目录顺序与模型枚举一致。高亮表示默认识别器，安装状态由副标题单独展示。
                for (entry in AsrModel.entries) {
                    ListRow(
                        entry.displayName,
                        "${entry.purpose}  ·  ${modelSize(entry.size)}  ·  ${
                            modelStatus(
                                entry,
                                state
                            )
                        }",
                        R.drawable.ms_deployed_code,
                        highlighted = entry == state.selected,
                        onClick = { onOpenModel(entry) })
                }
            } else {
                ModelParameters(model)
                // active 对应正在执行的操作，downloaded 对应已验证的安装结果，下载完成前两者不能互换。
                val active = state.active == model
                val downloaded = model in state.available
                state.messages[model]?.let { InlineMessage(it, error = !it.startsWith("已取消")) }
                if (active && state.action == "下载") {
                    // 下载字节达到总量后仍需等待文件校验，完成状态由安装结果决定。
                    val fraction = (state.bytes.toFloat() / model.size).coerceIn(0f, 1f)
                    Row(
                        Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        AppProgressIndicator(
                            progress = { fraction },
                            modifier = Modifier.weight(1f)
                        )
                        Text(
                            "${(fraction * 100).toInt()}%",
                            style = MaterialTheme.typography.bodySmall,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                    if (fraction >= 1f) InlineMessage("正在校验并保存…")
                } else if (active) Text("正在${state.action}…")
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    // 只有正在下载的条目提供取消入口。其他模型等待当前操作完成，避免并发修改安装目录。
                    if (active && state.action == "下载") PrimaryButton(
                        onClick = ModelDownloads::cancel,
                        modifier = Modifier.weight(1f)
                    ) { Text("取消下载") }
                    else if (!downloaded) PrimaryButton(
                        onClick = { ModelDownloads.download(model) },
                        enabled = state.active == null,
                        modifier = Modifier.weight(1f)
                    ) { Text(if (model in state.messages) "重试下载" else "下载模型") }
                    else {
                        // 已安装模型可以切换为默认项。当前项保留选中标识，不重复提交选择。
                        PrimaryButton(
                            onClick = { ModelDownloads.select(model) },
                            enabled = state.active == null && state.selected != model,
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(
                                androidx.compose.ui.res.painterResource(R.drawable.ms_check_circle),
                                null,
                                Modifier.size(19.dp)
                            )
                            Spacer(Modifier.width(4.dp))
                            Text(if (state.selected == model) "当前使用" else "使用模型")
                        }
                        // 内置权重随应用发布，不对其显示删除入口。
                        if (!model.bundled) SecondaryButton(onClick = {
                            // 删除前核对任务引用，避免移除恢复转写仍需使用的模型。
                            if (TranscriptionQueue.state.value.jobs.any { it.pending }) scope.launch {
                                snack.showSnackbar(
                                    "有活跃转写任务，暂不能删除模型",
                                    duration = SnackbarDuration.Short
                                )
                            } else deleting = true
                        }, enabled = state.active == null, modifier = Modifier.weight(1f)) {
                            Icon(
                                androidx.compose.ui.res.painterResource(R.drawable.ms_delete),
                                null,
                                Modifier.size(19.dp)
                            )
                            Spacer(Modifier.width(4.dp))
                            Text("删除下载文件")
                        }
                    }
                }
            }
        }
    }
    if (deleting && model != null) AppBottomSheet({ deleting = false }, showHandle = false) {
        ConfirmationContent(
            "删除 ${model.displayName}？",
            "释放 ${modelSize(model.size)}。如果这是当前模型，会切回内置 Base。有活跃转写任务时无法删除。",
            "删除模型", R.drawable.ms_delete, onDismiss = { deleting = false },
            onConfirm = { deleting = false; ModelDownloads.delete(model) })
    }
}

/** 模型详情摘要卡，将展示字段与下载操作区分开布局。 */
@Composable
private fun ModelDetailCard(
    model: AsrModel,
    state: ModelDownloadState,
    heading: String,
    subtitle: String? = null,
    onClick: (() -> Unit)? = null,
) {
    // 摘要卡仅在目录模式附加点击语义，详情模式只承载展示内容。
    val action =
        if (onClick == null) Modifier else Modifier.clickable(role = Role.Button, onClick = onClick)
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(40.dp),
        color = MaterialTheme.colorScheme.primaryContainer,
        shadowElevation = 3.dp,
    ) {
        Row(
            Modifier.fillMaxWidth().then(action).padding(horizontal = 20.dp, vertical = 20.dp),
            horizontalArrangement = Arrangement.spacedBy(18.dp),
            verticalAlignment = Alignment.Top,
        ) {
            AppIcon(R.drawable.ms_deployed_code, 32.dp, modifier = Modifier.offset(y = 4.dp))
            Column(Modifier.weight(1f)) {
                Text(heading, style = MaterialTheme.typography.bodySmall)
                Spacer(Modifier.height(3.dp))
                Text(
                    model.displayName,
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.Bold
                )
                Spacer(Modifier.height(10.dp))
                // 目录页提供隐私说明，详情页未指定副标题时显示模型体积和当前状态。
                Text(
                    subtitle ?: "${modelSize(model.size)} · ${modelStatus(model, state)}",
                    style = MaterialTheme.typography.bodySmall
                )
            }
        }
    }
}

private data class ModelParameter(
    val label: String,
    val value: String,
    val icon: Int,
    val url: String? = null
)

/** 按目录项生成模型参数行，供不同识别后端共用。 */
@Composable
private fun ModelParameters(model: AsrModel) {
    val uriHandler = androidx.compose.ui.platform.LocalUriHandler.current
    val usage = listOf(
        ModelParameter("用途", model.purpose, R.drawable.ms_task_alt),
        ModelParameter("语言", model.languages, R.drawable.ms_language),
        ModelParameter("模型大小", modelSize(model.size), R.drawable.ms_storage),
    )
    // 技术参数由目录元数据生成，缺失的可选字段不占用列表行。
    val technical = buildList {
        model.parameters?.let { add(ModelParameter("参数量", it, R.drawable.ms_memory)) }
        add(ModelParameter("量化", model.format, R.drawable.ms_compress))
        add(ModelParameter("运行引擎", model.engine.label, R.drawable.ms_memory))
        add(ModelParameter("权重版本", model.version, R.drawable.ms_deployed_code))
        add(ModelParameter("来源", model.source.first, R.drawable.ms_link, model.source.second))
        add(
            ModelParameter(
                "许可",
                model.license.first,
                R.drawable.ms_verified,
                model.license.second
            )
        )
    }
    // 使用信息和技术参数复用同一分组容器，来源与许可行携带可访问的外部地址。
    for ((title, parameters) in listOf("使用信息" to usage, "技术信息" to technical)) {
        SectionTitle(title)
        Surface(shape = MaterialTheme.shapes.extraLarge) {
            Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)) {
                for ((index, row) in parameters.withIndex()) {
                    val link = row.url
                    Row(
                        Modifier.fillMaxWidth().padding(vertical = 8.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        AppIcon(row.icon, 21.dp)
                        Text(
                            row.label,
                            Modifier.width(70.dp),
                            style = MaterialTheme.typography.bodyMedium
                        )
                        Text(
                            row.value, Modifier.weight(1f).then(
                                if (link != null)
                            Modifier.clickable { runCatching { uriHandler.openUri(link) } } else Modifier),
                            style = MaterialTheme.typography.bodySmall,
                            color = if (link != null) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface)
                    }
                    if (index < parameters.lastIndex) HorizontalDivider()
                }
            }
        }
    }
}

/** 将可用性与选中状态转换为目录行的状态文字。 */
private fun modelStatus(model: AsrModel, state: ModelDownloadState): String {
    val status = when {
        model.bundled -> "内置"
        model in state.available -> "已下载"
        else -> "未下载"
    }
    return if (model == state.selected) "$status · 当前使用" else status
}

private fun modelSize(bytes: Long): String =
    if (bytes >= 1_000_000_000L) String.format(Locale.ROOT, "%.2f GB", bytes / 1_000_000_000.0)
    else String.format(Locale.ROOT, "%.1f MB", bytes / 1_000_000.0)
