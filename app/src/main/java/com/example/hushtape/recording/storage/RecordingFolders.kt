// 分类目录及其文件存储。assignment 把录音 ID 映射到单个分类 ID，缺少映射的录音属于「未分类」。
// 分类删除只移除目录项和关联，录音音频继续由 RecordingStore 管理。

package com.example.hushtape.recording.storage

import java.io.File
import java.io.FileNotFoundException
import java.io.FileOutputStream
import java.io.IOException
import java.util.Locale
import java.util.Properties

internal data class RecordingFolder(val id: String, val title: String)

/** 分类目录快照。分类定义与录音归属分开保存，未分类录音无需独立目录。 */
internal data class FolderCatalog(
    val folders: List<RecordingFolder> = emptyList(),
    val assignments: Map<String, String> = emptyMap(),
) {
    /**
     * 批量移动生成同一份新目录，避免逐项保存造成部分成功。
     * null 表示移除分类映射。分类 ID 已不存在时返回失败，不能为已删分类写入悬空引用。
     */
    fun moveAll(recordingIds: Set<String>, folderId: String?): FolderCatalog? = when {
        folderId == null -> copy(assignments = assignments - recordingIds)
        folders.none { it.id == folderId } -> null
        else -> copy(assignments = assignments + recordingIds.associateWith { folderId })
    }

    fun canAdd(title: String, reservedTitle: String): Boolean = title.isNotBlank() &&
            title.length <= MAX_TITLE_LENGTH && !title.equals(reservedTitle, ignoreCase = true) &&
            folders.none { it.title.equals(title, ignoreCase = true) }

    fun add(folder: RecordingFolder) = copy(folders = (folders + folder).sortedWith(folderOrder))

    /** 删除分类时一并清除归属关系，保留录音文件。 */
    fun removeFolder(folderId: String) = copy(
        folders = folders.filterNot { it.id == folderId },
        assignments = assignments.filterValues { it != folderId },
    )

    companion object {
        const val MAX_TITLE_LENGTH = 40
        val folderOrder =
            compareBy<RecordingFolder> { it.title.lowercase(Locale.ROOT) }.thenBy { it.id }
    }
}

/** 分类目录的持久化边界，加载时按有效录音集合过滤失效引用。分类名称和录音归属在同一提交中更新。 */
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
        // 将分类定义和录音映射一起读入；若映射指向不存在的目录，加载时忽略它，该录音自然回到未分类。
        val assignments = keys.filter { it.startsWith(RECORDING_PREFIX) }.mapNotNull { key ->
            val folderId = properties.getProperty(key)
            if (folderId in ids) key.removePrefix(RECORDING_PREFIX) to folderId else null
        }.toMap()
        return FolderCatalog(folders, assignments)
    }

    /** 将分类及归属写入同一临时文件，替换成功后才视为提交。 */
    fun save(catalog: FolderCatalog) {
        if (!directory.isDirectory && !directory.mkdirs()) throw IOException("Cannot create folder index directory")
        val pending = File(directory, "${file.name}.part")
        // 分类名和全部归属写到同一个索引，再整体替换。删除分类后半途退出也不会只提交其中一部分。
        val properties = Properties().apply {
            setProperty("version", "1")
            catalog.folders.forEach { setProperty(FOLDER_PREFIX + it.id, it.title) }
            catalog.assignments.forEach { (recording, folder) ->
                setProperty(
                    RECORDING_PREFIX + recording,
                    folder
                )
            }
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
