package com.example.hushtape.offline

import java.io.File
import java.io.IOException
import java.io.InputStream
import java.util.UUID

/** Publish newly verified files together. The final directory is the only visible install. */
internal class VerifiedModelBundle(private val directory: File, private val files: List<ModelArtifact>) {
    private val stamp get() = File(directory, ".verified")
    private val storage = VerifiedModelFiles(directory)

    private fun inventory(root: File): String? = buildString {
        for (artifact in files) {
            val file = File(root, artifact.name)
            if (!file.isFile || file.length() != artifact.size) return null
            appendLine("${artifact.name}:${file.lastModified()}")
        }
    }

    fun available(): Boolean = try {
        val expected = inventory(directory)
        expected != null && stamp.isFile && stamp.readText() == expected
    } catch (_: IOException) { false }

    fun resolve(checkCancelled: () -> Unit = {}): List<File>? {
        if (!available()) return null
        if (!files.all { storage.isVerified(it, checkCancelled) }) {
            stamp.delete()
            return null
        }
        return files.map(storage::path)
    }

    fun install(open: (ModelArtifact) -> InputStream, checkCancelled: () -> Unit = {}, progress: (Long) -> Unit = {}) {
        if (resolve(checkCancelled) != null) {
            progress(files.sumOf { it.size })
            return
        }
        val parent = checkNotNull(directory.parentFile)
        if (!parent.isDirectory && !parent.mkdirs()) throw IOException("Cannot create model directory")
        // Clean an interrupted staging directory for this bundle. Downloads are serialized by the caller.
        parent.listFiles()?.filter { it.name.startsWith(".${directory.name}.") && it.name.endsWith(".part") }
            ?.forEach { it.deleteRecursively() }
        val stage = File(parent, ".${directory.name}.${UUID.randomUUID()}.part")
        if (!stage.mkdir()) throw IOException("Cannot stage model bundle")
        try {
            var completed = 0L
            val staged = VerifiedModelFiles(stage)
            for (artifact in files) {
                staged.install(artifact, { open(artifact) }, checkCancelled) { progress(completed + it) }
                completed += artifact.size
            }
            checkCancelled()
            File(stage, ".verified").outputStream().use {
                it.write(checkNotNull(inventory(stage)).toByteArray())
                it.fd.sync()
            }
            if (directory.exists() && !directory.deleteRecursively()) throw IOException("Cannot replace invalid model bundle")
            if (!stage.renameTo(directory)) throw IOException("Cannot commit model bundle")
        } finally {
            stage.deleteRecursively()
        }
    }

    fun delete(): Boolean = !directory.exists() || directory.deleteRecursively()
}
