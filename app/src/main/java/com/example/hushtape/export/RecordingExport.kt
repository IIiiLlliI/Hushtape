package com.example.hushtape.export

import com.example.hushtape.offline.Caption
import com.example.hushtape.offline.cleanTranscriptText
import com.example.hushtape.offline.readTranscriptDocument
import com.example.hushtape.recording.SavedRecording
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.io.IOException
import java.text.Normalizer
import java.util.Locale
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

internal enum class ExportFormat(val suffix: String, val mime: String) {
    M4A("m4a", "audio/mp4"), TXT("txt", "text/plain"), SRT("srt", "application/x-subrip"),
}

internal data class ExportSource(
    val title: String,
    val audio: File?,
    val captions: List<Caption> = emptyList(),
    val names: Map<Int, String> = emptyMap(),
    val legacyText: String = "",
)

internal data class ExportMissing(val title: String, val formats: Set<ExportFormat>)
internal data class ExportEntry(val path: String, val format: ExportFormat, val source: ExportSource)
internal data class ExportPlan(val name: String, val mime: String, val zip: Boolean, val entries: List<ExportEntry>,
    val missing: List<ExportMissing>)

internal fun snapshotSource(recording: SavedRecording, formats: Set<ExportFormat>): ExportSource {
    val audio = recording.file.takeIf { ExportFormat.M4A in formats && it.isFile }
    val source = ExportSource(recording.title, audio)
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

internal fun planExport(sources: List<ExportSource>, requested: Set<ExportFormat>, zipName: String): ExportPlan {
    val single = sources.size == 1 && requested.size == 1
    val occupied = mutableSetOf<String>()
    val missing = mutableListOf<ExportMissing>()
    val entries = buildList {
        for (source in sources) {
            val unavailable = mutableSetOf<ExportFormat>()
            val base = uniqueName(safeName(source.title), occupied)
            for (format in ExportFormat.entries.filter { it in requested }) {
                val exists = when (format) {
                    ExportFormat.M4A -> source.audio != null
                    ExportFormat.TXT -> source.captions.isNotEmpty() || source.legacyText.isNotBlank()
                    ExportFormat.SRT -> source.captions.isNotEmpty()
                }
                if (exists) {
                    val fileName = "$base.${format.suffix}"
                    add(ExportEntry(if (single) fileName else "$base/$fileName", format, source))
                } else unavailable += format
            }
            if (unavailable.isNotEmpty()) missing += ExportMissing(base, unavailable)
        }
    }
    if (!single) return ExportPlan("${safeName(zipName)}.zip", "application/zip", true, entries, missing)
    val format = requested.single()
    return ExportPlan("${safeName(sources.single().title)}.${format.suffix}", format.mime, false, entries, missing)
}

internal fun writeExport(plan: ExportPlan, destination: File, speakerLabel: (Int) -> String, checkCancelled: () -> Unit) {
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
    } else destination.outputStream().buffered().use { writeEntry(plan.entries.single(), it, speakerLabel, checkCancelled) }
}

private fun writeEntry(entry: ExportEntry, output: OutputStream, speakerLabel: (Int) -> String, checkCancelled: () -> Unit) {
    val source = entry.source
    when (entry.format) {
        ExportFormat.M4A -> (source.audio ?: throw IOException("Recording unavailable")).inputStream().use {
            copyExport(it, output, checkCancelled)
        }
        ExportFormat.TXT, ExportFormat.SRT -> {
            val text = output.writer(Charsets.UTF_8)
            if (entry.format == ExportFormat.TXT && source.captions.isEmpty()) text.write(source.legacyText)
            for ((index, caption) in source.captions.withIndex()) {
                checkCancelled()
                val name = caption.speaker?.let { source.names[it] ?: speakerLabel(it) }
                    ?.lineSequence()?.filter(String::isNotBlank)?.joinToString(" ")
                if (entry.format == ExportFormat.SRT) {
                    text.write("${index + 1}\n${srtTime(caption.startMillis)} --> ${srtTime(caption.endMillis)}\n")
                }
                if (name != null) text.write("$name：")
                text.write(caption.text.lineSequence().filter(String::isNotBlank).joinToString("\n"))
                text.write(if (entry.format == ExportFormat.SRT) "\n\n" else "\n")
            }
            // The enclosing stream owns the file or ZIP entry.
            text.flush()
        }
    }
}

internal fun copyExport(input: InputStream, output: OutputStream, checkCancelled: () -> Unit) {
    val buffer = ByteArray(64 * 1024)
    while (true) {
        checkCancelled()
        val count = input.read(buffer)
        if (count < 0) return
        output.write(buffer, 0, count)
    }
}

private fun srtTime(millis: Long): String = String.format(Locale.ROOT, "%02d:%02d:%02d,%03d",
    millis / 3_600_000, millis / 60_000 % 60, millis / 1_000 % 60, millis % 1_000)

private val reservedNames = Regex("(?i)^(CON|PRN|AUX|NUL|COM[1-9]|LPT[1-9])$")

private fun safeName(title: String): String {
    val normalized = Normalizer.normalize(title, Normalizer.Form.NFC)
    val fixed = normalized.map { if (it.isISOControl() || it in "<>:\"/\\|?*") '_' else it }.joinToString("")
        .trim().trim('.').trimEnd().take(80).dropLastWhile(Char::isHighSurrogate).trimEnd('.', ' ')
    return when {
        fixed.isBlank() -> "Hushtape"
        reservedNames.matches(fixed.substringBefore('.')) -> "_$fixed"
        else -> fixed
    }
}

private fun uniqueName(base: String, occupied: MutableSet<String>): String {
    var candidate = base
    var suffix = 2
    while (!occupied.add(candidate.lowercase(Locale.ROOT))) candidate = "$base (${suffix++})"
    return candidate
}
