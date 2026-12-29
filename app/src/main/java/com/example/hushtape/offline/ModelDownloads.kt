// 模型管理的 Compose 状态桥。把下载进度、当前动作、已安装集合和具体错误汇总为可观察状态，实际文件操作交给 OfflineModels。

package com.example.hushtape.offline

import android.content.Context
import com.example.hushtape.offline.models.AsrModel
import java.io.IOException
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow

/** 供目录和设置页观察的模型快照，活动操作与已安装集合分别维护。 */
internal data class ModelDownloadState(
    val available: Set<AsrModel> = emptySet(),
    val selected: AsrModel = AsrModel.Base,
    val active: AsrModel? = null,
    val bytes: Long = 0,
    val action: String = "下载",
    val messages: Map<AsrModel, String> = emptyMap(),
)

/** 统一协调模型操作，文件校验和偏好更新委托 OfflineModels。操作由应用持有，退出设置页不会中断，同一时间仅允许一项变更。 */
internal object ModelDownloads {
    val state = MutableStateFlow(ModelDownloadState())
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var operation: Job? = null
    private var models: OfflineModels? = null
    fun initialize(context: Context) {
        if (models == null) models = OfflineModels(context).also(::refresh)
    }

    private fun refresh(models: OfflineModels) {
        state.value = state.value.copy(
            available = AsrModel.entries.filter(models::available).toSet(),
            selected = models.selected()
        )
    }

    fun cancel() {
        operation?.cancel()
    }

    /** 以整套文件的累计字节更新下载进度，安装完成后刷新可选项。 */
    fun download(model: AsrModel) = run(model, "下载") { models ->
        var last = -1L
        models.download(model) { bytes ->
            // 文件按字节回报进度，只在整数百分比变化时发给 Compose，降低大权重的高频刷新开销。
            val percent = bytes * 100 / model.size
            if (percent != last) {
                last = percent
                scope.launch {
                    if (state.value.active == model) state.value = state.value.copy(bytes = bytes)
                }
            }
        }
    }

    fun select(model: AsrModel) = run(model, "切换模型") { it.select(model) }
    fun delete(model: AsrModel) = run(model, "删除模型") { it.delete(model) }

    /** 模型操作的公共执行边界，集中处理忙碌状态、异常和状态刷新。 */
    private fun run(model: AsrModel, action: String, block: suspend (OfflineModels) -> Unit) {
        // 操作由应用级对象持有，关闭设置页面不会结束下载。已有操作时拒绝启动第二个，统一下载、切换与删除的竞争关系。
        val store = models ?: return
        if (operation?.isCompleted == false) return
        state.value = state.value.copy(
            active = model,
            action = action,
            bytes = 0,
            messages = state.value.messages - model
        )
        operation = scope.launch {
            try {
                block(store)
            } catch (error: CancellationException) {
                state.value =
                    state.value.copy(messages = state.value.messages + (model to "已取消，可重新下载"))
                throw error
            } catch (error: IOException) {
                state.value = state.value.copy(
                    messages = state.value.messages + (model to modelFailureReason(error))
                )
            } finally {
                // 无论正常、取消还是文件失败，都从已安装清单重读展示状态。网络传输已到 100% 也要等校验和提交结束。
                refresh(store)
                state.value = state.value.copy(active = null)
            }
        }
    }
}

/** 将下载、存储与校验异常映射为页面可显示的原因。 */
internal fun modelFailureReason(error: IOException): String = when (error) {
    is java.net.UnknownHostException -> "无法解析下载地址，请检查网络或 DNS 后重试"
    is java.net.SocketTimeoutException -> "连接或读取超时，请检查网络后重试"
    is javax.net.ssl.SSLException -> "安全连接失败，请检查系统时间或网络后重试"
    else -> when {
        error.message?.contains("verification") == true || error.message?.contains("expected size") == true -> "文件不完整或 SHA-256 校验失败，请重新下载"
        error.message?.contains("ENOSPC") == true || error.message?.contains(
            "No space left",
            ignoreCase = true
        ) == true -> "存储空间不足，请清理后重试"

        error.message?.contains("not verified") == true -> "模型校验未通过，请删除后重新下载"
        error.message?.contains("Cannot create model directory") == true -> "无法创建模型目录，请检查存储空间"
        error.message?.contains("Cannot commit model") == true -> "模型保存失败，请检查存储状态后重试"
        else -> error.message ?: "下载或文件操作失败，请重试"
    }
}
