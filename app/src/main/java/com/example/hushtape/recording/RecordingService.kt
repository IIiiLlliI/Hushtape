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
import androidx.core.net.toUri
import com.example.hushtape.MainActivity
import com.example.hushtape.R
import com.example.hushtape.offline.TranscriptionQueue
import java.io.File
import java.io.IOException
import java.util.concurrent.Executor

class RecordingService : Service() {
    private class Session(val id: String, val draft: File, val recorder: MediaRecorder)
    private enum class StopReason { USER, INTERRUPTED, LOW_SPACE, STORAGE_FAILURE }

    private val main = Handler(Looper.getMainLooper())
    private val worker get() = RecordingRuntime.worker
    private val store by lazy { RecordingRuntime.store(this) }
    private val audioManager by lazy { getSystemService(AudioManager::class.java) }
    private val notifications by lazy { getSystemService(NotificationManager::class.java) }
    private var foreground = false

    // These fields and the recorder are confined to the worker.
    private var session: Session? = null
    private var handledStartId = 0
    private var reservation: String? = null
    private var microphoneCallback: AudioManager.AudioRecordingCallback? = null
    private val checkEnvironment = Runnable { checkEnvironment() }
    private val sampleWaveform = Runnable { sampleWaveform() }
    private val appearancePreferences by lazy { recordingNoticePreferences(this) }
    private val appearanceListener = android.content.SharedPreferences.OnSharedPreferenceChangeListener { _, _ ->
        worker.post { if (foreground && session != null) updateNotification() }
    }

    override fun onCreate() {
        super.onCreate()
        appearancePreferences.registerOnSharedPreferenceChangeListener(appearanceListener)
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val action = intent?.action
        val sessionId = intent?.getStringExtra(EXTRA_SESSION_ID)
        RecordingRuntime.prepare(this)
        TranscriptionQueue.initialize(this)

        if (action == ACTION_START && !foreground) {
            try {
                createChannel()
                val type = if (Build.VERSION.SDK_INT >= 30) ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE else 0
                ServiceCompat.startForeground(this, NOTIFICATION_ID, notification(RecordingState()), type)
                foreground = true
            } catch (error: RuntimeException) {
                Log.w(TAG, "Cannot start microphone foreground service", error)
                TranscriptionQueue.finishRecording(sessionId)
                worker.post {
                    RecordingRuntime.update {
                        it.copy(phase = if (it.sessionId == null) RecordingPhase.IDLE else it.phase,
                            notice = RecordingNotice.MICROPHONE_UNAVAILABLE)
                    }
                    stopWhenIdle(startId)
                }
                return START_NOT_STICKY
            }
        }

        worker.post {
            handledStartId = startId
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
        // Keep the foreground session alive and paused when the app task is dismissed.
        // A force-stop/process death cannot retain a MediaRecorder instance.
        worker.post { session?.let { current -> if (RecordingRuntime.state.value.phase == RecordingPhase.RECORDING) pause(current) } }
        super.onTaskRemoved(rootIntent)
    }

    private fun begin() {
        RecordingRuntime.update {
            it.copy(phase = RecordingPhase.STARTING, clock = RecordingClock(), notice = null)
        }
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED ||
            isInCall()
        ) {
            endWithNotice(RecordingNotice.MICROPHONE_UNAVAILABLE)
            return
        }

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

        var recorder: MediaRecorder? = null
        try {
            val engine = createRecorder()
            recorder = engine
            engine.setAudioSource(MediaRecorder.AudioSource.MIC)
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
        RecordingRuntime.update { it.copy(phase = RecordingPhase.RECORDING, sessionId = id, draftTitle = null, clock = clock) }
        updateNotification()
        worker.postDelayed(checkEnvironment, CHECK_INTERVAL_MILLIS)
        worker.postDelayed(sampleWaveform, 80)
    }

    private fun failStart(recorder: MediaRecorder?, draft: File, error: Exception) {
        Log.w(TAG, "Cannot start recording", error)
        release(recorder)
        if (endWithNotice(RecordingNotice.MICROPHONE_UNAVAILABLE)) store.discardDraft(draft)
    }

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
        RecordingRuntime.update { it.copy(phase = RecordingPhase.PAUSED, clock = it.clock.pauseAt(now)) }
        updateNotification()
    }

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
        RecordingRuntime.update { it.copy(phase = RecordingPhase.RECORDING, clock = it.clock.resumeAt(now)) }
        updateNotification()
        worker.postDelayed(sampleWaveform, 80)
    }

    private fun finish(reason: StopReason) {
        val current = session ?: return
        session = null
        worker.removeCallbacks(checkEnvironment)
        worker.removeCallbacks(sampleWaveform)
        val now = SystemClock.elapsedRealtime()
        val elapsed = RecordingRuntime.state.value.clock.elapsedAt(now)
        RecordingRuntime.update { it.copy(phase = RecordingPhase.SAVING, clock = it.clock.pauseAt(now)) }
        val stopped = try {
            current.recorder.stop()
            true
        } catch (error: RuntimeException) {
            Log.w(TAG, "Recorder could not finalize normally", error)
            false
        } finally {
            release(current.recorder)
        }

        val saved = try {
            store.publish(current.draft)
        } catch (error: IOException) {
            Log.w(TAG, "Cannot publish recording", error)
            endWithNotice(RecordingNotice.STORAGE_FAILURE)
            return
        }

        val notice = if (saved == null) {
            when {
                reason == StopReason.LOW_SPACE -> RecordingNotice.LOW_SPACE
                reason == StopReason.STORAGE_FAILURE -> RecordingNotice.STORAGE_FAILURE
                reason == StopReason.INTERRUPTED -> RecordingNotice.INTERRUPTED_LOST
                elapsed < 1_000 -> RecordingNotice.TOO_SHORT
                else -> RecordingNotice.STORAGE_FAILURE
            }
        } else {
            when {
                reason == StopReason.LOW_SPACE -> RecordingNotice.LOW_SPACE_SAVED
                reason != StopReason.USER || !stopped -> RecordingNotice.INTERRUPTED_SAVED
                else -> RecordingNotice.SAVED
            }
        }
        val persisted = endWithNotice(notice, saved)
        if (saved == null && persisted) store.discardDraft(current.draft)
    }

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
        val released = reservation
        reservation = null
        main.post { TranscriptionQueue.finishRecording(released, saved?.id) }
        return persisted
    }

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

    private fun sampleWaveform() {
        val recorder = session?.recorder ?: return
        if (RecordingRuntime.state.value.phase != RecordingPhase.RECORDING) return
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

    private fun finishFromMonitor(reason: StopReason) {
        finish(reason)
        stopWhenIdle(handledStartId)
    }

    private fun stopWhenIdle(startId: Int) {
        main.post {
            // Do not remove the foreground notification if a newer command is waiting.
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
                NotificationChannel(CHANNEL_ID, getString(R.string.recording_channel), NotificationManager.IMPORTANCE_DEFAULT)
                    .apply { setSound(null, null) },
            )
        }
    }

    private fun notification(state: RecordingState): Notification {
        val appearance = loadRecordingNotice(this)
        val openApp = Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP)
        val content = when (state.phase) {
            RecordingPhase.RECORDING -> R.string.recording_active
            RecordingPhase.PAUSED -> R.string.recording_paused
            else -> R.string.recording_starting
        }
        val builder = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(appearance.icon.resource)
            .setContentTitle(appearance.title(this))
            .setContentText(appearance.text(this, state.phase))
            .setContentIntent(PendingIntent.getActivity(this, 0, openApp, PendingIntent.FLAG_IMMUTABLE))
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
    private fun createRecorder() = if (Build.VERSION.SDK_INT >= 31) MediaRecorder(this) else MediaRecorder()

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
            Intent(context, RecordingService::class.java).setAction(action).putExtra(EXTRA_SESSION_ID, sessionId)
    }
}
