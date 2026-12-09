package com.example.hushtape.offline

import android.content.Context
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import java.io.IOException

internal data class ModelDownloadState(
    val available: Set<AsrModel> = emptySet(),
    val selected: AsrModel = AsrModel.Base,
    val active: AsrModel? = null,
    val bytes: Long = 0,
    val action: String = "下载",
    val messages: Map<AsrModel, String> = emptyMap(),
)

/** Application-owned operation survives leaving settings; only one mutation at a time. */
internal object ModelDownloads {
    val state = MutableStateFlow(ModelDownloadState())
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var operation: Job? = null
    private var models: OfflineModels? = null
    fun initialize(context: Context) {
        if (models != null) return
        models = OfflineModels(context.applicationContext)
        refresh()
    }
    private fun refresh() {
        val models = models ?: return
        state.value = state.value.copy(available = AsrModel.entries.filter(models::available).toSet(), selected = models.selected())
    }
    fun cancel() { operation?.cancel() }
    fun download(model: AsrModel) = run(model, "下载") {
        var last = -1L
        models!!.download(model) { bytes ->
            val percent = bytes * 100 / model.size
            if (percent != last) {
                last = percent
                scope.launch { if (state.value.active == model) state.value = state.value.copy(bytes = bytes) }
            }
        }
    }
    fun select(model: AsrModel) = run(model, "切换模型") { models!!.select(model) }
    fun delete(model: AsrModel) = run(model, "删除模型") { models!!.delete(model) }
    private fun run(model: AsrModel, action: String, block: suspend () -> Unit) {
        if (operation?.isCompleted == false || models == null) return
        state.value = state.value.copy(active = model, action = action, bytes = 0, messages = state.value.messages - model)
        operation = scope.launch {
            try { block() }
            catch (error: CancellationException) {
                state.value = state.value.copy(messages = state.value.messages + (model to "已取消，可重新下载"))
                throw error
            } catch (error: IOException) {
                state.value = state.value.copy(messages = state.value.messages + (model to modelFailureReason(error)))
            } finally {
                refresh()
                state.value = state.value.copy(active = null)
            }
        }
    }
}

internal fun modelFailureReason(error: IOException): String = when (error) {
    is java.net.UnknownHostException -> "无法解析下载地址，请检查网络或 DNS 后重试"
    is java.net.SocketTimeoutException -> "连接或读取超时，请检查网络后重试"
    is javax.net.ssl.SSLException -> "安全连接失败，请检查系统时间或网络后重试"
    else -> when {
        error.message?.contains("verification") == true || error.message?.contains("expected size") == true -> "文件不完整或 SHA-256 校验失败，请重新下载"
        error.message?.contains("ENOSPC") == true || error.message?.contains("No space left", ignoreCase = true) == true -> "存储空间不足，请清理后重试"
        error.message?.contains("not verified") == true -> "模型校验未通过，请删除后重新下载"
        error.message?.contains("Cannot create model directory") == true -> "无法创建模型目录，请检查存储空间"
        error.message?.contains("Cannot commit model") == true -> "模型保存失败，请检查存储状态后重试"
        else -> error.message ?: "下载或文件操作失败，请重试"
    }
}
