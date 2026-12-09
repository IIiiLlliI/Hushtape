package com.example.hushtape.offline

import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.security.MessageDigest

internal data class ModelArtifact(val name: String, val size: Long, val sha256: String)

internal class VerifiedModelFiles(
    private val directory: File,
    private val replaceFile: (File, File) -> Boolean = File::renameTo,
) {
    fun path(artifact: ModelArtifact) = File(directory, artifact.name)

    fun isVerified(artifact: ModelArtifact, checkCancelled: () -> Unit = {}): Boolean {
        val file = path(artifact)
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

    fun install(artifact: ModelArtifact, open: () -> InputStream, checkCancelled: () -> Unit = {}, onProgress: (Long) -> Unit = {}): File {
        checkCancelled()
        if (isVerified(artifact, checkCancelled)) return path(artifact)
        if (!directory.isDirectory && !directory.mkdirs()) throw IOException("Cannot create model directory")
        val pending = File.createTempFile("${artifact.name}.", ".part", directory)
        try {
            val digest = MessageDigest.getInstance("SHA-256")
            var length = 0L
            open().use { input ->
                FileOutputStream(pending).use { output ->
                    val buffer = ByteArray(64 * 1024)
                    while (true) {
                        checkCancelled()
                        val count = input.read(buffer)
                        if (count < 0) break
                        length += count
                        if (length > artifact.size) throw IOException("Model exceeds expected size")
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
            return path(artifact).also { if (!replaceFile(pending, it)) throw IOException("Cannot commit model") }
        } finally {
            pending.delete()
        }
    }

    private fun ByteArray.toHex() = joinToString("") { "%02x".format(it.toInt() and 255) }
}
