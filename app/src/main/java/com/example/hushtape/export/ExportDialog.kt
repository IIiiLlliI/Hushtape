package com.example.hushtape.export

import android.app.Activity
import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.DocumentsContract
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import com.example.hushtape.ui.*
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.MaterialTheme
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
import com.example.hushtape.recording.SavedRecording
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.util.UUID

class ExportFileProvider : FileProvider()

@Composable
internal fun RecordingExportDialog(recordings: List<SavedRecording>?, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val shareTitle = stringResource(R.string.export_share)
    val scope = rememberCoroutineScope()
    var pendingSave by rememberSaveable { mutableStateOf<String?>(null) }
    var formats by rememberSaveable { mutableIntStateOf(1 shl ExportFormat.M4A.ordinal) }
    var plan by remember { mutableStateOf<ExportPlan?>(null) }
    var staged by remember { mutableStateOf<File?>(null) }
    var working by remember { mutableStateOf(false) }
    var message by remember { mutableIntStateOf(0) }
    val savePicker = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        val path = pendingSave
        pendingSave = null
        val uri = result.data?.data
        if (result.resultCode == Activity.RESULT_OK && uri != null && path != null) {
            working = true
            message = 0
            scope.launch {
                try {
                    saveExport(context, File(path), uri)
                    message = R.string.export_saved
                } catch (error: Exception) {
                    if (error is CancellationException) throw error
                    message = R.string.export_failed
                } finally {
                    working = false
                }
            }
        }
    }
    if (recordings == null) return

    fun reset() {
        formats = 1 shl ExportFormat.M4A.ordinal
        plan = null
        staged = null
        message = 0
        onDismiss()
    }

    fun deliver(prepared: ExportPlan, save: Boolean) {
        working = true
        message = 0
        scope.launch {
            try {
                val file = staged?.takeIf(File::isFile) ?: stageExport(context, prepared).also { staged = it }
                if (save) {
                    pendingSave = file.absolutePath
                    savePicker.launch(Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
                        .setType(prepared.mime).putExtra(Intent.EXTRA_TITLE, file.name))
                } else {
                    val uri = FileProvider.getUriForFile(context, "${context.packageName}.exports", file)
                    val share = Intent(Intent.ACTION_SEND).setType(prepared.mime).putExtra(Intent.EXTRA_STREAM, uri)
                        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    share.clipData = ClipData.newRawUri(file.name, uri)
                    context.startActivity(Intent.createChooser(share, shareTitle))
                }
            } catch (error: Exception) {
                if (error is CancellationException) throw error
                pendingSave = null
                message = R.string.export_failed
            } finally {
                working = false
            }
        }
    }

    val prepared = plan
    val busy = working || pendingSave != null
    val toast = remember { SnackbarHostState() }
    val selectedFormats = ExportFormat.entries.filter { formats and (1 shl it.ordinal) != 0 }
    androidx.activity.compose.BackHandler { if (!busy) reset() }
    Box(Modifier.fillMaxSize()) {
    DesignPage {
        DesignHeader("导出", { if (!busy) reset() })
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            if (prepared == null) {
                DesignSection("选择格式")
                for (format in ExportFormat.entries) {
                    val bit = 1 shl format.ordinal
                    val checked = formats and bit != 0
                    val (description, icon) = when (format) {
                        ExportFormat.M4A -> "原始录音" to R.drawable.ms_audio_file
                        ExportFormat.TXT -> "纯文本字幕" to R.drawable.ms_description
                        ExportFormat.SRT -> "带时间轴字幕" to R.drawable.ms_subtitles
                    }
                    DesignCheckRow(format.name, description, icon, checked = checked, enabled = !busy) { selected ->
                        formats = if (selected) formats or bit else formats and bit.inv()
                    }
                }
            } else {
                if (prepared.entries.isNotEmpty()) DesignSection(prepared.name)
                if (prepared.missing.isNotEmpty()) {
                    Text(stringResource(R.string.export_missing))
                    for (item in prepared.missing) {
                        Text(stringResource(R.string.export_missing_item, item.title, item.formats.joinToString(" / ") { it.name }))
                    }
                    Text(stringResource(if (prepared.entries.isEmpty()) R.string.export_no_files else R.string.export_continue_available))
                }
            }
            if (working) Text(stringResource(R.string.export_working))
            if (message != 0) Text(stringResource(message))
        }
        if (prepared == null) {
            if (selectedFormats.isNotEmpty()) Text("已选 ${selectedFormats.joinToString(" · ") { it.name }}",
                color = MaterialTheme.colorScheme.onSurfaceVariant)
            DesignPrimaryAction(enabled = selectedFormats.isNotEmpty() && recordings.isNotEmpty() && !busy,
                modifier = Modifier.fillMaxWidth().height(50.dp), onClick = {
                    val selected = selectedFormats.toSet()
                    working = true
                    message = 0
                    scope.launch {
                        try {
                            plan = withContext(Dispatchers.IO) {
                                planExport(recordings.map { snapshotSource(it, selected) }, selected, "Hushtape")
                            }
                            if (plan?.entries?.isNotEmpty() == true) {
                                scope.launch { toast.showSnackbar("导出已准备", duration = SnackbarDuration.Short) }
                            }
                        } catch (error: Exception) {
                            if (error is CancellationException) throw error
                            message = R.string.export_failed
                        } finally {
                            working = false
                        }
                    }
                }) { Text("继续") }
        } else {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                DesignSecondaryAction(enabled = prepared.entries.isNotEmpty() && !busy, onClick = { deliver(prepared, false) },
                    modifier = Modifier.weight(1f)) { Text(stringResource(R.string.export_share)) }
                DesignPrimaryAction(enabled = prepared.entries.isNotEmpty() && !busy, onClick = { deliver(prepared, true) },
                    modifier = Modifier.weight(1f)) { Text(stringResource(R.string.export_save)) }
            }
            TextButton(enabled = !busy, onClick = {
                if (message == R.string.export_saved) reset() else { plan = null; staged = null; message = 0 }
            }) { Text(if (message == R.string.export_saved) "完成" else "返回选择格式") }
        }
    }
    PrototypeToast(toast, Modifier.align(Alignment.BottomCenter).padding(bottom = 64.dp))
    }
}

private fun exportRoot(context: Context) = File(context.cacheDir, "recording-exports")

private suspend fun stageExport(context: Context, plan: ExportPlan): File = withContext(Dispatchers.IO) {
    val current = currentCoroutineContext()
    val root = exportRoot(context)
    val expiredBefore = System.currentTimeMillis() - 24 * 60 * 60 * 1_000L
    root.listFiles()?.filter { it.isDirectory && it.lastModified() < expiredBefore }?.forEach(File::deleteRecursively)
    val directory = File(root, UUID.randomUUID().toString())
    if (!directory.mkdirs()) throw IOException("Cannot create export directory")
    val output = File(directory, plan.name)
    var finished = false
    try {
        writeExport(plan, output, { context.getString(R.string.transcript_speaker_number, it.toLong() + 1) }, current::ensureActive)
        current.ensureActive()
        finished = true
        output
    } finally {
        if (!finished) directory.deleteRecursively()
    }
}

private suspend fun saveExport(context: Context, file: File, uri: Uri) = withContext(Dispatchers.IO) {
    if (uri.scheme != "content" || uri.authority == "${context.packageName}.exports") throw IOException("Invalid export destination")
    val current = currentCoroutineContext()
    val root = exportRoot(context).canonicalPath + File.separator
    if (!file.canonicalPath.startsWith(root) || !file.isFile) throw IOException("Export file is unavailable")
    val resolver = context.contentResolver
    var finished = false
    try {
        file.inputStream().use { input ->
            val output = resolver.openOutputStream(uri, "wt") ?: throw IOException("Cannot open export destination")
            output.use { copyExport(input, it, current::ensureActive) }
        }
        finished = true
    } finally {
        // The create-document request creates a new file. Remove a partially written result where supported.
        if (!finished) runCatching { DocumentsContract.deleteDocument(resolver, uri) }
    }
}
