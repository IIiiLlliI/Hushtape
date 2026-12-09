package com.example.hushtape.offline

import android.content.Context
import android.os.Build
import android.system.ErrnoException
import android.system.Os
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

internal data class InstalledAsrModel(val model: AsrModel, val files: List<File>)

internal class OfflineModels(context: Context) {
    private val app = context.applicationContext
    private val prefs = app.getSharedPreferences("offline_models", Context.MODE_PRIVATE)
    private val directory = File(app.noBackupFilesDir, "models")
    private val files = VerifiedModelFiles(directory) { from, to ->
        try {
            Os.rename(from.absolutePath, to.absolutePath)
            true
        } catch (error: ErrnoException) {
            throw IOException("Cannot activate validated model file", error)
        }
    }

    val supported: Boolean get() = "arm64-v8a" in Build.SUPPORTED_ABIS &&
        app.assets.list("offline-models")?.contains(DEFAULT.files.single().artifact.name) == true && OfflineInference.available

    fun selected(): AsrModel = AsrModel.fromId(prefs.getString("selection", null)) ?: DEFAULT

    private fun languageKey(model: AsrModel): String =
        if (model.engine == AsrEngine.Whisper) "language" else "language_${model.id}"

    fun transcriptionOptions(model: AsrModel = selected()) = TranscriptionOptions(
        model.languageOptions.firstOrNull { it.code == prefs.getString(languageKey(model), null) } ?: TranscriptionLanguage.Auto,
        prefs.getBoolean("vad", true),
        prefs.getBoolean("speakers", false),
    )

    fun setTranscriptionOptions(options: TranscriptionOptions, model: AsrModel = selected()) {
        val editor = prefs.edit().putBoolean("vad", options.vad).putBoolean("speakers", options.speakers)
        if (options.language in model.languageOptions && model.languageOptions.size > 1) {
            editor.putString(languageKey(model), options.language.code)
        }
        editor.apply()
    }

    suspend fun voiceActivityModel(): File = withContext(Dispatchers.IO) {
        writes.withLock { bundled(VAD) }
    }

    suspend fun select(model: AsrModel) = withContext(Dispatchers.IO) {
        val caller = coroutineContext
        writes.withLock {
            if (!model.bundled && optionalFiles(model) { caller.ensureActive() } == null)
                throw IOException("Model is not verified")
            if (!prefs.edit().putString("selection", model.id).commit()) throw IOException("Cannot remember model selection")
        }
    }

    suspend fun transcriptionModel(requested: AsrModel? = null): InstalledAsrModel = withContext(Dispatchers.IO) {
        val caller = coroutineContext
        writes.withLock {
            val model = requested ?: selected()
            val resolved = if (model.bundled) listOf(bundled(model.files.single().artifact))
                else optionalFiles(model) { caller.ensureActive() }
                    ?: throw IOException("Selected model is missing or failed verification")
            InstalledAsrModel(model, resolved)
        }
    }

    suspend fun speakerModels(): Pair<File, File> = withContext(Dispatchers.IO) {
        writes.withLock { bundled(SEGMENTATION) to bundled(EMBEDDING) }
    }

    fun available(model: AsrModel): Boolean = when {
        model.bundled -> true
        model.engine != AsrEngine.Whisper -> bundle(model).available()
        else -> files.path(model.files.single().artifact).let { it.isFile && it.length() == model.size }
    }

    suspend fun delete(model: AsrModel) = withContext(Dispatchers.IO) {
        downloads.withLock {
            writes.withLock {
                if (model.bundled) throw IOException("内置 Base 模型不可删除")
                if (TranscriptionQueue.state.value.jobs.any { it.pending }) throw IOException("请等待转写队列结束后删除模型")
                if (selected() == model && !prefs.edit().putString("selection", DEFAULT.id).commit())
                    throw IOException("无法切换回 Base，未删除模型")
                val removed = if (model.engine != AsrEngine.Whisper) bundle(model).delete()
                    else files.path(model.files.single().artifact).let { !it.exists() || it.delete() }
                if (!removed) throw IOException("无法删除模型，请检查存储状态后重试")
            }
        }
    }

    suspend fun download(model: AsrModel, open: (String) -> java.io.InputStream = ::openDownload, progress: (Long) -> Unit) = withContext(Dispatchers.IO) {
        val caller = coroutineContext
        downloads.withLock {
            fun checkCancelled() = caller.ensureActive()
            if (model.bundled) return@withLock
            if (model.engine == AsrEngine.Whisper) {
                val source = model.files.single()
                files.install(source.artifact, { open(source.url) }, ::checkCancelled, progress)
            } else {
                val sources = model.files.associateBy { it.artifact }
                bundle(model).install({ open(sources.getValue(it).url) }, ::checkCancelled, progress)
            }
        }
    }

    private fun optionalFiles(model: AsrModel, checkCancelled: () -> Unit): List<File>? =
        if (model.engine == AsrEngine.Whisper) model.files.single().artifact.let {
            if (files.isVerified(it, checkCancelled)) listOf(files.path(it)) else null
        } else bundle(model).resolve(checkCancelled)

    private fun bundle(model: AsrModel) =
        VerifiedModelBundle(File(directory, model.cacheName), model.files.map { it.artifact })

    private fun openDownload(url: String): java.io.InputStream {
        val connection = (URL(url).openConnection() as HttpURLConnection).apply {
            connectTimeout = 15_000
            readTimeout = 30_000
        }
        try {
            val status = connection.responseCode
            if (status !in 200..299) throw IOException("HTTP $status：模型服务器返回错误")
            return object : java.io.FilterInputStream(connection.inputStream) {
                override fun close() {
                    try { super.close() } finally { connection.disconnect() }
                }
            }
        } catch (error: Exception) {
            connection.disconnect()
            throw error
        }
    }

    private fun bundled(artifact: ModelArtifact): File = files.install(artifact, open = {
        app.assets.open("offline-models/${artifact.name}")
    })

    companion object {
        val DEFAULT = AsrModel.Base
        private val writes = Mutex()
        private val downloads = Mutex()
        private val VAD = ModelArtifact("silero_vad.onnx", 643_854,
            "9e2449e1087496d8d4caba907f23e0bd3f78d91fa552479bb9c23ac09cbb1fd6")
        private val SEGMENTATION = ModelArtifact("segmentation.onnx", 5_992_913,
            "220ad67ca923bef2fa91f2390c786097bf305bceb5e261d4af67b38e938e1079")
        private val EMBEDDING = ModelArtifact("embedding.onnx", 26_530_550,
            "e9848563da86f263117134dfd7ad63c92355b37de492b55e325400c9d9c39012")
    }
}
