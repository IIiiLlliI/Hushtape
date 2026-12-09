package com.example.hushtape.recording

import java.io.File
import java.io.FileNotFoundException
import java.io.FileOutputStream
import java.io.IOException
import java.util.Locale
import java.util.Properties

internal data class RecordingFolder(val id: String, val title: String)

internal data class FolderCatalog(
    val folders: List<RecordingFolder> = emptyList(),
    val assignments: Map<String, String> = emptyMap(),
) {
    fun moveAll(recordingIds: Set<String>, folderId: String?): FolderCatalog? = when {
        folderId == null -> copy(assignments = assignments - recordingIds)
        folders.none { it.id == folderId } -> null
        else -> copy(assignments = assignments + recordingIds.associateWith { folderId })
    }
    fun canAdd(title: String, reservedTitle: String): Boolean = title.isNotBlank() &&
        title.length <= MAX_TITLE_LENGTH && !title.equals(reservedTitle, ignoreCase = true) &&
        folders.none { it.title.equals(title, ignoreCase = true) }

    fun add(folder: RecordingFolder) = copy(folders = (folders + folder).sortedWith(folderOrder))

    fun move(recordingId: String, folderId: String?): FolderCatalog? = when {
        folderId == null -> copy(assignments = assignments - recordingId)
        folders.none { it.id == folderId } -> null
        else -> copy(assignments = assignments + (recordingId to folderId))
    }

    fun removeFolder(folderId: String) = copy(
        folders = folders.filterNot { it.id == folderId },
        assignments = assignments.filterValues { it != folderId },
    )

    companion object {
        const val MAX_TITLE_LENGTH = 40
        val folderOrder = compareBy<RecordingFolder> { it.title.lowercase(Locale.ROOT) }.thenBy { it.id }
    }
}

/** Folder names and assignments share one commit, so a folder deletion cannot split them. */
internal class RecordingFolderStore(
    private val directory: File,
    private val replaceFile: (File, File) -> Boolean = File::renameTo,
) {
    private val file get() = File(directory, "folders.properties")

    fun load(): FolderCatalog {
        val properties = Properties()
        try {
            file.inputStream().use(properties::load)
        } catch (error: FileNotFoundException) {
            if (!file.exists()) return FolderCatalog()
            throw error
        } catch (error: IllegalArgumentException) {
            throw IOException("Invalid folder index", error)
        }
        if (properties.getProperty("version") != "1") throw IOException("Unknown folder index version")
        val keys = properties.stringPropertyNames()
        val folders = keys.filter { it.startsWith(FOLDER_PREFIX) }.map { key ->
            RecordingFolder(key.removePrefix(FOLDER_PREFIX), properties.getProperty(key))
        }.sortedWith(FolderCatalog.folderOrder)
        val ids = folders.mapTo(mutableSetOf(), RecordingFolder::id)
        val assignments = keys.filter { it.startsWith(RECORDING_PREFIX) }.mapNotNull { key ->
            val folderId = properties.getProperty(key)
            if (folderId in ids) key.removePrefix(RECORDING_PREFIX) to folderId else null
        }.toMap()
        return FolderCatalog(folders, assignments)
    }

    fun save(catalog: FolderCatalog) {
        if (!directory.isDirectory && !directory.mkdirs()) throw IOException("Cannot create folder index directory")
        val pending = File(directory, "${file.name}.part")
        val properties = Properties().apply {
            setProperty("version", "1")
            catalog.folders.forEach { setProperty(FOLDER_PREFIX + it.id, it.title) }
            catalog.assignments.forEach { (recording, folder) -> setProperty(RECORDING_PREFIX + recording, folder) }
        }
        try {
            FileOutputStream(pending).use { stream ->
                properties.store(stream, null)
                stream.fd.sync()
            }
            if (!replaceFile(pending, file)) throw IOException("Cannot commit folder index")
        } finally {
            pending.delete()
        }
    }

    private companion object {
        const val FOLDER_PREFIX = "folder."
        const val RECORDING_PREFIX = "recording."
    }
}
