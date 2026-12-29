package com.example.hushtape.recording.storage

import android.util.AtomicFile
import java.io.*

// 删除录音、舍弃草稿和提交标记必须互斥，以免删除后又生成孤立的标记文件。
internal val bookmarkFileLock = Any()
private const val MaxBookmarks = 10_000

/** 标记标识用于编辑与删除，时间位置用于排序和回放定位，名称允许独立修改。 */
internal data class RecordingBookmark(val id: String, val time: Long, val title: String)

internal fun writeBookmarks(output: OutputStream, values: List<RecordingBookmark>) {
    if (values.size > MaxBookmarks) throw IOException("Too many bookmarks")
    val data = DataOutputStream(output)
    data.writeInt(1)
    data.writeInt(values.size)
    for (value in values) {
        require(value.time >= 0 && value.title.length <= 100)
        data.writeUTF(value.id)
        data.writeLong(value.time)
        data.writeUTF(value.title)
    }
    data.flush()
}

/** 恢复标记集合，解析失败与合法的空列表分开处理，防止损坏文件被空结果覆盖。 */
internal fun readBookmarks(input: InputStream): List<RecordingBookmark> {
    val data = DataInputStream(input)
    if (data.readInt() != 1) throw IOException("Invalid bookmark version")
    val count = data.readInt()
    if (count !in 0..MaxBookmarks) throw IOException("Invalid bookmark count")
    return List(count) {
        RecordingBookmark(data.readUTF(), data.readLong(), data.readUTF()).also {
            if (it.time < 0 || it.title.length > 100) throw IOException("Invalid bookmark")
        }
    }.sortedBy { it.time }
}

internal class BookmarkStore(private val directory: File, private val id: String) {
    private val file = AtomicFile(File(directory, "$id.bookmarks"))

    fun load(): List<RecordingBookmark> = synchronized(bookmarkFileLock) {
        try {
            file.openRead().use(::readBookmarks)
        } catch (_: FileNotFoundException) {
            emptyList()
        }
    }

    fun save(values: List<RecordingBookmark>) = synchronized(bookmarkFileLock) {
        if (!File(directory, id).isFile && !File(directory, "$id.part").isFile) {
            throw IOException("Recording no longer exists")
        }
        val stream = file.startWrite()
        try {
            writeBookmarks(stream, values)
            file.finishWrite(stream)
        } catch (failure: Exception) {
            file.failWrite(stream)
            throw failure
        }
    }
}
