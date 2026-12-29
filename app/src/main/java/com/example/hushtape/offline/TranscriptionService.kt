// 转写队列的 Android 前台服务宿主。系统版本决定服务类型，通知订阅真实任务状态，唤醒锁只在推理运行期间持有。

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
import com.example.hushtape.offline.pipeline.TranscriptionDiagnostics
import com.example.hushtape.recording.session.RecordingRuntime
import com.example.hushtape.recording.session.RecordingState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch

private data class NotificationProgress(
    val pending: Int,
    val title: String?,
    val percent: Int?,
    val paused: Boolean,
    val speakers: Boolean = false
)

private fun notificationProgress(
    queue: TranscriptionQueueState, recordings: RecordingState, speakers: Boolean
): NotificationProgress {
    val job = queue.running
    val recording = job?.let { active -> recordings.recordings.firstOrNull { it.id == active.recordingId } }
    return NotificationProgress(
        pending = queue.jobs.count { it.pending },
        title = recording?.title,
        percent = recording?.let { job.percent(it.durationMillis) },
        paused = job == null || queue.waitingForMicrophone || !recordings.phase.allowsAudioProcessing,
        speakers = speakers
    )
}

/** 转写前台服务。执行顺序由 TranscriptionQueue 管理，服务维护通知和推理运行条件。 */
class TranscriptionService : Service() {
    private var wakeLock: PowerManager.WakeLock? = null
    private var lastProgress: NotificationProgress? = null
    private val notificationScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var startId = 0
    private var foreground = false

    override fun onBind(intent: Intent?): IBinder? = null

    /** 订阅队列状态，将当前任务投影为系统通知进度。 */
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
            // 通知依赖三路信息：运行项、录音标题及总时长、当前属于文字还是说话人阶段。
            combine(
                TranscriptionQueue.state,
                RecordingRuntime.state,
                TranscriptionStage.speakers,
                ::notificationProgress
            ).collect { updateProgress(it) }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        // 保留最新启动序号，空闲停止时需确认没有更新的前台请求。
        this.startId = startId
        TranscriptionQueue.initialize(this)
        RecordingRuntime.prepare(this)
        val manager = getSystemService(NotificationManager::class.java)
        if (Build.VERSION.SDK_INT >= 26) {
            manager.createNotificationChannel(
                NotificationChannel(
                    CHANNEL, getString(R.string.transcription_title),
                    NotificationManager.IMPORTANCE_LOW
                )
            )
        }
        // 先建立 Android 前台通知，再把服务交给队列。这样 worker 不会先开跑然后才建立前台宿主。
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

    /**
     * 系统前台服务超时入口，停止服务并将执行控制交还队列。
     * 系统额度耗尽时先与队列解绑定以请求 worker 收尾，随后释放唤醒锁、撤掉通知并停止服务。
     */
    override fun onTimeout(startId: Int, fgsType: Int) {
        Log.w("TranscriptionPerformance", "foreground-service-timeout type=$fgsType")
        Log.i("TranscriptionPerformance", "service-stop foreground=$foreground startId=$startId")
        TranscriptionQueue.detach(this)
        setInferenceActive(false)
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    override fun onDestroy() {
        // 服务销毁时停止通知更新、解除队列绑定并释放推理期间持有的唤醒锁。
        notificationScope.cancel()
        Log.i("TranscriptionPerformance", "service-stop foreground=$foreground startId=$startId")
        TranscriptionQueue.detach(this)
        setInferenceActive(false)
        super.onDestroy()
    }

    /** 按推理活动状态管理运行期间的资源，暂停和空闲时释放占用。 */
    internal fun setInferenceActive(active: Boolean) {
        if (active) {
            if (!foreground) {
                val progress = notificationProgress(
                    TranscriptionQueue.state.value, RecordingRuntime.state.value, TranscriptionStage.speakers.value
                )
                enterForeground(notification(progress))
            }
            // PARTIAL_WAKE_LOCK 维持 CPU 而无需点亮屏幕；超时是兜底，正常退出会显式释放。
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
            Build.VERSION.SDK_INT >= 35 -> startForeground(
                NOTIFICATION,
                value,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROCESSING
            )

            Build.VERSION.SDK_INT >= 29 -> startForeground(
                NOTIFICATION,
                value,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
            )

            else -> startForeground(NOTIFICATION, value)
        }
        foreground = true
    }

    /**
     * 同步通知进度，避免重复发布相同的展示状态。
     * 暂停时从系统移除进度通知；推理恢复由 setInferenceActive 重新建立。相同状态无需重复 notify。
     */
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
            getSystemService(NotificationManager::class.java).notify(
                NOTIFICATION,
                notification(progress)
            )
        } catch (error: RuntimeException) {
            Log.w("TranscriptionService", "Cannot update transcription notification", error)
        }
    }

    internal fun finishIdle() {
        if (stopSelfResult(startId)) stopForeground(STOP_FOREGROUND_REMOVE)
    }

    /** 创建前台通知，点击入口返回应用而不直接操作推理协程。 */
    private fun notification(progress: NotificationProgress): Notification =
        NotificationCompat.Builder(this, CHANNEL)
            .setSmallIcon(android.R.drawable.ic_popup_sync)
            .setContentTitle(progress.title ?: getString(R.string.transcription_title))
            .setContentText(
                when {
                    progress.speakers -> getString(R.string.transcription_enriching)
                    else -> getString(
                        R.string.transcription_notification_progress,
                        progress.percent ?: 0
                    )
                }
            )
            .setSubText(getString(R.string.transcription_notification_count, progress.pending))
            .setProgress(100, progress.percent ?: 0, false)
            .setOnlyAlertOnce(true)
            .setOngoing(true)
            .setContentIntent(
                PendingIntent.getActivity(
                    this, NOTIFICATION,
                    Intent(
                        this,
                        MainActivity::class.java
                    ).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP), PendingIntent.FLAG_IMMUTABLE
                )
            )
            .build()

    private companion object {
        const val CHANNEL = "offline_transcription"
        const val NOTIFICATION = 2
    }
}
