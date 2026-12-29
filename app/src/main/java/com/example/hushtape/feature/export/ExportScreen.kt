// 单条与批量导出的系统交互。确认缺项后在缓存生成产物，借系统文件选择器保存或通过 FileProvider 共享。

package com.example.hushtape.feature.export

import android.app.Activity
import android.content.ClipData
import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import com.example.hushtape.R
import com.example.hushtape.export.ExportFormat
import com.example.hushtape.export.ExportPlan
import com.example.hushtape.export.planExport
import com.example.hushtape.export.saveExport
import com.example.hushtape.export.snapshotSource
import com.example.hushtape.export.stageExport
import com.example.hushtape.recording.storage.SavedRecording
import com.example.hushtape.ui.components.AppSnackbar
import com.example.hushtape.ui.components.CheckRow
import com.example.hushtape.ui.components.PageHeader
import com.example.hushtape.ui.components.PageLayout
import com.example.hushtape.ui.components.PrimaryButton
import com.example.hushtape.ui.components.SecondaryButton
import com.example.hushtape.ui.components.SectionTitle
import java.io.File
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * 导出页面。格式选择生成 ExportPlan，预览区列出缺失项，保存与分享复用同一份临时产物。
 *
 * 快照与计划由 RecordingExport.kt 生成。页面持有格式选择和交付状态，
 * 临时文件位于应用缓存目录，用户选择的目标文档由系统返回的 URI 标识。
 */
@Composable
internal fun ExportScreen(recordings: List<SavedRecording>, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val shareTitle = stringResource(R.string.export_share)
    val scope = rememberCoroutineScope()
    var pendingSave by rememberSaveable { mutableStateOf<String?>(null) }
    var formats by rememberSaveable { mutableStateOf(listOf(ExportFormat.M4A)) }
    var plan by remember { mutableStateOf<ExportPlan?>(null) }
    var staged by remember { mutableStateOf<File?>(null) }
    var working by remember { mutableStateOf(false) }
    var message by remember { mutableIntStateOf(0) }
    val toast = remember { SnackbarHostState() }

    fun runExport(operation: suspend () -> Unit) {
        working = true
        message = 0
        scope.launch {
            try {
                operation()
            } catch (error: CancellationException) {
                throw error
            } catch (_: Exception) {
                pendingSave = null
                message = R.string.export_failed
            } finally {
                working = false
            }
        }
    }

    // 系统文件选择器返回时只使用当时的成品，避免重新生成后与预览不一致。
    val savePicker = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        val path = pendingSave
        pendingSave = null
        val uri = result.data?.data
        if (result.resultCode == Activity.RESULT_OK && uri != null && path != null) {
            runExport {
                saveExport(context, File(path), uri)
                message = R.string.export_saved
            }
        }
    }

    fun deliver(prepared: ExportPlan, save: Boolean) = runExport {
        val file = staged?.takeIf(File::isFile) ?: stageExport(context, prepared).also { staged = it }
        if (save) {
            pendingSave = file.absolutePath
            savePicker.launch(
                Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
                    .setType(prepared.mime).putExtra(Intent.EXTRA_TITLE, file.name)
            )
        } else {
            val uri = FileProvider.getUriForFile(context, "${context.packageName}.exports", file)
            val share = Intent(Intent.ACTION_SEND).setType(prepared.mime)
                .putExtra(Intent.EXTRA_STREAM, uri)
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            share.clipData = ClipData.newRawUri(file.name, uri)
            context.startActivity(Intent.createChooser(share, shareTitle))
        }
    }

    fun prepare() {
        val selected = formats.toSet()
        runExport {
            val result = withContext(Dispatchers.IO) {
                planExport(recordings.map { snapshotSource(it, selected) }, selected, "Hushtape")
            }
            plan = result
            if (result.entries.isNotEmpty()) scope.launch {
                toast.showSnackbar("导出已准备", duration = SnackbarDuration.Short)
            }
        }
    }

    val prepared = plan
    val busy = working || pendingSave != null
    // 生成文件或等待系统交付期间禁止丢弃当前计划。
    androidx.activity.compose.BackHandler { if (!busy) onDismiss() }
    Box(Modifier.fillMaxSize()) {
        PageLayout {
            PageHeader(stringResource(R.string.export_title), { if (!busy) onDismiss() })
            Column(
                Modifier.weight(1f).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                // prepared 为空时编辑格式，生成计划后在同一滚动区展示产物与缺失项。
                if (prepared == null) {
                    SectionTitle("选择格式")
                    for (format in ExportFormat.entries) {
                        val (description, icon) = when (format) {
                            ExportFormat.M4A -> "原始录音" to R.drawable.ms_audio_file
                            ExportFormat.TXT -> "纯文本字幕" to R.drawable.ms_description
                            ExportFormat.SRT -> "带时间轴字幕" to R.drawable.ms_subtitles
                        }
                        CheckRow(
                            format.name,
                            description,
                            icon,
                            checked = format in formats,
                            enabled = !busy
                        ) { selected ->
                            formats = if (selected) (formats + format).sortedBy { it.ordinal } else formats - format
                        }
                    }
                } else {
                    if (prepared.entries.isNotEmpty()) SectionTitle(prepared.name)
                    // 缺失项按录音列出。部分格式不可用时仍允许交付其余有效文件。
                    if (prepared.missing.isNotEmpty()) {
                        Text(stringResource(R.string.export_missing))
                        for (item in prepared.missing) {
                            Text(
                                stringResource(
                                    R.string.export_missing_item,
                                    item.title,
                                    item.formats.joinToString(" / ") { it.name })
                            )
                        }
                        Text(stringResource(if (prepared.entries.isEmpty()) R.string.export_no_files else R.string.export_continue_available))
                    }
                }
                if (working) Text(stringResource(R.string.export_working))
                if (message != 0) Text(stringResource(message))
            }
            // 底部操作区独立于格式列表，切换阶段时替换按钮内容，长列表不会将提交入口推出视口。
            if (prepared == null) {
                if (formats.isNotEmpty()) Text(
                    "已选 ${formats.joinToString(" · ") { it.name }}",
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                PrimaryButton(
                    enabled = formats.isNotEmpty() && recordings.isNotEmpty() && !busy,
                    modifier = Modifier.fillMaxWidth().height(50.dp),
                    onClick = ::prepare
                ) { Text("继续") }
            } else {
                // 分享与保存复用暂存产物，但分别通过 FileProvider 和系统文档选择器交付。
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    SecondaryButton(
                        enabled = prepared.entries.isNotEmpty() && !busy,
                        onClick = { deliver(prepared, false) },
                        modifier = Modifier.weight(1f)
                    ) { Text(stringResource(R.string.export_share)) }
                    PrimaryButton(
                        enabled = prepared.entries.isNotEmpty() && !busy,
                        onClick = { deliver(prepared, true) },
                        modifier = Modifier.weight(1f)
                    ) { Text(stringResource(R.string.export_save)) }
                }
                // 重新选择格式时同步丢弃原计划和缓存引用，避免下一次交付沿用旧内容。
                TextButton(enabled = !busy, onClick = {
                    if (message == R.string.export_saved) onDismiss() else {
                        plan = null; staged = null; message = 0
                    }
                }) { Text(if (message == R.string.export_saved) stringResource(R.string.export_done) else "返回选择格式") }
            }
        }
        AppSnackbar(toast, Modifier.align(Alignment.BottomCenter).padding(bottom = 64.dp))
    }
}
