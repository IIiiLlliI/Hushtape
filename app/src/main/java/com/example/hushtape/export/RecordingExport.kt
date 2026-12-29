// 导出规则的可测试核心。先取录音与字幕快照并生成计划，再写 M4A、TXT、SRT 或 ZIP。
// 路径名去重、字幕缺项和 SRT 时间格式统一在此处理，输出端由界面流程提供。

package com.example.hushtape.export

import com.example.hushtape.offline.pipeline.Caption
import com.example.hushtape.offline.pipeline.cleanTranscriptText
import com.example.hushtape.offline.pipeline.readTranscriptDocument
import com.example.hushtape.recording.storage.SavedRecording
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.text.Normalizer
import java.util.Locale
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

internal enum class ExportFormat(val suffix: String, val mime: String) {
    M4A("m4a", "audio/mp4"), TXT("txt", "text/plain"), SRT("srt", "application/x-subrip"),
}

/** 单条录音的导出快照，保存音频来源与当次读取的字幕，避免各格式分别解析文档。 */
internal data class ExportSource(
    val title: String,
    val audio: File?,
    val captions: List<Caption> = emptyList(),
    val names: Map<Int, String> = emptyMap(),
    val legacyText: String = "",
)

internal data class ExportMissing(val title: String, val formats: Set<ExportFormat>)
internal data class ExportEntry(
    val path: String,
    val format: ExportFormat,
    val source: ExportSource
)

internal data class ExportPlan(
    val name: String, val mime: String, val zip: Boolean, val entries: List<ExportEntry>,
    val missing: List<ExportMissing>
)

/** 汇总可用数据。字幕不可用时仍保留独立导出原音的能力。 */
internal fun snapshotSource(recording: SavedRecording, formats: Set<ExportFormat>): ExportSource {
    val audio = recording.file.takeIf { ExportFormat.M4A in formats && it.isFile }
    val source = ExportSource(recording.title, audio)
    // 只导出音频时无须读字幕；已有结构化字幕时取一份文档快照，后续 TXT/SRT 写入使用同一组姓名和时间。
    if (formats.none { it != ExportFormat.M4A }) return source
    return try {
        if (recording.timelineFile.isFile) {
            val parsed = readTranscriptDocument(recording.timelineFile)
            source.copy(captions = parsed.timeline.captions, names = parsed.names)
        } else if (ExportFormat.TXT in formats && recording.transcriptFile.isFile) {
            source.copy(legacyText = cleanTranscriptText(recording.transcriptFile.readText()))
        } else source
    } catch (_: IOException) {
        source
    }
}

/** 展开录音和格式组合，统一分配文件名并单独记录缺失项。 */
internal fun planExport(
    sources: List<ExportSource>,
    requested: Set<ExportFormat>,
    zipName: String
): ExportPlan {
    // 依据用户请求决定容器。缺失字幕可能缩减 ZIP 内容，但不会把多文件请求默默变成另一种交付格式。
    val single = sources.size == 1 && requested.size == 1
    val occupied = mutableSetOf<String>()
    val missing = mutableListOf<ExportMissing>()
    val entries = buildList {
        for (source in sources) {
            val unavailable = mutableSetOf<ExportFormat>()
            val base = uniqueName(safeName(source.title), occupied)
            for (format in ExportFormat.entries.filter { it in requested }) {
                // 纯文本只要求可读文字，SRT 必须有真实的片段时间。
                val exists = when (format) {
                    ExportFormat.M4A -> source.audio != null
                    ExportFormat.TXT -> source.captions.isNotEmpty() || source.legacyText.isNotBlank()
                    ExportFormat.SRT -> source.captions.isNotEmpty()
                }
                if (exists) {
                    val fileName = "$base.${format.suffix}"
                    add(ExportEntry(if (single) fileName else "$base/$fileName", format, source))
                    // 找不到某种格式时记入缺项供确认弹窗展示。同一录音的其他可用格式仍可写入导出计划。
                } else unavailable += format
            }
            if (unavailable.isNotEmpty()) missing += ExportMissing(base, unavailable)
        }
    }
    if (!single) return ExportPlan(
        "${safeName(zipName)}.zip",
        "application/zip",
        true,
        entries,
        missing
    )
    val format = requested.single()
    return ExportPlan(
        "${safeName(sources.single().title)}.${format.suffix}",
        format.mime,
        false,
        entries,
        missing
    )
}

/** 按计划直接输出单文件或写入 ZIP，具体编码由 writeEntry 复用。 */
internal fun writeExport(
    plan: ExportPlan,
    destination: File,
    speakerLabel: (Int) -> String,
    checkCancelled: () -> Unit
) {
    if (plan.entries.isEmpty()) throw IOException("No files to export")
    if (plan.zip) {
        ZipOutputStream(destination.outputStream().buffered()).use { zip ->
            for (entry in plan.entries) {
                checkCancelled()
                zip.putNextEntry(ZipEntry(entry.path))
                writeEntry(entry, zip, speakerLabel, checkCancelled)
                zip.closeEntry()
            }
        }
    } else destination.outputStream().buffered()
        .use { writeEntry(plan.entries.single(), it, speakerLabel, checkCancelled) }
}

/** 写入单个条目，外层输出流仍归调用方所有，压缩包后续条目需要继续写入。 */
private fun writeEntry(
    entry: ExportEntry,
    output: OutputStream,
    speakerLabel: (Int) -> String,
    checkCancelled: () -> Unit
) {
    val source = entry.source
    when (entry.format) {
        ExportFormat.M4A -> (source.audio
            ?: throw IOException("Recording unavailable")).inputStream().use {
            copyExport(it, output, checkCancelled)
        }

        ExportFormat.TXT, ExportFormat.SRT -> {
            val text = output.writer(Charsets.UTF_8)
            if (entry.format == ExportFormat.TXT && source.captions.isEmpty()) text.write(source.legacyText)
            for ((index, caption) in source.captions.withIndex()) {
                checkCancelled()
                // 导出优先使用字幕文档保存的姓名，缺名字时由调用方提供默认标签；换行压平以免破坏 SRT 的段落结构。
                val name = caption.speaker?.let { source.names[it] ?: speakerLabel(it) }
                    ?.lineSequence()?.filter(String::isNotBlank)?.joinToString(" ")
                if (entry.format == ExportFormat.SRT) {
                    text.write("${index + 1}\n${srtTime(caption.startMillis)} --> ${srtTime(caption.endMillis)}\n")
                }
                if (name != null) text.write("$name：")
                text.write(
                    caption.text.lineSequence().filter(String::isNotBlank).joinToString("\n")
                )
                text.write(if (entry.format == ExportFormat.SRT) "\n\n" else "\n")
            }
            // 文件流或 ZIP 条目的生命周期由外层写入器管理。
            text.flush()
        }
    }
}

/** 分块复制原始字节，在块边界检查取消状态。 */
internal fun copyExport(input: InputStream, output: OutputStream, checkCancelled: () -> Unit) {
    // 每次复制一小块并检查取消，长音频或 ZIP 项目不需要把整个文件一次读入内存。
    val buffer = ByteArray(64 * 1024)
    while (true) {
        checkCancelled()
        val count = input.read(buffer)
        if (count < 0) return
        output.write(buffer, 0, count)
    }
}

/** SRT 以逗号分隔三位毫秒，独立于界面使用的百分之一秒时间码。 */
private fun srtTime(millis: Long): String = String.format(
    Locale.ROOT, "%02d:%02d:%02d,%03d",
    millis / 3_600_000, millis / 60_000 % 60, millis / 1_000 % 60, millis % 1_000
)

private val reservedNames = Regex("(?i)^(CON|PRN|AUX|NUL|COM[1-9]|LPT[1-9])$")

/** 将显示标题转换为安全文件名，名称冲突由 uniqueName 单独处理。 */
private fun safeName(title: String): String {
    // 先统一 Unicode 表示并排除路径分隔符、控制字符和 Windows 保留文件名，再做同批命名去重。
    val normalized = Normalizer.normalize(title, Normalizer.Form.NFC)
    val fixed = normalized.map { if (it.isISOControl() || it in "<>:\"/\\|?*") '_' else it }
        .joinToString("")
        .trim().trim('.').trimEnd().take(80).dropLastWhile(Char::isHighSurrogate).trimEnd('.', ' ')
    return when {
        fixed.isBlank() -> "Hushtape"
        reservedNames.matches(fixed.substringBefore('.')) -> "_$fixed"
        else -> fixed
    }
}

/** 在同一批次中按大小写不敏感的名称去重，保留展示名称原有的大小写。 */
private fun uniqueName(base: String, occupied: MutableSet<String>): String {
    var candidate = base
    var suffix = 2
    while (!occupied.add(candidate.lowercase(Locale.ROOT))) candidate = "$base (${suffix++})"
    return candidate
}
