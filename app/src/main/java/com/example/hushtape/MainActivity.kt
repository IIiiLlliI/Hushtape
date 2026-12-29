// 系统入口及生命周期边界。Activity 请求录音权限，在 RESUMED 时启动服务，并把状态流和控制回调交给 Compose；麦克风实例由 RecordingService 持有。
// 播放器跟随 Activity 生命周期，播放位置以录音 ID 写入偏好；前台转写队列可以在页面离开后继续。

package com.example.hushtape

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.util.Log
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.core.content.edit
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.withResumed
import com.example.hushtape.feature.RecordingControls
import com.example.hushtape.offline.TranscriptionQueue
import com.example.hushtape.recording.RecordingService
import com.example.hushtape.recording.playback.RecordingPlayback
import com.example.hushtape.recording.session.RecordingPhase
import com.example.hushtape.recording.session.RecordingRuntime
import com.example.hushtape.ui.components.BackgroundRecordingPrompt
import com.example.hushtape.ui.theme.HushtapeTheme
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

/** 录音应用入口。将录音状态与控制回调传给 HushtapeApp，服务负责持有录音设备。 */
class MainActivity : ComponentActivity() {
    private var message by mutableIntStateOf(0)
    private var notificationsEnabled by mutableStateOf(true)
    private var recordingScreenVisible by mutableStateOf(false)
    // 播放器由 Activity 持有，播放位置按录音 ID 单独保存。重命名不会改变恢复位置的键。
    private val positions by lazy { getSharedPreferences("playback_positions", MODE_PRIVATE) }
    private val playback = RecordingPlayback(
        loadPosition = { id -> positions.getLong(id, 0L) },
        savePosition = { id, position -> positions.edit { putLong(id, position) } }
    )

    // 麦克风授权是启动录制的前置条件。拒绝后只发布提示，不进入服务启动流程。
    private val microphonePermission =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            if (granted) {
                prepareToRecord()
            } else {
                message = R.string.recording_permission_denied
            }
        }

    // 通知权限回调无论是否授予都会尝试继续录音。能否展示通知与是否获得麦克风权限是两条独立的状态。
    private val notificationPermission =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) {
            refreshNotifications()
            lifecycleScope.launch { lifecycle.withResumed { startRecording() } }
        }

    // 界面重建时复用进程内 RecordingRuntime，避免 Activity 持有录音会话。
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        // 录音目录和转写队列独立恢复。HushtapeApp 通过状态订阅接收结果，不阻塞首帧。
        RecordingRuntime.prepare(this)
        TranscriptionQueue.initialize(this)
        setContent {
            val recording by RecordingRuntime.state.collectAsState()
            HushtapeTheme {
                HushtapeApp(
                    state = recording,
                    message = message,
                    visible = recordingScreenVisible,
                    notificationsEnabled = notificationsEnabled,
                    playback = playback,
                    // 首页和详情页共用这组操作。开始录音需要检查权限，其余操作指向当前会话。
                    recordingActions = RecordingControls(
                        start = ::requestRecording,
                        pause = { sendControl(RecordingService.ACTION_PAUSE) },
                        resume = { sendControl(RecordingService.ACTION_RESUME) },
                        end = { sendControl(RecordingService.ACTION_STOP) },
                    ),
                    onNotificationSettings = ::openNotificationSettings,
                )
                // 后台录音提示从宿主打开应用详情设置，与首页的通知设置入口分开。
                BackgroundRecordingPrompt {
                    startActivity(
                        Intent(
                            Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                            android.net.Uri.parse("package:$packageName")
                        )
                    )
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        // 从系统设置返回后重新读取通知权限，并重试此前因存储或后台限制搁置的工作。
        refreshNotifications()
        RecordingRuntime.prepare(this, retryStorageFailure = true)
        TranscriptionQueue.resumeFromVisibleScreen()
    }

    override fun onStart() {
        super.onStart()
        recordingScreenVisible = true
    }

    // 退出当前画面会暂停播放。只有 Activity 正在结束且正在录音才向录音服务发送暂停，普通切到后台可以继续收音。
    override fun onStop() {
        if (isFinishing && RecordingRuntime.state.value.phase == RecordingPhase.RECORDING) sendControl(
            RecordingService.ACTION_PAUSE
        )
        recordingScreenVisible = false
        playback.pause()
        super.onStop()
    }

    override fun onDestroy() {
        playback.close()
        super.onDestroy()
    }

    /** 录音请求入口，权限回调与直接授权路径共用启动前检查。 */
    private fun requestRecording() {
        message = 0
        if (ContextCompat.checkSelfPermission(
                this,
                Manifest.permission.RECORD_AUDIO
            ) == PackageManager.PERMISSION_GRANTED
        ) {
            prepareToRecord()
        } else {
            microphonePermission.launch(Manifest.permission.RECORD_AUDIO)
        }
    }

    private fun prepareToRecord() {
        lifecycleScope.launch {
            lifecycle.withResumed {
                val settings = getPreferences(MODE_PRIVATE)
                if (Build.VERSION.SDK_INT >= 33 && !notificationsEnabled &&
                    !settings.getBoolean("requested_recording_notifications", false) &&
                    ContextCompat.checkSelfPermission(
                        this@MainActivity,
                        Manifest.permission.POST_NOTIFICATIONS
                    ) !=
                    PackageManager.PERMISSION_GRANTED
                ) {
                    settings.edit { putBoolean("requested_recording_notifications", true) }
                    notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
                } else {
                    startRecording()
                }
            }
        }
    }

    private fun startRecording() {
        if (RecordingRuntime.state.value.phase != RecordingPhase.IDLE) return
        val reservation = TranscriptionQueue.reserveMicrophone() ?: return
        playback.pause()
        RecordingRuntime.update { it.copy(phase = RecordingPhase.STARTING, notice = null) }
        lifecycleScope.launch {
            var submitted = false
            try {
                TranscriptionQueue.holdForRecording()
                // 推理退出可能跨过 Activity 的可见期，系统只允许从前台启动收音。
                if (lifecycle.currentState != Lifecycle.State.RESUMED) return@launch
                val command = RecordingService.command(this@MainActivity, RecordingService.ACTION_START, reservation)
                ContextCompat.startForegroundService(this@MainActivity, command)
                submitted = true
            } catch (error: CancellationException) {
                throw error
            } catch (error: RuntimeException) {
                Log.w(TAG, "Could not start recording service", error)
                message = R.string.recording_microphone_unavailable
            } finally {
                // 命令送达后由服务释放预留，否则在这里撤销启动。
                if (!submitted) {
                    RecordingRuntime.update { it.copy(phase = RecordingPhase.IDLE) }
                    TranscriptionQueue.finishRecording(reservation)
                }
            }
        }
    }

    private fun sendControl(action: String) {
        val sessionId = RecordingRuntime.state.value.sessionId ?: return
        val resuming = action == RecordingService.ACTION_RESUME
        if (resuming && TranscriptionQueue.state.value.waitingForMicrophone) return
        message = 0
        lifecycleScope.launch {
            var sent = false
            try {
                if (resuming) {
                    playback.pause()
                    TranscriptionQueue.holdForRecording()
                    if (RecordingRuntime.state.value.sessionId != sessionId) return@launch
                }
                val command = RecordingService.command(this@MainActivity, action, sessionId)
                sent = startService(command) != null
                if (!sent) message = R.string.recording_control_failed
            } catch (error: CancellationException) {
                throw error
            } catch (error: IllegalStateException) {
                Log.w(TAG, "Could not send recording control", error)
                message = R.string.recording_control_failed
            } finally {
                if (resuming && !sent) TranscriptionQueue.recordingPaused()
            }
        }
    }

    private fun refreshNotifications() {
        notificationsEnabled = NotificationManagerCompat.from(this).areNotificationsEnabled()
    }

    private fun openNotificationSettings() {
        if (Build.VERSION.SDK_INT >= 26) {
            startActivity(
                Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(
                    Settings.EXTRA_APP_PACKAGE,
                    packageName
                )
            )
        }
    }

    private companion object {
        const val TAG = "MainActivity"
    }
}
