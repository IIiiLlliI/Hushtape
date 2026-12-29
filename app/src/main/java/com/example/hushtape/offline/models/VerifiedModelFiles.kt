// 单个模型文件的校验和安装，按块计算 SHA-256 并支持取消；校验通过后才用临时文件替换最终路径。

package com.example.hushtape.offline.models

import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.security.MessageDigest

/** 单个模型文件的校验约定，长度与摘要来自模型目录。 */
internal data class ModelArtifact(val name: String, val size: Long, val sha256: String)

internal class VerifiedModelFiles(
    private val directory: File,
    private val replaceFile: (File, File) -> Boolean = File::renameTo,
) {
    fun path(artifact: ModelArtifact) = File(directory, artifact.name)

    /** 先按文件长度排除截断内容，再核对完整摘要。 */
    fun isVerified(artifact: ModelArtifact, checkCancelled: () -> Unit = {}): Boolean {
        val file = path(artifact)
        // 先快速排除不存在和长度不符的文件；字节数相同仍可能损坏，因此继续按块计算哈希。
        if (!file.isFile || file.length() != artifact.size) return false
        return file.inputStream().buffered().use { input ->
            val digest = MessageDigest.getInstance("SHA-256")
            val buffer = ByteArray(64 * 1024)
            while (true) {
                checkCancelled()
                val size = input.read(buffer)
                if (size < 0) break
                digest.update(buffer, 0, size)
            }
            digest.digest().toHex() == artifact.sha256
        }
    }

    /** 流式写入并同时计算摘要，校验完成前不替换当前可用文件。 */
    fun install(
        artifact: ModelArtifact,
        open: () -> InputStream,
        checkCancelled: () -> Unit = {},
        onProgress: (Long) -> Unit = {}
    ): File {
        checkCancelled()
        if (isVerified(artifact, checkCancelled)) return path(artifact)
        if (!directory.isDirectory && !directory.mkdirs()) throw IOException("Cannot create model directory")
        // 临时文件放在目标目录。下载、超限和哈希失败时由 finally 清理，不会提前替换最终模型路径。
        val pending = File.createTempFile("${artifact.name}.", ".part", directory)
        try {
            val digest = MessageDigest.getInstance("SHA-256")
            var length = 0L
            open().use { input ->
                FileOutputStream(pending).use { output ->
                    val buffer = ByteArray(64 * 1024)
                    while (true) {
                        checkCancelled()
                        // 在读取边界响应取消，临时文件由外层清理。
                        val count = input.read(buffer)
                        if (count < 0) break
                        length += count
                        if (length > artifact.size) throw IOException("Model exceeds expected size")
                        // 哈希仅加入本轮实际读到的字节数。缓冲区反复复用，末尾不满一块时可能残留上一块的数据。
                        digest.update(buffer, 0, count)
                        output.write(buffer, 0, count)
                        onProgress(length)
                    }
                    if (length != artifact.size || digest.digest().toHex() != artifact.sha256) {
                        throw IOException("Model failed size or SHA-256 verification")
                    }
                    output.fd.sync()
                }
            }
            checkCancelled()
            return path(artifact).also {
                if (!replaceFile(
                        pending,
                        it
                    )
                ) throw IOException("Cannot commit model")
            }
        } finally {
            pending.delete()
        }
    }

    private fun ByteArray.toHex() = joinToString("") { "%02x".format(it.toInt() and 255) }
}
