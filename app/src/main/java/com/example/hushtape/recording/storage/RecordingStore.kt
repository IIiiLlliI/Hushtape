// 录音及其附属文件的持久化边界。以可播放的 M4A 文件作为录音存在的依据，标题等索引和字幕存放在旁路文件中。
// 发布、删除和恢复均围绕文件名切换设计，使重启时能识别已提交的数据和待清理的文件。

package com.example.hushtape.recording.storage

import android.media.MediaExtractor
import android.media.MediaFormat
import com.example.hushtape.offline.pipeline.TranscriptDocument
import com.example.hushtape.offline.pipeline.TranscriptTimeline
import com.example.hushtape.offline.pipeline.cleanTranscriptText
import com.example.hushtape.offline.pipeline.writeTranscriptDocument
import java.io.File
import java.io.FileNotFoundException
import java.io.FileOutputStream
import java.io.IOException
import java.io.RandomAccessFile
import java.util.Properties
import java.util.UUID

/**
 * 录音目录的读写边界。音频是恢复依据，索引、书签与转写文件按录音标识关联。
 *
 * RecordingService 负责草稿生命周期，RecordingRuntime 串行调用重命名、删除和字幕提交。
 * 恢复扫描以正式音频为准，临时文件和删除标记分别对应未完成的发布与清理操作。
 */
internal class RecordingStore(
    private val directory: File,
    private val replaceIndex: (File, File) -> Boolean = File::renameTo,
    private val audioDuration: (File) -> Long? = ::readAacDuration,
) {
    data class Recovery(val recordings: List<SavedRecording>, val notice: RecordingNotice?)

    // region 草稿与启动恢复

    /** 独占创建草稿，避免同名任务复用尚未完成的文件。 */
    fun createDraft(sessionId: String): File {
        prepareDirectory()
        val draft = File(directory, "$sessionId$DRAFT_SUFFIX")
        if (!draft.createNewFile()) throw IOException("Recording draft already exists")
        return draft
    }

    fun hasSpace(): Boolean {
        prepareDirectory()
        // 为 MP4 索引预留空间，保证低存储条件下仍有机会完成封装。
        return directory.usableSpace >= MIN_FREE_BYTES
    }

    /**
     * 校验媒体时长并发布草稿，返回值供运行时追加到历史列表。
     * 草稿无可播放 AAC 轨道时返回 null，写入失败时保留草稿。
     */
    fun publish(draft: File): SavedRecording? {
        // 用可读取的 AAC 音轨作为提交条件。录音时钟是 UI 估计，真正时长来自已经写出的容器。
        val duration = audioDuration(draft) ?: return null
        val saved = File(directory, draft.name.removeSuffix(".part"))
        // 同步内容后才切换文件名，之后恢复按正式 M4A 扫描；元数据不决定音频是否已经提交。
        RandomAccessFile(draft, "rw").use { it.fd.sync() }
        if (saved.exists() || !draft.renameTo(saved)) throw IOException("Cannot commit recording")
        return checkNotNull(readSavedRecording(saved, duration))
    }

    /** 重建录音列表并处理上次中断的草稿与删除操作。 */
    fun recover(): Recovery {
        prepareDirectory()
        val files = directory.listFiles() ?: throw IOException("Cannot read recordings")
        files.filter { it.name.endsWith(DELETED_SUFFIX) }.forEach(::cleanDeletedRecording)
        val saved = files.filter { it.isFile && it.name.endsWith(".m4a") }
            .mapNotNull(::readSavedRecording).toMutableList()
        // 恢复区分三种状态：已提交文件、还能解析 AAC 的草稿、以及无法完成的草稿。
        val invalidDrafts = mutableListOf<File>()
        var recovered = false
        var storageFailure = false
        for (file in files.filter { it.isFile && it.name.endsWith(DRAFT_SUFFIX) }) {
            try {
                val recording = publish(file)
                if (recording == null) {
                    invalidDrafts += file
                } else {
                    saved += recording
                    recovered = true
                }
            } catch (_: IOException) {
                storageFailure = true
            }
        }
        // 合并本次恢复结果与持久化提示，供首页显示恢复状态。
        val notice = when {
            storageFailure -> RecordingNotice.STORAGE_FAILURE
            recovered && invalidDrafts.isNotEmpty() -> RecordingNotice.RECOVERED_WITH_LOSS
            invalidDrafts.isNotEmpty() -> RecordingNotice.UNFINALIZED
            recovered -> RecordingNotice.RECOVERED
            else -> readNotice()
        }
        // 确认用户下次可读到恢复结果后才清理无效草稿。若连状态提示都保存失败，保留草稿供稍后重新扫描。
        if (notice != null && remember(notice)) invalidDrafts.forEach(::discardDraft)
        return Recovery(saved.sortedByDescending(SavedRecording::createdAt), notice)
    }

    // endregion

    // region 录音与字幕变更

    fun discardDraft(draft: File) = synchronized(bookmarkFileLock) {
        if (!draft.name.endsWith(DRAFT_SUFFIX) || !draft.delete()) return@synchronized
        val id = draft.name.removeSuffix(".part")
        metadataFiles(id).forEach { File(directory, it).delete() }
    }

    private fun metadataFiles(id: String) = listOf(
        "$id.properties", "$id.properties.part", "$id.bookmarks", "$id.bookmarks.bak", "$id.bookmarks.new"
    )

    // 草稿还未完成时先按最终音频 ID 写标题索引，保存后可直接用相同 ID 查到它。
    fun renameDraft(sessionId: String, title: String) {
        val draft = File(directory, "$sessionId$DRAFT_SUFFIX")
        if (!draft.isFile) throw IOException("Recording draft is no longer available")
        rename(SavedRecording(File(directory, "$sessionId.m4a"), createdAt(draft), 0), title)
    }

    fun rename(recording: SavedRecording, title: String): SavedRecording {
        if (title.isBlank() || title.length > MAX_TITLE_LENGTH) throw IOException("Invalid title")
        val updated = recording.copy(title = title)
        writeIndex(updated)
        return updated
    }

    /** 删除先将音频移出正常扫描范围，再清理关联文件。 */
    fun delete(recording: SavedRecording) = synchronized(bookmarkFileLock) {
        // 先把音频改成删除标记，历史扫描就不会把它视作正式录音。该标记也让后续启动知道仍需清理哪些附属文件。
        val tombstone = File(directory, "${recording.id}.deleted")
        // 原路径移除即视为删除提交，关联文件可在恢复时继续清理。
        if (!recording.file.renameTo(tombstone)) throw IOException("Cannot delete recording")
        cleanDeletedRecording(tombstone)
    }

    fun publishTranscript(
        recording: SavedRecording,
        timeline: TranscriptTimeline,
        canCommit: () -> Boolean
    ): SavedRecording {
        val document = TranscriptDocument.fresh(timeline)
        if (!recording.file.isFile) throw IOException("Recording no longer exists")
        val file = recording.timelineFile
        val pending = File(directory, "${file.name}.part")
        try {
            writeTranscriptDocument(pending, document)
            // 写临时文件可能花时间；在最后一次原子替换之前再次检查任务是否仍可提交。
            if (!canCommit()) throw IOException("Transcript publication cancelled")
            if (!replaceIndex(pending, file)) throw IOException("Cannot commit transcript")
            // 字幕文件已替换后才刷新摘要与版本。用旧版本加一兜底，在文件时间戳精度不足时也能触发 UI 重读。
            return recording.copy(
                hasLegacyText = false,
                transcriptRevision = maxOf(file.lastModified(), recording.transcriptRevision + 1),
            )
        } finally {
            pending.delete()
        }
    }

    // endregion

    // region 关联文件与索引

    /** 删除标记保留至关联文件清理完成，以便下次启动重试。 */
    private fun cleanDeletedRecording(tombstone: File) {
        val id = tombstone.name.removeSuffix(".deleted")
        val sidecars = metadataFiles(id) + listOf(
            "$id.transcript.txt",
            "$id.transcript.json",
            "$id.transcript.json.part"
        )
        // 逐个尝试，单个文件失败不应阻止其余清理。
        var allRemoved = true
        for (name in sidecars) {
            val file = File(directory, name)
            if (file.exists() && !file.delete()) allRemoved = false
        }
        // 附属文件完全清理才移除删除标记；有一项失败就让下次 recover 重试。
        if (allRemoved) tombstone.delete()
    }

    /** 读取单条录音。索引失效时回退到媒体信息，并尝试重建索引。 */
    private fun readSavedRecording(file: File, knownDuration: Long? = null): SavedRecording? {
        val index = Properties()
        try {
            File(directory, "${file.name}.properties").inputStream().use(index::load)
        } catch (_: IOException) {
            index.clear()
        } catch (_: IllegalArgumentException) {
            index.clear()
        }
        val indexMatches = index.getProperty("file") == file.name &&
                index.getProperty("size")?.toLongOrNull() == file.length() &&
                index.getProperty("modified")?.toLongOrNull() == file.lastModified()
        val indexedDuration = index.getProperty("durationMillis")?.toLongOrNull()?.takeIf { it > 0 }
        val duration =
            knownDuration ?: (if (indexMatches) indexedDuration else null) ?: audioDuration(file)
            ?: return null
        val recording = SavedRecording(file, createdAt(file), duration)
        val title =
            index.getProperty("title")?.takeIf { it.isNotBlank() && it.length <= MAX_TITLE_LENGTH }
        val timeline = recording.timelineFile
        val revision = if (timeline.isFile) timeline.lastModified().coerceAtLeast(1L) else 0L
        val withMetadata = recording.copy(
            title = title ?: recording.title,
            transcriptRevision = revision,
            hasLegacyText = revision == 0L && hasLegacyText(recording.transcriptFile)
        )
        if (!indexMatches || indexedDuration == null || title == null) indexBestEffort(withMetadata)
        return withMetadata
    }

    // 旧版纯文本没有版本字段，沿用前 512 个字符的清理规则，避免将静音标记计作正文。
    private fun hasLegacyText(file: File): Boolean {
        if (!file.isFile) return false
        return try {
            file.bufferedReader().use { reader ->
                val buffer = CharArray(512)
                val count = reader.read(buffer)
                count > 0 && cleanTranscriptText(String(buffer, 0, count)).isNotBlank()
            }
        } catch (_: IOException) {
            false
        }
    }

    // 索引丰富历史标题和时间，但正式音频才是保存依据。索引写失败时仍可从音轨恢复录音。
    private fun indexBestEffort(recording: SavedRecording) {
        try {
            writeIndex(recording)
        } catch (_: IOException) {
            // 音频已提交，索引可在下次启动时重建。
        }
    }

    /** 将录音元数据写入同目录临时文件，完成后替换旧索引。 */
    private fun writeIndex(recording: SavedRecording) {
        val index = File(directory, "${recording.id}.properties")
        val pending = File(directory, "${index.name}.part")
        val properties = Properties().apply {
            setProperty("file", recording.id)
            setProperty("size", recording.file.length().toString())
            setProperty("modified", recording.file.lastModified().toString())
            setProperty("durationMillis", recording.durationMillis.toString())
            setProperty("title", recording.title)
        }
        try {
            FileOutputStream(pending).use { stream ->
                properties.store(stream, null)
                stream.fd.sync()
            }
            if (!replaceIndex(pending, index)) throw IOException("Cannot commit recording index")
        } finally {
            pending.delete()
        }
    }

    // endregion

    // region 恢复提示与目录管理

    fun remember(notice: RecordingNotice?): Boolean {
        val file = File(directory, "last-issue")
        // 清除提示时删除持久化记录，文件已不存在也视为清除成功。
        if (notice == null) return !file.exists() || file.delete()
        val pending = File(directory, "last-issue.part")
        return try {
            // 先同步临时文件再替换旧提示。异常路径只清理临时文件，保留原始恢复依据。
            FileOutputStream(pending).use { stream ->
                stream.write(notice.name.toByteArray(Charsets.UTF_8))
                stream.fd.sync()
            }
            pending.renameTo(file)
        } catch (_: IOException) {
            false
        } finally {
            pending.delete()
        }
    }

    /** 缺少提示文件表示没有待展示事件，其他读取错误需要向页面报告存储异常。 */
    private fun readNotice(): RecordingNotice? {
        val file = File(directory, "last-issue")
        return try {
            val name = file.readText()
            RecordingNotice.entries.firstOrNull { it.name == name }
        } catch (_: FileNotFoundException) {
            null
        } catch (_: IOException) {
            RecordingNotice.STORAGE_FAILURE
        }
    }

    private fun prepareDirectory() {
        if (!directory.isDirectory && !directory.mkdirs()) throw IOException("Cannot create recordings directory")
    }

    /** 优先使用录音标识中的创建时间，兼容无法解析时间前缀的旧文件。 */
    private fun createdAt(file: File) =
        file.name.substringBefore('-').toLongOrNull() ?: file.lastModified()

    companion object {
        private const val DRAFT_SUFFIX = ".m4a.part"
        private const val DELETED_SUFFIX = ".m4a.deleted"
        const val MAX_TITLE_LENGTH = 80
        private const val MIN_FREE_BYTES = 8L * 1024 * 1024

        /** 时间前缀供历史排序，随机后缀避免同一毫秒内生成相同的草稿路径。 */
        fun newSessionId() = "${System.currentTimeMillis()}-${UUID.randomUUID()}"
    }

    // endregion
}

/** 从音频轨道提取有效时长，结果单位为毫秒。 */
private fun readAacDuration(file: File): Long? {
    val extractor = MediaExtractor()
    return try {
        extractor.setDataSource(file.absolutePath)
        for (track in 0 until extractor.trackCount) {
            val format = extractor.getTrackFormat(track)
            if (format.getString(MediaFormat.KEY_MIME) != MediaFormat.MIMETYPE_AUDIO_AAC) continue
            if (!format.containsKey(MediaFormat.KEY_DURATION)) continue
            val durationMillis = format.getLong(MediaFormat.KEY_DURATION) / 1_000
            extractor.selectTrack(track)
            if (durationMillis > 0 && extractor.sampleTrackIndex == track) return durationMillis
            extractor.unselectTrack(track)
        }
        null
    } catch (_: IOException) {
        null
    } catch (_: RuntimeException) {
        null
    } finally {
        extractor.release()
    }
}
