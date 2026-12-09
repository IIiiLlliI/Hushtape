package com.example.hushtape.offline

import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.util.Log
import androidx.core.content.ContextCompat
import com.example.hushtape.recording.RecordingPhase
import com.example.hushtape.recording.RecordingRuntime
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.io.File
import java.util.UUID

internal enum class TranscriptionStatus { Waiting, Running, Paused, Done, Failed, Cancelled }

internal data class TranscriptionJob(
    val recordingId: String,
    val token: String,
    val status: TranscriptionStatus = TranscriptionStatus.Waiting,
    val processedMillis: Long = 0,
    val failureReason: String? = null,
    val pausedByRecording: Boolean = false,
) {
    val pending get() = status == TranscriptionStatus.Waiting || status == TranscriptionStatus.Running || status == TranscriptionStatus.Paused

    fun percent(durationMillis: Long): Int = when {
        status == TranscriptionStatus.Done -> 100
        durationMillis <= 0 -> 0
        else -> (processedMillis.coerceAtLeast(0).toDouble() / durationMillis * 100).toInt().coerceIn(0, 99)
    }
}

internal data class TranscriptionQueueState(
    val jobs: List<TranscriptionJob> = emptyList(),
    val automatic: Boolean = false,
    val askAboutAutomatic: Boolean = true,
    val waitingForMicrophone: Boolean = false,
    val storageFailed: Boolean = false,
    val serviceFailed: Boolean = false,
) {
    fun holdForRecording() = copy(waitingForMicrophone = true, jobs = jobs.map {
        if (it.status == TranscriptionStatus.Running) it.copy(status = TranscriptionStatus.Paused, pausedByRecording = true) else it
    })
    fun releaseRecordingHold() = copy(waitingForMicrophone = false, jobs = jobs.map {
        if (it.status == TranscriptionStatus.Paused && it.pausedByRecording)
            it.copy(status = TranscriptionStatus.Waiting, pausedByRecording = false)
        else it
    })
    val next get() = jobs.firstOrNull { it.status == TranscriptionStatus.Running }
        ?: jobs.firstOrNull { it.status == TranscriptionStatus.Waiting }

    fun enqueue(recordingId: String, token: String): TranscriptionQueueState =
        if (jobs.any { it.recordingId == recordingId && it.pending }) this
        else copy(jobs = jobs.filterNot { it.recordingId == recordingId } + TranscriptionJob(recordingId, token))

    fun update(token: String, status: TranscriptionStatus, processedMillis: Long? = null) = copy(
        jobs = jobs.map { if (it.token == token) it.copy(status = status, processedMillis = processedMillis ?: it.processedMillis,
            pausedByRecording = false) else it },
    )

    fun movableJobs(): List<TranscriptionJob> {
        val protected = jobs.firstOrNull { it.status == TranscriptionStatus.Running }?.token
            ?: if (waitingForMicrophone) next?.token else null
        return jobs.filter { it.status == TranscriptionStatus.Waiting && it.token != protected }
    }

    fun reorderWaiting(tokens: List<String>): TranscriptionQueueState? {
        val movable = movableJobs()
        if (tokens.size != movable.size || tokens.toSet() != movable.map { it.token }.toSet()) return null
        val byToken = movable.associateBy { it.token }
        val iterator = tokens.iterator()
        return copy(jobs = jobs.map { if (it.token in byToken) byToken.getValue(iterator.next()) else it })
    }

    fun recoverInterrupted(): TranscriptionQueueState {
        val released = releaseRecordingHold()
        return released.copy(jobs = released.jobs.map {
            if (it.status == TranscriptionStatus.Running) it.copy(status = TranscriptionStatus.Waiting) else it
        })
    }
}

/** Queue mutations, the worker handle, and microphone reservations are confined to the main thread. */
internal object TranscriptionQueue {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val mutableState = MutableStateFlow(TranscriptionQueueState())
    val state = mutableState.asStateFlow()
    private lateinit var app: Context
    private lateinit var preferences: SharedPreferences
    private var service: TranscriptionService? = null
    private var startingService = false
    private var microphone: String? = null
    private var allowWhileRecordingPaused = false
    private var worker: Job? = null
    private var runningToken: String? = null

    fun initialize(context: Context) {
        if (::app.isInitialized) return
        app = context.applicationContext
        preferences = app.getSharedPreferences("transcription_queue", Context.MODE_PRIVATE)
        val jobs = try {
            val json = JSONArray(preferences.getString("jobs", "[]"))
            List(json.length()) { index ->
                val item = json.getJSONObject(index)
                val status = TranscriptionStatus.valueOf(item.getString("status"))
                TranscriptionJob(item.getString("recordingId"), UUID.fromString(item.getString("token")).toString(),
                    status, item.optLong("processedMillis"), item.optString("failureReason").takeIf { it.isNotBlank() && it != "null" },
                    item.optBoolean("pausedByRecording"))
            }
        } catch (error: Exception) {
            if (error !is JSONException && error !is IllegalArgumentException) throw error
            Log.e(TAG, "Cannot read transcription queue", error)
            mutableState.value = mutableState.value.copy(storageFailed = true)
            emptyList()
        }
        mutableState.value = mutableState.value.copy(jobs = jobs, automatic = preferences.getBoolean("automatic", false),
            askAboutAutomatic = !preferences.contains("automatic")).recoverInterrupted()
        scope.launch {
            RecordingRuntime.state.map { it.ready to it.phase }.distinctUntilChanged().collect { (_, phase) ->
                when (phase) {
                    RecordingPhase.STARTING, RecordingPhase.RECORDING -> holdForRecording()
                    RecordingPhase.PAUSED -> mutableState.value = state.value.copy(waitingForMicrophone = false)
                    RecordingPhase.IDLE -> kick()
                    else -> Unit
                }
            }
        }
    }

    fun enqueue(recordingId: String) {
        if (!OfflineModels(app).supported || state.value.storageFailed) return
        val next = state.value.enqueue(recordingId, UUID.randomUUID().toString())
        if (next != state.value) commit(next)
        if (RecordingRuntime.state.value.phase == RecordingPhase.PAUSED) allowWhileRecordingPaused = true
        resumeFromVisibleScreen()
        kick()
    }

    fun reorderWaiting(tokens: List<String>): Boolean {
        val next = state.value.reorderWaiting(tokens) ?: return false
        if (!commit(next)) return false
        kick()
        return true
    }

    fun enqueueBatch(ids: Set<String>): Int {
        if (!::app.isInitialized || state.value.storageFailed || !OfflineModels(app).supported) return 0
        val eligible = batchCandidates(RecordingRuntime.state.value.recordings, state.value).filter { it.id in ids && it.file.isFile }
        var next = state.value
        for (recording in eligible) next = next.enqueue(recording.id, UUID.randomUUID().toString())
        if (eligible.isEmpty() || !commit(next)) return 0
        if (RecordingRuntime.state.value.phase == RecordingPhase.PAUSED) allowWhileRecordingPaused = true
        resumeFromVisibleScreen()
        kick()
        return eligible.size
    }

    fun pause(token: String) {
        val current = state.value
        val job = current.jobs.firstOrNull { it.token == token } ?: return
        if (job.status != TranscriptionStatus.Running && job.status != TranscriptionStatus.Waiting) return
        if (!commit(current.update(token, TranscriptionStatus.Paused))) return
        if (runningToken == token) worker?.cancel()
        else kick()
    }

    fun resume(token: String) {
        val phase = RecordingRuntime.state.value.phase
        if (phase != RecordingPhase.IDLE && phase != RecordingPhase.PAUSED) return
        val current = state.value
        if (current.jobs.none { it.token == token && it.status == TranscriptionStatus.Paused }) return
        if (!commit(current.update(token, TranscriptionStatus.Waiting))) return
        if (phase == RecordingPhase.PAUSED) allowWhileRecordingPaused = true
        resumeFromVisibleScreen()
        kick()
    }

    fun cancel(recordingId: String) {
        val job = state.value.jobs.firstOrNull { it.recordingId == recordingId && it.pending } ?: return
        if (!commit(state.value.update(job.token, TranscriptionStatus.Cancelled, 0))) return
        if (runningToken == job.token) worker?.cancel()
        else removeCache(job.token)
        kick()
    }

    fun setAutomatic(enabled: Boolean) {
        if (state.value.storageFailed) return
        if (!preferences.edit().putBoolean("automatic", enabled).commit()) {
            mutableState.value = state.value.copy(storageFailed = true)
            return
        }
        mutableState.value = state.value.copy(automatic = enabled, askAboutAutomatic = false)
        if (enabled) resumeFromVisibleScreen()
    }

    fun reserveMicrophone(): String? {
        if (microphone != null) return null
        val reservation = UUID.randomUUID().toString()
        microphone = reservation
        holdForRecording()
        return reservation
    }

    fun holdForRecording() {
        allowWhileRecordingPaused = false
        val held = state.value.holdForRecording()
        if (!state.value.storageFailed) commit(held)
        else mutableState.value = state.value.copy(waitingForMicrophone = true)
        val active = worker
        if (active != null) scope.launch(Dispatchers.Default) { active.cancel(); active.join() }
    }

    fun finishRecording(reservation: String?, savedId: String? = null) {
        if (reservation == null || reservation != microphone) return
        val current = state.value
        var released = current.releaseRecordingHold()
        if (savedId != null && current.automatic && !current.storageFailed && OfflineModels(app).supported) {
            released = released.enqueue(savedId, UUID.randomUUID().toString())
        }
        microphone = null
        allowWhileRecordingPaused = false
        if (released.jobs != current.jobs && !current.storageFailed) {
            if (!commit(released)) mutableState.value = mutableState.value.copy(waitingForMicrophone = false)
        } else mutableState.value = mutableState.value.copy(waitingForMicrophone = false)
        resumeFromVisibleScreen()
        kick()
    }

    fun resumeFromVisibleScreen() {
        if (!::app.isInitialized || state.value.storageFailed || !OfflineModels(app).supported) return
        val phase = RecordingRuntime.state.value.phase
        if (phase != RecordingPhase.IDLE && !(phase == RecordingPhase.PAUSED && allowWhileRecordingPaused)) return
        if (service == null && !startingService && state.value.next != null) {
            startingService = true
            try {
                ContextCompat.startForegroundService(app, Intent(app, TranscriptionService::class.java))
                mutableState.value = state.value.copy(serviceFailed = false)
            } catch (error: RuntimeException) {
                serviceStartFailed(error)
            }
        }
    }

    fun attach(owner: TranscriptionService) {
        startingService = false
        service = owner
        mutableState.value = state.value.copy(serviceFailed = false)
        kick()
    }

    fun detach(owner: TranscriptionService) {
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
        val current = state.value
        if (worker != null) return
        val recording = RecordingRuntime.state.value
        val pausedAndRequested = recording.phase == RecordingPhase.PAUSED && allowWhileRecordingPaused
        if (!recording.ready) return
        if ((recording.phase != RecordingPhase.IDLE && !pausedAndRequested) || microphone != null && !pausedAndRequested) {
            service = null
            owner.finishIdle()
            return
        }
        val next = current.next
        if (next == null || next.status == TranscriptionStatus.Paused || current.storageFailed) {
            service = null
            owner.finishIdle()
            return
        }
        if (!commit(current.update(next.token, TranscriptionStatus.Running))) {
            kick()
            return
        }
        val cache = File(app.noBackupFilesDir, "transcription-work/${next.token}")
        val active = scope.launch(start = CoroutineStart.LAZY) {
            try {
                owner.setInferenceActive(true)
                TranscriptionPipeline(app).run(next.recordingId, cache) { processed ->
                    kotlinx.coroutines.withContext(Dispatchers.Main.immediate) {
                        val current = state.value.jobs.firstOrNull { it.token == next.token }
                        if (current?.status == TranscriptionStatus.Running && processed > current.processedMillis &&
                            !commit(state.value.update(next.token, TranscriptionStatus.Running, processed))) {
                            throw java.io.IOException("Could not save transcription progress")
                        }
                    }
                }
                if (commit(state.value.update(next.token, TranscriptionStatus.Done))) removeCache(next.token)
            } catch (error: CancellationException) {
                if (state.value.jobs.any { it.token == next.token && it.status == TranscriptionStatus.Cancelled }) {
                    removeCache(next.token)
                } else if (state.value.jobs.any { it.token == next.token && it.status == TranscriptionStatus.Running }) {
                    commit(state.value.update(next.token, TranscriptionStatus.Waiting))
                }
                throw error
            } catch (error: Exception) {
                failed(next, error)
            } catch (error: LinkageError) {
                failed(next, error)
            } finally {
                owner.setInferenceActive(false)
            }
        }
        worker = active
        runningToken = next.token
        active.invokeOnCompletion {
            scope.launch {
                if (worker === active) {
                    worker = null
                    runningToken = null
                    kick()
                }
            }
        }
        active.start()
    }

    private fun failed(job: TranscriptionJob, error: Throwable) {
        Log.w(TAG, "Transcription job failed", error)
        val reason = (error.message?.takeIf { it.isNotBlank() } ?: error.cause?.message?.takeIf { it.isNotBlank() }
            ?: if (error is LinkageError) "离线推理库无法加载，请检查安装包和设备支持情况" else "未知错误，未获得具体失败原因").take(400)
        val next = state.value.update(job.token, TranscriptionStatus.Failed)
        if (commit(next.copy(jobs = next.jobs.map { if (it.token == job.token) it.copy(failureReason = reason) else it }))) removeCache(job.token)
    }

    private fun commit(next: TranscriptionQueueState): Boolean {
        if (state.value.storageFailed) return false
        val data = JSONArray().apply {
            next.jobs.forEach { item -> put(JSONObject().put("recordingId", item.recordingId)
                .put("token", item.token).put("status", item.status.name).put("processedMillis", item.processedMillis)
                .put("failureReason", item.failureReason ?: JSONObject.NULL).put("pausedByRecording", item.pausedByRecording)) }
        }
        if (!preferences.edit().putString("jobs", data.toString()).commit()) {
            mutableState.value = state.value.copy(storageFailed = true)
            return false
        }
        mutableState.value = next
        return true
    }

    private fun removeCache(token: String) {
        scope.launch(Dispatchers.IO) { File(app.noBackupFilesDir, "transcription-work/$token").deleteRecursively() }
    }

    private const val TAG = "TranscriptionQueue"
}

internal fun batchCandidates(recordings: List<com.example.hushtape.recording.SavedRecording>, queue: TranscriptionQueueState) =
    recordings.filter { recording -> recording.transcriptRevision == 0L && recording.transcriptPreview.isBlank() &&
        queue.jobs.none { it.recordingId == recording.id && (it.pending || it.status == TranscriptionStatus.Done) }
    }.sortedWith(compareBy({ it.createdAt }, { it.id }))
