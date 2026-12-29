// 麦克风前台服务，持有 MediaRecorder 与草稿文件。系统回调进入主线程后，将具体录制操作交给 RecordingRuntime 的 worker。
// 通知、页面和中断监测共享会话状态；先停录并检查草稿可播放，再向历史与转写队列交付已保存的录音 ID。

package com.example.hushtape.recording

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.media.AudioManager
import android.media.AudioRecordingConfiguration
import android.media.MediaRecorder
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.example.hushtape.MainActivity
import com.example.hushtape.R
import com.example.hushtape.offline.TranscriptionQueue
import com.example.hushtape.recording.notification.loadRecordingNotice
import com.example.hushtape.recording.notification.recordingNoticePreferences
import com.example.hushtape.recording.session.RecordingClock
import com.example.hushtape.recording.session.RecordingPhase
import com.example.hushtape.recording.session.RecordingRuntime
import com.example.hushtape.recording.session.RecordingRuntime.worker
import com.example.hushtape.recording.session.RecordingState
import com.example.hushtape.recording.storage.RecordingNotice
import com.example.hushtape.recording.storage.RecordingStore
import com.example.hushtape.recording.storage.SavedRecording
import java.io.File
import java.io.IOException
import java.util.concurrent.Executor

/**
 * 麦克风前台服务。系统回调接收命令，RecordingRuntime 的工作线程独占录音器。
 *
 * onStartCommand 负责系统前台要求与命令分发。Session 将设备实例绑定到唯一草稿，
 * 环境监控、用户结束和设备异常共用收尾路径。状态发布后再释放转写队列的麦克风预留。
 */
class RecordingService : Service() {
    /** 单次录音的会话标识、草稿文件和录音器，暂停与恢复沿用同一会话。 */
    private class Session(val id: String, val draft: File, val recorder: MediaRecorder)
    private enum class StopReason { USER, INTERRUPTED, LOW_SPACE, STORAGE_FAILURE }

    private val main = Handler(Looper.getMainLooper())
    private val store by lazy { RecordingRuntime.store(this) }
    private val audioManager by lazy { getSystemService(AudioManager::class.java) }
    private val notifications by lazy { getSystemService(NotificationManager::class.java) }
    private var foreground = false

    // 会话字段和录音器仅由工作线程读写。
    private var session: Session? = null
    private var handledStartId = 0
    private var reservation: String? = null
    private var microphoneCallback: AudioManager.AudioRecordingCallback? = null
    private val checkEnvironment = Runnable { checkEnvironment() }
    private val sampleWaveform = Runnable { sampleWaveform() }
    private val appearancePreferences by lazy { recordingNoticePreferences(this) }
    private val appearanceListener =
        android.content.SharedPreferences.OnSharedPreferenceChangeListener { _, _ ->
            worker.post { if (foreground && session != null) updateNotification() }
        }

    // region 服务生命周期与命令处理

    override fun onCreate() {
        super.onCreate()
        appearancePreferences.registerOnSharedPreferenceChangeListener(appearanceListener)
    }

    override fun onBind(intent: Intent?): IBinder? = null

    /** 处理启动及通知控制命令。启动请求需要及时进入前台，设备操作排入工作线程。 */
    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val action = intent?.action
        val sessionId = intent?.getStringExtra(EXTRA_SESSION_ID)
        RecordingRuntime.prepare(this)
        TranscriptionQueue.initialize(this)

        // 系统的前台启动有时限，先显示通知，再在 worker 检查空间、打开设备和启动编码。
        if (action == ACTION_START && !foreground) {
            try {
                createChannel()
                val type =
                    if (Build.VERSION.SDK_INT >= 30) ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE else 0
                ServiceCompat.startForeground(
                    this,
                    NOTIFICATION_ID,
                    notification(RecordingState()),
                    type
                )
                foreground = true
            } catch (error: RuntimeException) {
                Log.w(TAG, "Cannot start microphone foreground service", error)
                worker.post {
                    RecordingRuntime.update {
                        it.copy(
                            phase = if (it.sessionId == null) RecordingPhase.IDLE else it.phase,
                            notice = RecordingNotice.MICROPHONE_UNAVAILABLE
                        )
                    }
                    main.post { TranscriptionQueue.finishRecording(sessionId) }
                    stopWhenIdle(startId)
                }
                return START_NOT_STICKY
            }
        }

        // 会话校验与录音操作在 worker 上串行执行；主线程只先建立系统要求的前台通知。
        worker.post {
            handledStartId = startId
            // 按会话标识核对控制命令，防止旧通知误操作新录音。
            val current = session
            if (action == ACTION_START && current == null) {
                reservation = sessionId
                begin()
            } else if (current != null && current.id == sessionId) {
                when (action) {
                    ACTION_PAUSE -> pause(current)
                    ACTION_RESUME -> resume(current)
                    ACTION_STOP -> finish(StopReason.USER)
                }
            }
            if (session == null) stopWhenIdle(startId)
        }
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        appearancePreferences.unregisterOnSharedPreferenceChangeListener(appearanceListener)
        worker.post { finish(StopReason.INTERRUPTED) }
        super.onDestroy()
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        // 从最近任务移除时暂停前台会话，进程终止后无法保留录音器实例。
        worker.post {
            session?.let(::pause)
        }
        super.onTaskRemoved(rootIntent)
    }

    // endregion

    // region 录音会话

    /** 创建草稿并绑定录音器，启动成功后发布时钟和会话状态。 */
    private fun begin() {
        RecordingRuntime.update {
            it.copy(phase = RecordingPhase.STARTING, clock = RecordingClock(), notice = null)
        }
        val permission = ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO)
        if (permission != PackageManager.PERMISSION_GRANTED || isInCall()) {
            endWithNotice(RecordingNotice.MICROPHONE_UNAVAILABLE)
            return
        }

        // 预占令牌用于录音与转写互斥，真正的录音 ID 在服务里另行生成，并作为草稿文件名前缀。
        val id = RecordingStore.newSessionId()
        val draft = try {
            if (!store.hasSpace()) {
                endWithNotice(RecordingNotice.LOW_SPACE)
                return
            }
            store.createDraft(id)
        } catch (error: IOException) {
            Log.w(TAG, "Cannot create recording draft", error)
            endWithNotice(RecordingNotice.STORAGE_FAILURE)
            return
        }

        // 录音器加入会话前由启动流程负责释放，失败时仍需处理草稿。
        var recorder: MediaRecorder? = null
        try {
            val engine = createRecorder()
            recorder = engine
            engine.setAudioSource(MediaRecorder.AudioSource.MIC)
            // MPEG-4 是文件容器，AAC 是内部音频编码。文件能否播放还取决于结束时容器索引能否完成。
            engine.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
            engine.setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
            engine.setAudioChannels(1)
            engine.setAudioSamplingRate(44_100)
            engine.setAudioEncodingBitRate(96_000)
            engine.setOutputFile(draft.absolutePath)
            engine.setOnErrorListener { source, what, extra ->
                if (session?.recorder === source) {
                    Log.w(TAG, "Recorder interrupted ($what, $extra)")
                    finishFromMonitor(StopReason.INTERRUPTED)
                }
            }
            if (Build.VERSION.SDK_INT >= 29) watchMicrophone(engine)
            engine.prepare()
            engine.start()
            session = Session(id, draft, engine)
        } catch (error: IOException) {
            failStart(recorder, draft, error)
            return
        } catch (error: RuntimeException) {
            failStart(recorder, draft, error)
            return
        }
        store.remember(null)
        val clock = RecordingClock().resumeAt(SystemClock.elapsedRealtime())
        RecordingRuntime.clearLivePeaks()
        RecordingRuntime.update {
            it.copy(
                phase = RecordingPhase.RECORDING,
                sessionId = id,
                draftTitle = null,
                clock = clock
            )
        }
        updateNotification()
        worker.postDelayed(checkEnvironment, CHECK_INTERVAL_MILLIS)
        worker.postDelayed(sampleWaveform, 80)
    }

    /**
     * 汇总启动失败后的资源释放、状态恢复和用户提示。
     * 服务启动和实际开麦可能分别失败。先释放已创建的 recorder，并将失败状态写出，成功记录提示后再丢弃这次草稿。
     */
    private fun failStart(recorder: MediaRecorder?, draft: File, error: Exception) {
        Log.w(TAG, "Cannot start recording", error)
        release(recorder)
        if (endWithNotice(RecordingNotice.MICROPHONE_UNAVAILABLE)) store.discardDraft(draft)
    }

    /**
     * 暂停设备并冻结会话时钟，保留草稿供恢复使用。
     * 调用 recorder.pause 成功后才冻结计时，已有音频保留在同一草稿里，resume 不创建新文件。
     */
    private fun pause(current: Session) {
        if (RecordingRuntime.state.value.phase != RecordingPhase.RECORDING) return
        try {
            current.recorder.pause()
        } catch (error: RuntimeException) {
            Log.w(TAG, "Cannot pause recording", error)
            finish(StopReason.INTERRUPTED)
            return
        }
        val now = SystemClock.elapsedRealtime()
        worker.removeCallbacks(sampleWaveform)
        RecordingRuntime.update {
            it.copy(
                phase = RecordingPhase.PAUSED,
                clock = it.clock.pauseAt(now)
            )
        }
        updateNotification()
    }

    /** 恢复前重新检查通话状态，避免与系统音频占用冲突。 */
    private fun resume(current: Session) {
        if (RecordingRuntime.state.value.phase != RecordingPhase.PAUSED) return
        if (isInCall()) {
            finish(StopReason.INTERRUPTED)
            return
        }
        try {
            current.recorder.resume()
        } catch (error: RuntimeException) {
            Log.w(TAG, "Cannot resume recording", error)
            finish(StopReason.INTERRUPTED)
            return
        }
        val now = SystemClock.elapsedRealtime()
        RecordingRuntime.update {
            it.copy(
                phase = RecordingPhase.RECORDING,
                clock = it.clock.resumeAt(now)
            )
        }
        updateNotification()
        worker.postDelayed(sampleWaveform, 80)
    }

    /**
     * 结束会话并尝试发布录音。正常停止与环境异常共用清理流程。
     * 先把 session 摘除，避免服务销毁、麦克风监控等多个回调同时结束一份草稿。后面的落盘仍用局部 current。
     */
    private fun finish(reason: StopReason) {
        val current = session ?: return
        session = null
        worker.removeCallbacks(checkEnvironment)
        worker.removeCallbacks(sampleWaveform)
        val now = SystemClock.elapsedRealtime()
        val elapsed = RecordingRuntime.state.value.clock.elapsedAt(now)
        RecordingRuntime.update {
            it.copy(
                phase = RecordingPhase.SAVING,
                clock = it.clock.pauseAt(now)
            )
        }
        // 设备停止结果与文件发布结果分开记录，停止成功不保证草稿可播放。
        val stopped = try {
            current.recorder.stop()
            true
        } catch (error: RuntimeException) {
            Log.w(TAG, "Recorder could not finalize normally", error)
            false
        } finally {
            release(current.recorder)
        }

        // stop() 失败也尝试验证草稿。AAC 音轨有效的部分仍可发布，界面提示和原音保存结果分开决定。
        val saved = try {
            store.publish(current.draft)
        } catch (error: IOException) {
            Log.w(TAG, "Cannot publish recording", error)
            endWithNotice(RecordingNotice.STORAGE_FAILURE)
            return
        }

        // 区分「为何停止」与「实际是否有可播放文件」。来电或低空间的结束路径也能返回已保存的结果。
        val notice = when {
            saved != null && reason == StopReason.LOW_SPACE -> RecordingNotice.LOW_SPACE_SAVED
            saved != null && reason == StopReason.USER && stopped -> RecordingNotice.SAVED
            saved != null -> RecordingNotice.INTERRUPTED_SAVED
            reason == StopReason.LOW_SPACE -> RecordingNotice.LOW_SPACE
            reason == StopReason.INTERRUPTED -> RecordingNotice.INTERRUPTED_LOST
            reason == StopReason.USER && elapsed < 1_000 -> RecordingNotice.TOO_SHORT
            else -> RecordingNotice.STORAGE_FAILURE
        }
        val persisted = endWithNotice(notice, saved)
        if (saved == null && persisted) store.discardDraft(current.draft)
    }

    /** 发布结束提示并解除录音对转写队列的占用。 */
    private fun endWithNotice(notice: RecordingNotice, saved: SavedRecording? = null): Boolean {
        val persisted = store.remember(notice.takeUnless { it == RecordingNotice.SAVED })
        RecordingRuntime.update {
            it.copy(
                phase = RecordingPhase.IDLE,
                sessionId = null,
                draftTitle = null,
                clock = RecordingClock(),
                notice = notice,
                recordings = if (saved == null) it.recordings else listOf(saved) + it.recordings,
            )
        }
        // 先更新录音列表，再经主线程释放队列预占；自动转写只能引用已出现在历史中的录音。
        val released = reservation
        reservation = null
        main.post { TranscriptionQueue.finishRecording(released, saved?.id) }
        return persisted
    }

    // endregion

    // region 环境监测与电平采集

    /**
     * 周期检查剩余存储和系统音频环境，异常时使用统一的结束流程。
     * 在录音还可结束时主动发现通话或存储耗尽。低空间走正常的收尾流程，留机会写完容器索引。
     */
    private fun checkEnvironment() {
        if (session == null) return
        val reason = try {
            when {
                !store.hasSpace() -> StopReason.LOW_SPACE
                isInCall() -> StopReason.INTERRUPTED
                else -> null
            }
        } catch (error: IOException) {
            Log.w(TAG, "Cannot check recording storage", error)
            StopReason.STORAGE_FAILURE
        }
        if (reason == null) {
            worker.postDelayed(checkEnvironment, CHECK_INTERVAL_MILLIS)
        } else {
            finishFromMonitor(reason)
        }
    }

    /** 读取实时峰值，仅在有观察者时更新波形数据。 */
    private fun sampleWaveform() {
        val recorder = session?.recorder ?: return
        if (RecordingRuntime.state.value.phase != RecordingPhase.RECORDING) return
        // 详情可见且有人订阅时才读取峰值；较稀疏的检查让订阅恢复后重新开始采样。
        val observed = RecordingRuntime.isWaveformObserved
        if (observed) {
            try {
                RecordingRuntime.addLivePeak((recorder.maxAmplitude / 32768f).coerceIn(0f, 1f))
            } catch (error: RuntimeException) {
                Log.d(TAG, "Cannot sample recording amplitude", error)
            }
        }
        worker.postDelayed(sampleWaveform, if (observed) 80 else 250)
    }

    private fun isInCall(): Boolean = when (audioManager.mode) {
        AudioManager.MODE_IN_CALL, AudioManager.MODE_IN_COMMUNICATION -> true
        else -> false
    }

    /** 监听系统录音配置变化，回调按录音器实例过滤过期事件。 */
    @androidx.annotation.RequiresApi(29)
    private fun watchMicrophone(recorder: MediaRecorder) {
        val callback = object : AudioManager.AudioRecordingCallback() {
            override fun onRecordingConfigChanged(configs: List<AudioRecordingConfiguration>) {
                if (session?.recorder === recorder &&
                    RecordingRuntime.state.value.phase == RecordingPhase.RECORDING &&
                    configs.any { it.isClientSilenced }
                ) {
                    finishFromMonitor(StopReason.INTERRUPTED)
                }
            }
        }
        recorder.registerAudioRecordingCallback(Executor { worker.post(it) }, callback)
        microphoneCallback = callback
    }

    /** 监控回调没有新的启动序号，按最近处理的命令收尾，保留之后到达的服务请求。 */
    private fun finishFromMonitor(reason: StopReason) {
        finish(reason)
        stopWhenIdle(handledStartId)
    }

    // endregion

    // region 服务退出与通知

    /** 服务空闲时按启动序号停止，避免结束刚收到的新请求。 */
    private fun stopWhenIdle(startId: Int) {
        main.post {
            // 新命令仍在等待时保留前台通知。
            if (stopSelfResult(startId) && foreground) {
                stopForeground(STOP_FOREGROUND_REMOVE)
                foreground = false
            }
        }
    }

    private fun updateNotification() {
        try {
            notifications.notify(NOTIFICATION_ID, notification(RecordingRuntime.state.value))
        } catch (error: RuntimeException) {
            Log.w(TAG, "Cannot update recording notification", error)
        }
    }

    private fun createChannel() {
        if (Build.VERSION.SDK_INT >= 26) {
            notifications.createNotificationChannel(
                NotificationChannel(
                    CHANNEL_ID,
                    getString(R.string.recording_channel),
                    NotificationManager.IMPORTANCE_DEFAULT
                )
                    .apply { setSound(null, null) },
            )
        }
    }

    /** 根据会话阶段生成通知内容及可用操作，显示文案来自录音通知偏好。 */
    private fun notification(state: RecordingState): Notification {
        val appearance = loadRecordingNotice(this)
        val openApp =
            Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP)
        val builder = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(appearance.icon.resource)
            .setContentTitle(appearance.title(this))
            .setContentText(appearance.text(this, state.phase))
            .setContentIntent(
                PendingIntent.getActivity(
                    this,
                    0,
                    openApp,
                    PendingIntent.FLAG_IMMUTABLE
                )
            )
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
        if (state.phase == RecordingPhase.RECORDING) {
            builder.setWhen(System.currentTimeMillis() - state.clock.elapsedAt(SystemClock.elapsedRealtime()))
                .setUsesChronometer(true)
        } else {
            builder.setShowWhen(false)
        }
        return builder.build()
    }

    @Suppress("DEPRECATION")
    private fun createRecorder() =
        if (Build.VERSION.SDK_INT >= 31) MediaRecorder(this) else MediaRecorder()

    /** 解绑麦克风监听器并释放设备，避免后续回调引用已结束会话。 */
    private fun release(recorder: MediaRecorder?) {
        val callback = microphoneCallback
        microphoneCallback = null
        if (Build.VERSION.SDK_INT >= 29 && recorder != null && callback != null) {
            try {
                recorder.unregisterAudioRecordingCallback(callback)
            } catch (error: RuntimeException) {
                Log.w(TAG, "Cannot unregister capture listener", error)
            }
        }
        try {
            recorder?.release()
        } catch (error: RuntimeException) {
            Log.w(TAG, "Cannot release recorder", error)
        }
    }

    companion object {
        private const val TAG = "RecordingService"
        private const val CHANNEL_ID = "recording_controls"
        private const val NOTIFICATION_ID = 1
        private const val CHECK_INTERVAL_MILLIS = 2_000L
        private const val EXTRA_SESSION_ID = "session_id"
        internal const val ACTION_START = "com.example.hushtape.recording.START"
        internal const val ACTION_PAUSE = "com.example.hushtape.recording.PAUSE"
        internal const val ACTION_RESUME = "com.example.hushtape.recording.RESUME"
        internal const val ACTION_STOP = "com.example.hushtape.recording.STOP"

        internal fun command(context: Context, action: String, sessionId: String? = null) =
            Intent(context, RecordingService::class.java).setAction(action)
                .putExtra(EXTRA_SESSION_ID, sessionId)
    }

    // endregion
}
