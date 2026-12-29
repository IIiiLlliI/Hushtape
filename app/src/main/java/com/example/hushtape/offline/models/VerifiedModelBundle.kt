// 多文件 ONNX 套件的安装事务。所有所需文件都写入并验证后才公布目录，缺少词表和只下载权重都不会成为可用模型。

package com.example.hushtape.offline.models

import java.io.File
import java.io.IOException
import java.io.InputStream
import java.util.UUID

/** 多文件模型的发布边界。只有整套清单与文件验证通过后才允许推理层使用。 */
internal class VerifiedModelBundle(
    private val directory: File,
    private val files: List<ModelArtifact>
) {
    private val stamp get() = File(directory, ".verified")
    private val storage = VerifiedModelFiles(directory)

    // 套件戳记包含所需文件名称与修改时间。列表显示可用时用它快速校对，执行时再校验文件。
    private fun inventory(root: File): String? = buildString {
        for (artifact in files) {
            val file = File(root, artifact.name)
            if (!file.isFile || file.length() != artifact.size) return null
            appendLine("${artifact.name}:${file.lastModified()}")
        }
    }

    // 快速目录状态检查比逐个哈希轻量；真正读取模型时 resolve 再调用文件校验。
    fun available(): Boolean = try {
        val expected = inventory(directory)
        expected != null && stamp.isFile && stamp.readText() == expected
    } catch (_: IOException) {
        false
    }

    /** 解析完整安装目录，缺少任一必需文件时返回不可用状态。 */
    fun resolve(checkCancelled: () -> Unit = {}): List<File>? {
        if (!available()) return null
        if (!files.all { storage.isVerified(it, checkCancelled) }) {
            stamp.delete()
            return null
        }
        return files.map(storage::path)
    }

    /** 在独立暂存目录完成逐文件校验，再发布整套模型。 */
    fun install(
        open: (ModelArtifact) -> InputStream,
        checkCancelled: () -> Unit = {},
        progress: (Long) -> Unit = {}
    ) {
        if (resolve(checkCancelled) != null) {
            progress(files.sumOf { it.size })
            return
        }
        val parent = checkNotNull(directory.parentFile)
        if (!parent.isDirectory && !parent.mkdirs()) throw IOException("Cannot create model directory")
        // 调用方串行执行下载，此处仅清理当前套件中断后遗留的暂存目录。
        parent.listFiles()
            ?.filter { it.name.startsWith(".${directory.name}.") && it.name.endsWith(".part") }
            ?.forEach { it.deleteRecursively() }
        val stage = File(parent, ".${directory.name}.${UUID.randomUUID()}.part")
        if (!stage.mkdir()) throw IOException("Cannot stage model bundle")
        try {
            var completed = 0L
            val staged = VerifiedModelFiles(stage)
            for (artifact in files) {
                // 单文件进度从零开始，加上前面已校验的文件大小，才是整套累计已下载字节数。
                // 文件进度按已完成条目累计，套件提交前不更新默认模型。
                staged.install(
                    artifact,
                    { open(artifact) },
                    checkCancelled
                ) { progress(completed + it) }
                completed += artifact.size
            }
            checkCancelled()
            File(stage, ".verified").outputStream().use {
                it.write(checkNotNull(inventory(stage)).toByteArray())
                it.fd.sync()
            }
            if (directory.exists() && !directory.deleteRecursively()) throw IOException("Cannot replace invalid model bundle")
            // 发布整套目录的最后一步。可见目录不会处于只有模型、缺词表的中间状态。
            if (!stage.renameTo(directory)) throw IOException("Cannot commit model bundle")
        } finally {
            stage.deleteRecursively()
        }
    }

    fun delete(): Boolean = !directory.exists() || directory.deleteRecursively()
}
