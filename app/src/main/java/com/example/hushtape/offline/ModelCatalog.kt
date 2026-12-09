package com.example.hushtape.offline

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.hushtape.R
import com.example.hushtape.ui.*
import java.util.Locale
import kotlinx.coroutines.launch

@Composable
internal fun ModelCatalog(onBack: () -> Unit, detailModel: AsrModel? = null,
    onOpenModel: (AsrModel) -> Unit = {}, onModelSelected: () -> Unit = {}) {
    val context = LocalContext.current
    val models = remember(context) { OfflineModels(context) }
    val state by ModelDownloads.state.collectAsState()
    val queue by TranscriptionQueue.state.collectAsState()
    var deleting by rememberSaveable { mutableStateOf(false) }
    val snack = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val model = detailModel
    LaunchedEffect(models) { ModelDownloads.initialize(context) }
    var previousSelected by remember { mutableStateOf(state.selected) }
    LaunchedEffect(state.selected) {
        if (model != null && previousSelected != state.selected && model == state.selected) onModelSelected()
        previousSelected = state.selected
    }
    Scaffold(contentWindowInsets = WindowInsets(0, 0, 0, 0), containerColor = androidx.compose.ui.graphics.Color.Transparent, snackbarHost = { PrototypeToast(snack) }) { padding ->
        DesignPage(Modifier.padding(padding), scrollable = true) {
            DesignHeader(if (model == null) "离线模型" else "模型详情", onBack)
            ModelDetailCard(model ?: state.selected, state,
                heading = if (model == null) "当前模型" else "离线模型",
                subtitle = if (model == null) "音频与字幕仅保存在本机" else null,
                onClick = if (model == null) ({ onOpenModel(state.selected) }) else null)
            if (!models.supported) {
                Text("此安装包或设备没有可用的离线模型。")
            } else if (model == null) {
                DesignSection("可用模型")
                for (entry in AsrModel.entries) {
                    DesignRow(entry.displayName, "${entry.purpose}  ·  ${modelSize(entry.size)}  ·  ${modelStatus(entry, state)}",
                        R.drawable.ms_deployed_code, highlighted = entry == state.selected, onClick = { onOpenModel(entry) })
                }
            } else {
                ModelParameters(model)
                val active = state.active == model
                val downloaded = model in state.available
                state.messages[model]?.let { DesignMessage(it, error = !it.startsWith("已取消")) }
                if (active && state.action == "下载") {
                    val fraction = (state.bytes.toFloat() / model.size).coerceIn(0f, 1f)
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        DesignProgressIndicator(progress = { fraction }, modifier = Modifier.weight(1f))
                        Text("${(fraction * 100).toInt()}%", style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.SemiBold)
                    }
                    if (fraction >= 1f) DesignMessage("正在校验并保存…")
                } else if (active) Text("正在${state.action}…")
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (active && state.action == "下载") DesignPrimaryAction(onClick = ModelDownloads::cancel,
                        modifier = Modifier.weight(1f)) { Text("取消下载") }
                    else if (!downloaded) DesignPrimaryAction(onClick = { ModelDownloads.download(model) }, enabled = state.active == null,
                        modifier = Modifier.weight(1f)) { Text(if (model in state.messages) "重试下载" else "下载模型") }
                    else {
                        DesignPrimaryAction(onClick = { ModelDownloads.select(model) }, enabled = state.active == null && state.selected != model,
                            modifier = Modifier.weight(1f)) {
                            Icon(androidx.compose.ui.res.painterResource(R.drawable.ms_check_circle), null, Modifier.size(19.dp))
                            Spacer(Modifier.width(4.dp))
                            Text(if (state.selected == model) "当前使用" else "使用模型")
                        }
                        if (!model.bundled) DesignSecondaryAction(onClick = {
                            if (queue.jobs.any { it.pending }) scope.launch {
                                snack.showSnackbar("有活跃转写任务，暂不能删除模型", duration = SnackbarDuration.Short)
                            } else deleting = true
                        }, enabled = state.active == null, modifier = Modifier.weight(1f)) {
                            Icon(androidx.compose.ui.res.painterResource(R.drawable.ms_delete), null, Modifier.size(19.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("删除下载文件")
                        }
                    }
                }
            }
        }
    }
    if (deleting && model != null) DesignSheet({ deleting = false }, showHandle = false) {
        DesignConfirmationContent("删除 ${model.displayName}？",
            "释放 ${modelSize(model.size)}。如果这是当前模型，会切回内置 Base。有活跃转写任务时无法删除。",
            "删除模型", R.drawable.ms_delete, onDismiss = { deleting = false },
            onConfirm = { deleting = false; ModelDownloads.delete(model) })
    }
}

@Composable
private fun ModelDetailCard(
    model: AsrModel,
    state: ModelDownloadState,
    heading: String,
    subtitle: String? = null,
    onClick: (() -> Unit)? = null,
) {
    val action = if (onClick == null) Modifier else Modifier.clickable(role = Role.Button, onClick = onClick)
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
            DesignArt(R.drawable.ms_deployed_code, 32.dp, modifier = Modifier.offset(y = 4.dp))
            Column(Modifier.weight(1f)) {
                Text(heading, style = MaterialTheme.typography.bodySmall)
                Spacer(Modifier.height(3.dp))
                Text(model.displayName, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(10.dp))
                Text(subtitle ?: "${modelSize(model.size)} · ${modelStatus(model, state)}", style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}

private data class ModelParameter(val label: String, val value: String, val icon: Int, val url: String? = null)

@Composable
private fun ModelParameters(model: AsrModel) {
    val uriHandler = androidx.compose.ui.platform.LocalUriHandler.current
    val usage = listOf(
        ModelParameter("用途", model.purpose, R.drawable.ms_task_alt),
        ModelParameter("语言", model.languages, R.drawable.ms_language),
        ModelParameter("模型大小", modelSize(model.size), R.drawable.ms_storage),
    )
    val technical = buildList {
        model.parameters?.let { add(ModelParameter("参数量", it, R.drawable.ms_memory)) }
        add(ModelParameter("量化", model.format, R.drawable.ms_compress))
        add(ModelParameter("运行引擎", model.engine.label, R.drawable.ms_memory))
        add(ModelParameter("权重版本", model.version, R.drawable.ms_deployed_code))
        add(ModelParameter("来源", model.source.first, R.drawable.ms_link, model.source.second))
        add(ModelParameter("许可", model.license.first, R.drawable.ms_verified, model.license.second))
    }
    for ((title, parameters) in listOf("使用信息" to usage, "技术信息" to technical)) {
        DesignSection(title)
        Surface(shape = MaterialTheme.shapes.extraLarge) {
            Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)) {
                for ((index, row) in parameters.withIndex()) {
                    val link = row.url
                    Row(
                        Modifier.fillMaxWidth().padding(vertical = 8.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        DesignArt(row.icon, 21.dp)
                        Text(row.label, Modifier.width(70.dp), style = MaterialTheme.typography.bodyMedium)
                        Text(row.value, Modifier.weight(1f).then(if (link != null)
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
