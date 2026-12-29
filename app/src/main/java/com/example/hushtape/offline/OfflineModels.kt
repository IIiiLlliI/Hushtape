// 模型持久化入口。统一内置权重解包、下载模型安装、按引擎保存语言偏好及选中模型解析。
// 所有音频推理需通过已验证文件解析；界面看到的可用状态不能替代执行时的文件校验。

package com.example.hushtape.offline

import android.content.Context
import android.os.Build
import android.system.ErrnoException
import android.system.Os
import com.example.hushtape.offline.models.AsrEngine
import com.example.hushtape.offline.models.AsrModel
import com.example.hushtape.offline.models.ModelArtifact
import com.example.hushtape.offline.models.TranscriptionLanguage
import com.example.hushtape.offline.models.TranscriptionOptions
import com.example.hushtape.offline.models.VerifiedModelBundle
import com.example.hushtape.offline.models.VerifiedModelFiles
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

internal data class InstalledAsrModel(val model: AsrModel, val files: List<File>)

/** 模型文件与偏好的访问入口，统一解析随包资源和用户下载的模型。 */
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

    // 离线能力同时依赖 ARM64、随包 Base 权重和 JNI 库可加载。可下载的目录信息本身不代表这套安装包具备推理能力。
    val supported: Boolean by lazy {
        "arm64-v8a" in Build.SUPPORTED_ABIS &&
                app.assets.list("offline-models")
                    ?.contains(DEFAULT.files.single().artifact.name) == true && OfflineInference.available
    }

    fun selected(): AsrModel = AsrModel.fromId(prefs.getString("selection", null)) ?: DEFAULT

    // 旧版 Whisper 继续沿用已有键；新引擎的语言偏好单独保存。
    private fun languageKey(model: AsrModel): String =
        if (model.engine == AsrEngine.Whisper) "language" else "language_${model.id}"

    /** 按模型读取识别选项，供设置页和新任务生成配置快照。 */
    fun transcriptionOptions(model: AsrModel = selected()) = TranscriptionOptions(
        model.languageOptions.firstOrNull { it.code == prefs.getString(languageKey(model), null) }
            ?: TranscriptionLanguage.Auto,
        prefs.getBoolean("vad", true),
        prefs.getBoolean("speakers", false),
    )

    // VAD 和说话人识别是每个任务共用的偏好，识别语言按模型保存。仅自动识别的引擎不写覆盖值。
    fun setTranscriptionOptions(options: TranscriptionOptions, model: AsrModel = selected()) {
        val editor =
            prefs.edit().putBoolean("vad", options.vad).putBoolean("speakers", options.speakers)
        if (options.language in model.languageOptions && model.languageOptions.size > 1) {
            editor.putString(languageKey(model), options.language.code)
        }
        editor.apply()
    }

    suspend fun voiceActivityModel(): File = withContext(Dispatchers.IO) {
        writes.withLock { bundled(VAD) }
    }

    /**
     * 切换默认模型前验证文件可用性，已固定版本的任务仍按自身配置恢复。
     * 选择权重前实际解析并校验文件，成功写入偏好后才对新任务生效。这样重启也能恢复真实选中状态。
     */
    suspend fun select(model: AsrModel) = withContext(Dispatchers.IO) {
        val caller = coroutineContext
        writes.withLock {
            if (!model.bundled && optionalFiles(model) { caller.ensureActive() } == null)
                throw IOException("Model is not verified")
            if (!prefs.edit().putString("selection", model.id)
                    .commit()
            ) throw IOException("Cannot remember model selection")
        }
    }

    /**
     * 解析推理所需的实际文件，屏蔽内置资源和下载目录的差异。
     * 传入 requested 时使用调用方锁定的模型，避免续跑过程中读取到用户刚换的新模型。未校验或缺文件会显式报错。
     */
    suspend fun transcriptionModel(requested: AsrModel? = null): InstalledAsrModel =
        withContext(Dispatchers.IO) {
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

    // 列表经常查询此状态，因此使用轻量的大小或套件戳记检查。正式选择和执行会另行校验哈希。
    fun available(model: AsrModel): Boolean = when {
        model.bundled -> true
        model.engine != AsrEngine.Whisper -> bundle(model).available()
        else -> files.path(model.files.single().artifact)
            .let { it.isFile && it.length() == model.size }
    }

    /** 移除可选模型并维护默认选择，内置资源不参与下载目录清理。 */
    suspend fun delete(model: AsrModel) = withContext(Dispatchers.IO) {
        downloads.withLock {
            writes.withLock {
                if (model.bundled) throw IOException("内置 Base 模型不可删除")
                if (TranscriptionQueue.state.value.jobs.any { it.pending }) throw IOException("请等待转写队列结束后删除模型")
                // 先持久化回退到 Base 再删除文件。若回退失败便停止删除，防止偏好指向已被删掉的权重。
                if (selected() == model && !prefs.edit().putString("selection", DEFAULT.id)
                        .commit()
                )
                    throw IOException("无法切换回 Base，未删除模型")
                val removed = if (model.engine != AsrEngine.Whisper) bundle(model).delete()
                else files.path(model.files.single().artifact).let { !it.exists() || it.delete() }
                if (!removed) throw IOException("无法删除模型，请检查存储状态后重试")
            }
        }
    }

    /** 将网络输入流交给文件校验层，按调用协程状态响应取消。 */
    suspend fun download(
        model: AsrModel,
        open: (String) -> java.io.InputStream = ::openDownload,
        progress: (Long) -> Unit
    ) = withContext(Dispatchers.IO) {
        val caller = coroutineContext
        downloads.withLock {
            if (model.bundled) return@withLock
            // Whisper 沿用旧版本的单文件路径。ONNX 模型走套件安装，把权重和配套文件作为一组公布。
            if (model.engine == AsrEngine.Whisper) {
                val source = model.files.single()
                files.install(source.artifact, { open(source.url) }, caller::ensureActive, progress)
            } else {
                val sources = model.files.associateBy { it.artifact }
                bundle(model).install(
                    { open(sources.getValue(it).url) },
                    caller::ensureActive,
                    progress
                )
            }
        }
    }

    private fun optionalFiles(model: AsrModel, checkCancelled: () -> Unit): List<File>? =
        if (model.engine == AsrEngine.Whisper) model.files.single().artifact.let {
            if (files.isVerified(it, checkCancelled)) listOf(files.path(it)) else null
        } else bundle(model).resolve(checkCancelled)

    private fun bundle(model: AsrModel) =
        VerifiedModelBundle(File(directory, model.cacheName), model.files.map { it.artifact })

    /** 下载流持有网络连接，关闭流时同时释放连接。 */
    private fun openDownload(url: String): java.io.InputStream {
        val connection = (URL(url).openConnection() as HttpURLConnection).apply {
            connectTimeout = 15_000
            readTimeout = 30_000
        }
        try {
            val status = connection.responseCode
            if (status !in 200..299) throw IOException("HTTP $status：模型服务器返回错误")
            // 响应流由安装代码的 use 持有；关闭包装后的流同时断开 HTTP 连接。失败分支也负责断开。
            return object : java.io.FilterInputStream(connection.inputStream) {
                override fun close() {
                    try {
                        super.close()
                    } finally {
                        connection.disconnect()
                    }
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
        // 不同页面可各自创建 OfflineModels，写入和下载互斥锁必须跨实例共享。
        private val writes = Mutex()
        private val downloads = Mutex()
        // 语音活动检测、说话人分段和声纹提取分别使用独立资源，与用户选择的文字识别模型分开解析。
        private val VAD = ModelArtifact(
            "silero_vad.onnx", 643_854,
            "9e2449e1087496d8d4caba907f23e0bd3f78d91fa552479bb9c23ac09cbb1fd6"
        )
        private val SEGMENTATION = ModelArtifact(
            "segmentation.onnx", 5_992_913,
            "220ad67ca923bef2fa91f2390c786097bf305bceb5e261d4af67b38e938e1079"
        )
        private val EMBEDDING = ModelArtifact(
            "embedding.onnx", 26_530_550,
            "e9848563da86f263117134dfd7ad63c92355b37de492b55e325400c9d9c39012"
        )
    }
}
