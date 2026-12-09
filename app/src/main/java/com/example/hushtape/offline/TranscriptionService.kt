package com.example.hushtape.offline

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import android.util.Log
import androidx.core.app.NotificationCompat
import com.example.hushtape.MainActivity
import com.example.hushtape.R
import com.example.hushtape.recording.RecordingRuntime
import com.example.hushtape.recording.RecordingPhase
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch

private data class NotificationProgress(val pending: Int, val title: String?, val percent: Int?, val paused: Boolean, val speakers: Boolean = false)

class TranscriptionService : Service() {
    private var wakeLock: PowerManager.WakeLock? = null
    private var lastProgress: NotificationProgress? = null
    private val notificationScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var startId = 0
    private var foreground = false

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        notificationScope.launch {
            val diagnostics = TranscriptionDiagnostics(this@TranscriptionService)
            while (true) {
                diagnostics.measure("service-heartbeat") { Unit }
                kotlinx.coroutines.delay(15_000)
            }
        }
        notificationScope.launch {
            combine(TranscriptionQueue.state, RecordingRuntime.state, TranscriptionStage.speakers) { queue, recordings, speakers ->
                val job = queue.jobs.firstOrNull { it.status == TranscriptionStatus.Running }
                val recording = recordings.recordings.firstOrNull { it.id == job?.recordingId }
                NotificationProgress(queue.jobs.count { it.pending }, recording?.title,
                    if (job != null && recording != null) job.percent(recording.durationMillis) else null,
                    job == null || queue.waitingForMicrophone || recordings.phase != RecordingPhase.IDLE && recordings.phase != RecordingPhase.PAUSED, speakers)
            }.collect { updateProgress(it) }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        this.startId = startId
        TranscriptionQueue.initialize(this)
        RecordingRuntime.prepare(this)
        val manager = getSystemService(NotificationManager::class.java)
        if (Build.VERSION.SDK_INT >= 26) {
            manager.createNotificationChannel(NotificationChannel(CHANNEL, getString(R.string.transcription_title),
                NotificationManager.IMPORTANCE_LOW))
        }
        try {
            val initial = notification(NotificationProgress(0, null, 0, false))
            enterForeground(initial)
            lastProgress = null
            TranscriptionQueue.attach(this)
        } catch (error: RuntimeException) {
            TranscriptionQueue.serviceStartFailed(error)
            stopSelf(startId)
        }
        return START_NOT_STICKY
    }

    override fun onTimeout(startId: Int, fgsType: Int) {
        Log.w("TranscriptionPerformance", "foreground-service-timeout type=$fgsType")
        Log.i("TranscriptionPerformance", "service-stop foreground=$foreground startId=$startId")
        TranscriptionQueue.detach(this)
        setInferenceActive(false)
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    override fun onDestroy() {
        notificationScope.cancel()
        Log.i("TranscriptionPerformance", "service-stop foreground=$foreground startId=$startId")
        TranscriptionQueue.detach(this)
        setInferenceActive(false)
        super.onDestroy()
    }

    internal fun setInferenceActive(active: Boolean) {
        if (active) {
            if (!foreground) {
                val queue = TranscriptionQueue.state.value
                val job = queue.jobs.firstOrNull { it.status == TranscriptionStatus.Running }
                val recording = RecordingRuntime.state.value.recordings.firstOrNull { it.id == job?.recordingId }
                enterForeground(notification(NotificationProgress(queue.jobs.count { it.pending }, recording?.title,
                    if (job != null && recording != null) job.percent(recording.durationMillis) else 0, false)))
            }
            if (wakeLock == null) {
                wakeLock = getSystemService(PowerManager::class.java)
                    .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "$packageName:transcription")
                    .apply { acquire(6 * 60 * 60 * 1000L) }
            }
        } else {
            wakeLock?.let { if (it.isHeld) it.release() }
            wakeLock = null
        }
    }

    private fun enterForeground(value: Notification) {
        when {
            Build.VERSION.SDK_INT >= 35 -> startForeground(NOTIFICATION, value, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROCESSING)
            Build.VERSION.SDK_INT >= 29 -> startForeground(NOTIFICATION, value, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
            else -> startForeground(NOTIFICATION, value)
        }
        foreground = true
    }

    private fun updateProgress(progress: NotificationProgress) {
        if (!foreground) return
        if (progress.paused) {
            stopForeground(STOP_FOREGROUND_REMOVE)
            foreground = false
            lastProgress = null
            return
        }
        if (lastProgress == progress) return
        lastProgress = progress
        try {
            getSystemService(NotificationManager::class.java).notify(NOTIFICATION, notification(progress))
        } catch (error: RuntimeException) {
            Log.w("TranscriptionService", "Cannot update transcription notification", error)
        }
    }

    internal fun finishIdle() {
        if (stopSelfResult(startId)) stopForeground(STOP_FOREGROUND_REMOVE)
    }

    private fun notification(progress: NotificationProgress): Notification = NotificationCompat.Builder(this, CHANNEL)
        .setSmallIcon(android.R.drawable.ic_popup_sync)
        .setContentTitle(progress.title ?: getString(R.string.transcription_title))
        .setContentText(when {
            progress.speakers -> getString(R.string.transcription_enriching)
            else -> getString(R.string.transcription_notification_progress, progress.percent ?: 0)
        })
        .setSubText(getString(R.string.transcription_notification_count, progress.pending))
        .setProgress(100, progress.percent ?: 0, false)
        .setOnlyAlertOnce(true)
        .setOngoing(true)
        .setContentIntent(PendingIntent.getActivity(this, NOTIFICATION,
            Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP), PendingIntent.FLAG_IMMUTABLE))
        .build()

    private companion object {
        const val CHANNEL = "offline_transcription"
        const val NOTIFICATION = 2
    }
}
