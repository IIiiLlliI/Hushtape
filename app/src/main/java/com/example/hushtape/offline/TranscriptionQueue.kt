// 进程内唯一的转写调度器，在主线程串行维护任务状态和 worker 引用，并同步保存可恢复的队列。
// 录音 ID 用于去重与界面定位，任务 token 对应一次执行及其检查点；录音抢占和手动暂停是两种可区分的状态。

package com.example.hushtape.offline

import android.content.Context
import android.content.Intent
import android.util.Log
import androidx.core.content.ContextCompat
import com.example.hushtape.recording.session.RecordingPhase
import com.example.hushtape.recording.session.RecordingRuntime
import java.io.File
import java.io.IOException
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** 队列与服务绑定在主线程串行变更。worker 退出前不允许下一批推理开始。 */
internal object TranscriptionQueue {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val mutableState = MutableStateFlow(TranscriptionQueueState())
    val state = mutableState.asStateFlow()
    private lateinit var app: Context
    private lateinit var store: TranscriptionQueueStore
    private val models by lazy { OfflineModels(app) }
    private var service: TranscriptionService? = null
    private var startingService = false
    private var microphone: String? = null
    private var allowWhileRecordingPaused = false
    // 暂停或取消已落盘时，原生调用仍可能在收尾。执行批次必须与队列状态分开记录。
    private var worker: Job? = null
    private var runningToken: String? = null

    fun initialize(context: Context) {
        if (::app.isInitialized) return
        app = context.applicationContext
        store = TranscriptionQueueStore(app.getSharedPreferences("transcription_queue", Context.MODE_PRIVATE))
        mutableState.value = store.load()
        scope.launch {
            RecordingRuntime.state.map { it.ready to it.phase }.distinctUntilChanged()
                .collect { (ready, phase) ->
                    when (phase) {
                        RecordingPhase.PAUSED -> recordingPaused()
                        RecordingPhase.IDLE -> if (ready) kick()
                        else -> Unit
                    }
                }
        }
    }

    fun enqueue(recordingId: String) {
        if (models.supported) submit(state.value.enqueue(recordingId))
    }

    /** 确认时重新读取录音和任务，排除打开选择页后删除或已提交的录音。 */
    fun enqueueBatch(ids: Set<String>): Int {
        if (!models.supported) return 0
        val current = state.value
        val eligible = batchCandidates(RecordingRuntime.state.value.recordings, current)
            .filter { it.id in ids && it.file.isFile }
        if (eligible.isEmpty()) return 0
        return if (submit(current.enqueueBatch(eligible))) eligible.size else 0
    }

    private fun submit(next: TranscriptionQueueState): Boolean {
        if (!commit(next)) return false
        // 暂停收音后只接受显式入队或继续，不因切换页面自动重启推理。
        if (RecordingRuntime.state.value.phase == RecordingPhase.PAUSED && !next.waitingForMicrophone) {
            allowWhileRecordingPaused = true
        }
        resumeFromVisibleScreen()
        return true
    }

    /** 排序结果先持久化再唤醒调度器，失败时向拖动页面返回拒绝结果。 */
    fun reorderWaiting(tokens: List<String>): Boolean {
        val next = state.value.reorderWaiting(tokens) ?: return false
        if (!commit(next)) return false
        kick()
        return true
    }

    /** 暂停保留检查点，下一条等待任务仍可运行。 */
    fun pause(token: String) {
        val current = state.value
        val job = current.jobs.firstOrNull { it.token == token } ?: return
        if (job.status != TranscriptionStatus.Running && job.status != TranscriptionStatus.Waiting) return
        if (!commit(current.update(token, TranscriptionStatus.Paused))) return
        if (runningToken == token) worker?.cancel()
        else kick()
    }

    /** 返回 false 表示麦克风仍被占用。过期手势忽略，存储错误由任务页统一展示。 */
    fun resume(token: String): Boolean {
        val current = state.value
        if (!RecordingRuntime.state.value.phase.allowsAudioProcessing || current.waitingForMicrophone) return false
        if (current.jobs.any { it.token == token && it.status == TranscriptionStatus.Paused }) {
            submit(current.update(token, TranscriptionStatus.Waiting))
        }
        return true
    }

    /** 正在使用的目录随旧 worker 一起清理，立即重试时新批次使用独立目录。 */
    fun cancel(recordingId: String) {
        val job =
            state.value.jobs.firstOrNull { it.recordingId == recordingId && it.pending } ?: return
        if (!commit(state.value.update(job.token, TranscriptionStatus.Cancelled, 0))) return
        val active = worker?.takeIf { runningToken == job.token }
        active?.cancel()
        scope.launch(Dispatchers.IO) {
            active?.join()
            cacheDirectory(job.token).deleteRecursively()
        }
        kick()
    }

    fun setAutomatic(enabled: Boolean) {
        if (state.value.storageFailed) return
        if (!store.saveAutomatic(enabled)) {
            mutableState.value = state.value.copy(storageFailed = true)
            return
        }
        mutableState.value = state.value.copy(automatic = enabled, askAboutAutomatic = false)
        if (enabled) resumeFromVisibleScreen()
    }

    fun reserveMicrophone(): String? {
        if (microphone != null) return null
        return UUID.randomUUID().toString().also { microphone = it }
    }

    /** 命令发给录音服务之前等待原生推理退出。等待期间不占用主线程。 */
    suspend fun holdForRecording() {
        allowWhileRecordingPaused = false
        if (!commit(state.value.holdForRecording())) {
            mutableState.value = state.value.copy(waitingForMicrophone = true)
        }
        worker?.cancelAndJoin()
    }

    fun recordingPaused() {
        mutableState.value = state.value.copy(waitingForMicrophone = false)
    }

    fun finishRecording(reservation: String?, savedId: String? = null) {
        if (reservation == null || reservation != microphone) return
        microphone = null
        allowWhileRecordingPaused = false
        var released = state.value.releaseRecordingHold()
        if (savedId != null && released.automatic && models.supported) released = released.enqueue(savedId)
        if (!commit(released)) recordingPaused()
        resumeFromVisibleScreen()
    }

    private fun canRun(): Boolean = when (RecordingRuntime.state.value.phase) {
        RecordingPhase.IDLE -> microphone == null
        RecordingPhase.PAUSED -> allowWhileRecordingPaused
        else -> false
    }

    fun resumeFromVisibleScreen() {
        if (service != null) return kick()
        if (startingService || !canRun() || state.value.storageFailed || state.value.next == null || !models.supported) return
        startingService = true
        try {
            ContextCompat.startForegroundService(app, Intent(app, TranscriptionService::class.java))
            mutableState.value = state.value.copy(serviceFailed = false)
        } catch (error: RuntimeException) {
            serviceStartFailed(error)
        }
    }

    /** 注册前台服务实例，服务生命周期与任务持久化状态分别管理。 */
    fun attach(owner: TranscriptionService) {
        startingService = false
        service = owner
        mutableState.value = state.value.copy(serviceFailed = false)
        kick()
    }

    fun detach(owner: TranscriptionService) {
        // 旧服务实例可能晚于替代实例销毁，只有当前持有者可以解除绑定和取消任务。
        if (service !== owner) return
        service = null
        worker?.cancel()
    }

    fun serviceStartFailed(error: Throwable) {
        Log.w(TAG, "Cannot start transcription foreground service", error)
        startingService = false
        mutableState.value = state.value.copy(serviceFailed = true)
    }

    private fun kick() {
        val owner = service ?: return
        if (worker != null || !RecordingRuntime.state.value.ready) return
        val current = state.value
        val next = current.next
        if (next == null || !canRun() || !commit(current.update(next.token, TranscriptionStatus.Running))) {
            service = null
            owner.finishIdle()
            return
        }

        // 先登记任务再启动。任务取消期间仍保留执行权，直到原生会话释放。
        val active = scope.launch(start = CoroutineStart.LAZY) { execute(owner, next) }
        worker = active
        runningToken = next.token
        active.invokeOnCompletion {
            scope.launch {
                worker = null
                runningToken = null
                kick()
            }
        }
        active.start()
    }

    private suspend fun execute(owner: TranscriptionService, job: TranscriptionJob) {
        val token = job.token
        val cache = cacheDirectory(token)
        try {
            owner.setInferenceActive(true)
            TranscriptionPipeline(app).run(job.recordingId, cache) { processed ->
                withContext(Dispatchers.Main.immediate) { reportProgress(token, processed) }
            }
            complete(token, TranscriptionStatus.Done)
        } catch (error: CancellationException) {
            // 手动暂停和取消已经写入状态。只有宿主意外离开时仍标为运行中。
            if (state.value.running?.token == token) {
                commit(state.value.update(token, TranscriptionStatus.Waiting))
            }
            throw error
        } catch (error: Exception) {
            failed(token, error)
        } catch (error: LinkageError) {
            failed(token, error)
        } finally {
            owner.setInferenceActive(false)
        }
    }

    private fun reportProgress(token: String, processed: Long) {
        val current = state.value
        val running = current.running ?: return
        if (running.token != token || processed <= running.processedMillis) return
        if (!commit(current.update(token, TranscriptionStatus.Running, processed))) {
            throw IOException("Could not save transcription progress")
        }
    }

    private fun failed(token: String, error: Throwable) {
        Log.w(TAG, "Transcription job failed", error)
        val reason = error.message?.takeIf { it.isNotBlank() }
            ?: error.cause?.message?.takeIf { it.isNotBlank() }
            ?: if (error is LinkageError) "离线推理库无法加载，请检查安装包和设备支持情况" else "未知错误，未获得具体失败原因"
        complete(token, TranscriptionStatus.Failed, reason.take(400))
    }

    private fun complete(token: String, result: TranscriptionStatus, reason: String? = null) {
        val current = state.value
        if (current.running?.token != token) return
        if (commit(current.update(token, result, failureReason = reason))) {
            scope.launch(Dispatchers.IO) { cacheDirectory(token).deleteRecursively() }
        }
    }

    /** 麦克风和服务状态只在内存中变化。保存失败时保留最后一次成功提交的任务。 */
    private fun commit(next: TranscriptionQueueState): Boolean {
        val current = state.value
        if (current.storageFailed) return false
        if (next.jobs != current.jobs && !store.saveJobs(next.jobs)) {
            mutableState.value = current.copy(storageFailed = true)
            return false
        }
        mutableState.value = next
        return true
    }

    private fun cacheDirectory(token: String) = File(app.noBackupFilesDir, "transcription-work/$token")

    private const val TAG = "TranscriptionQueue"
}
