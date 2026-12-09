package com.example.hushtape.recording

import android.media.MediaExtractor
import android.media.MediaFormat
import com.example.hushtape.offline.TranscriptTimeline
import com.example.hushtape.offline.cleanTranscriptText
import com.example.hushtape.offline.readTimelineText
import com.example.hushtape.offline.TranscriptDocument
import com.example.hushtape.offline.readTranscriptDocument
import com.example.hushtape.offline.writeTranscriptDocument
import java.io.File
import java.io.FileOutputStream
import java.io.FileNotFoundException
import java.io.IOException
import java.io.RandomAccessFile
import java.util.Properties
import java.util.UUID

/** The committed M4A files are the source of truth; an index can be rebuilt from them. */
internal class RecordingStore(
    private val directory: File,
    private val replaceIndex: (File, File) -> Boolean = File::renameTo,
    private val audioDuration: (File) -> Long? = ::readAacDuration,
) {
    data class Recovery(val recordings: List<SavedRecording>, val notice: RecordingNotice?)

    fun createDraft(sessionId: String): File {
        prepareDirectory()
        val draft = File(directory, "$sessionId$DRAFT_SUFFIX")
        if (!draft.createNewFile()) throw IOException("Recording draft already exists")
        return draft
    }

    fun hasSpace(): Boolean {
        prepareDirectory()
        // Leave enough space for the MP4 index so the recorder can finalize on low storage.
        return directory.usableSpace >= MIN_FREE_BYTES
    }

    // Returns null for a draft that lacks a playable AAC track. A write failure leaves it in place.
    fun publish(draft: File): SavedRecording? {
        val duration = audioDuration(draft) ?: return null
        val saved = File(directory, draft.name.removeSuffix(".part"))
        RandomAccessFile(draft, "rw").use { it.fd.sync() }
        if (saved.exists() || !draft.renameTo(saved)) throw IOException("Cannot commit recording")
        return checkNotNull(readSavedRecording(saved, duration))
    }

    fun recover(): Recovery {
        prepareDirectory()
        val files = directory.listFiles() ?: throw IOException("Cannot read recordings")
        files.filter { it.name.endsWith(DELETED_SUFFIX) }.forEach(::cleanDeletedRecording)
        val saved = files.filter { it.isFile && it.name.endsWith(".m4a") }
            .mapNotNull(::readSavedRecording).toMutableList()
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
        val notice = when {
            storageFailure -> RecordingNotice.STORAGE_FAILURE
            recovered && invalidDrafts.isNotEmpty() -> RecordingNotice.RECOVERED_WITH_LOSS
            invalidDrafts.isNotEmpty() -> RecordingNotice.UNFINALIZED
            recovered -> RecordingNotice.RECOVERED
            else -> readNotice()
        }
        // Keep failed drafts as evidence if we cannot persist the recovery notice.
        if (notice != null && remember(notice)) invalidDrafts.forEach(::discardDraft)
        return Recovery(saved.sortedByDescending(SavedRecording::createdAt), notice)
    }

    fun discardDraft(draft: File) = synchronized(bookmarkFileLock) {
        if (!draft.name.endsWith(DRAFT_SUFFIX) || !draft.delete()) return@synchronized
        val id = draft.name.removeSuffix(".part")
        listOf("$id.properties", "$id.properties.part", "$id.bookmarks", "$id.bookmarks.bak", "$id.bookmarks.new")
            .forEach { File(directory, it).delete() }
    }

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

    fun delete(recording: SavedRecording) = synchronized(bookmarkFileLock) {
        val tombstone = File(directory, "${recording.id}.deleted")
        // Removing the original pathname commits deletion. Recovery retries sidecar cleanup.
        if (!recording.file.renameTo(tombstone)) throw IOException("Cannot delete recording")
        cleanDeletedRecording(tombstone)
    }

    fun publishTranscript(recording: SavedRecording, timeline: TranscriptTimeline, canCommit: () -> Boolean): SavedRecording =
        writeTranscript(recording, TranscriptDocument.fresh(timeline), canCommit)

    fun editTranscript(recording: SavedRecording, revision: Long,
        edit: (TranscriptDocument) -> TranscriptDocument?): SavedRecording {
        if (recording.transcriptRevision != revision) throw IOException("Transcript changed")
        val document = readTranscriptDocument(recording.timelineFile)
        val updated = edit(document) ?: throw IOException("Invalid transcript edit")
        return if (document == updated) recording else writeTranscript(recording, updated) { true }
    }

    private fun writeTranscript(recording: SavedRecording, document: TranscriptDocument, canCommit: () -> Boolean): SavedRecording {
        if (!recording.file.isFile) throw IOException("Recording no longer exists")
        val file = recording.timelineFile
        val pending = File(directory, "${file.name}.part")
        try {
            writeTranscriptDocument(pending, document)
            if (!canCommit()) throw IOException("Transcript publication cancelled")
            if (!replaceIndex(pending, file)) throw IOException("Cannot commit transcript")
            return recording.copy(
                transcriptPreview = readPreview(recording),
                transcriptRevision = maxOf(file.lastModified(), recording.transcriptRevision + 1),
            )
        } finally {
            pending.delete()
        }
    }

    private fun cleanDeletedRecording(tombstone: File) {
        val id = tombstone.name.removeSuffix(".deleted")
        val sidecars = listOf("$id.bookmarks", "$id.bookmarks.bak", "$id.bookmarks.new", "$id.properties", "$id.properties.part", "$id.transcript.txt", "$id.transcript.json", "$id.transcript.json.part")
        val allRemoved = sidecars.map { name ->
            val file = File(directory, name)
            !file.exists() || file.delete()
        }.all { it }
        if (allRemoved) tombstone.delete()
    }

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
        val duration = knownDuration ?: (if (indexMatches) indexedDuration else null) ?: audioDuration(file) ?: return null
        val recording = SavedRecording(file, createdAt(file), duration)
        val title = index.getProperty("title")?.takeIf { it.isNotBlank() && it.length <= MAX_TITLE_LENGTH }
        val withMetadata = recording.copy(title = title ?: recording.title, transcriptPreview = readPreview(recording),
            transcriptRevision = recording.timelineFile.lastModified())
        if (!indexMatches || indexedDuration == null || title == null) indexBestEffort(withMetadata)
        return withMetadata
    }

    private fun readPreview(recording: SavedRecording): String = try {
        if (recording.timelineFile.isFile) readTimelineText(recording.timelineFile, limit = 512).trim()
        else recording.transcriptFile.bufferedReader().use { reader ->
            val buffer = CharArray(512)
            val count = reader.read(buffer)
            if (count > 0) cleanTranscriptText(String(buffer, 0, count)) else ""
        }
    } catch (_: IOException) {
        ""
    } catch (_: IllegalStateException) {
        ""
    }

    private fun indexBestEffort(recording: SavedRecording) {
        try {
            writeIndex(recording)
        } catch (_: IOException) {
            // The audio is already committed and the index can be rebuilt on the next launch.
        }
    }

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

    fun remember(notice: RecordingNotice?): Boolean {
        val file = File(directory, "last-issue")
        if (notice == null) return !file.exists() || file.delete()
        val pending = File(directory, "last-issue.part")
        return try {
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

    private fun createdAt(file: File) = file.name.substringBefore('-').toLongOrNull() ?: file.lastModified()

    companion object {
        private const val DRAFT_SUFFIX = ".m4a.part"
        private const val DELETED_SUFFIX = ".m4a.deleted"
        const val MAX_TITLE_LENGTH = 80
        private const val MIN_FREE_BYTES = 8L * 1024 * 1024

        fun newSessionId() = "${System.currentTimeMillis()}-${UUID.randomUUID()}"
    }
}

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
