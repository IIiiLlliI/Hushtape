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
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.withResumed
import com.example.hushtape.recording.RecordingPhase
import com.example.hushtape.recording.RecordingRuntime
import com.example.hushtape.recording.RecordingApp
import com.example.hushtape.recording.RecordingControlsActions
import com.example.hushtape.recording.RecordingPlayback
import com.example.hushtape.recording.RecordingService
import com.example.hushtape.offline.TranscriptionQueue
import com.example.hushtape.ui.theme.HushtapeTheme
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    private var message by mutableIntStateOf(0)
    private var notificationsEnabled by mutableStateOf(true)
    private var recordingScreenVisible by mutableStateOf(false)
    private val playback = RecordingPlayback(
        loadPosition = { id -> getSharedPreferences("playback_positions", MODE_PRIVATE).getLong(id, 0L) },
        savePosition = { id, position -> getSharedPreferences("playback_positions", MODE_PRIVATE).edit().putLong(id, position).apply() },
    )
    private var recordingRequest = false

    private val microphonePermission = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) {
            prepareToRecord()
        } else {
            message = R.string.recording_permission_denied
        }
    }

    private val notificationPermission = registerForActivityResult(ActivityResultContracts.RequestPermission()) {
        refreshNotifications()
        startWhenVisible()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        RecordingRuntime.prepare(this)
        TranscriptionQueue.initialize(this)
        setContent {
            val recording by RecordingRuntime.state.collectAsState()
            HushtapeTheme {
                RecordingApp(
                    state = recording,
                    message = message,
                    visible = recordingScreenVisible,
                    notificationsEnabled = notificationsEnabled,
                    playback = playback,
                    recordingActions = RecordingControlsActions(
                        start = ::requestRecording,
                        pause = { sendControl(RecordingService.ACTION_PAUSE) },
                        resume = { sendControl(RecordingService.ACTION_RESUME) },
                        end = { sendControl(RecordingService.ACTION_STOP) },
                    ),
                    onNotificationSettings = ::openNotificationSettings,
                )
                com.example.hushtape.ui.BackgroundRecordingPrompt {
                    startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                        android.net.Uri.parse("package:$packageName")))
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        refreshNotifications()
        RecordingRuntime.prepare(this, retryStorageFailure = true)
        TranscriptionQueue.resumeFromVisibleScreen()
    }

    override fun onStart() {
        super.onStart()
        recordingScreenVisible = true
    }

    override fun onStop() {
        if (isFinishing && RecordingRuntime.state.value.phase == RecordingPhase.RECORDING) sendControl(RecordingService.ACTION_PAUSE)
        recordingScreenVisible = false
        playback.pause()
        super.onStop()
    }

    override fun onDestroy() {
        playback.close()
        super.onDestroy()
    }

    private fun requestRecording() {
        message = 0
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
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
                    ContextCompat.checkSelfPermission(this@MainActivity, Manifest.permission.POST_NOTIFICATIONS) !=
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

    private fun startWhenVisible() {
        lifecycleScope.launch { lifecycle.withResumed { startRecording() } }
    }

    private fun startRecording() {
        if (recordingRequest || RecordingRuntime.state.value.phase != RecordingPhase.IDLE) return
        recordingRequest = true
        playback.pause()
        RecordingRuntime.update { it.copy(phase = RecordingPhase.STARTING, notice = null) }
        lifecycleScope.launch {
            var reservation: String? = null
            var submitted = false
            try {
                reservation = TranscriptionQueue.reserveMicrophone() ?: return@launch
                if (lifecycle.currentState != Lifecycle.State.RESUMED) return@launch
                ContextCompat.startForegroundService(this@MainActivity,
                    RecordingService.command(this@MainActivity, RecordingService.ACTION_START, reservation))
                submitted = true
                TranscriptionQueue.resumeFromVisibleScreen()
            } catch (error: kotlinx.coroutines.CancellationException) {
                throw error
            } catch (error: RuntimeException) {
                Log.w(TAG, "Could not start recording service", error)
                message = R.string.recording_microphone_unavailable
            } finally {
                if (!submitted) {
                    TranscriptionQueue.finishRecording(reservation)
                    RecordingRuntime.update {
                        if (it.phase == RecordingPhase.STARTING && it.sessionId == null) it.copy(phase = RecordingPhase.IDLE) else it
                    }
                }
                recordingRequest = false
            }
        }
    }

    private fun sendControl(action: String) {
        val sessionId = RecordingRuntime.state.value.sessionId ?: return
        message = 0
        if (action == RecordingService.ACTION_RESUME) {
            playback.pause()
            TranscriptionQueue.holdForRecording()
        }
        try {
            startService(RecordingService.command(this, action, sessionId))
        } catch (error: IllegalStateException) {
            Log.w(TAG, "Could not send recording control", error)
            message = R.string.recording_control_failed
        }
    }

    private fun refreshNotifications() {
        notificationsEnabled = NotificationManagerCompat.from(this).areNotificationsEnabled()
    }

    private fun openNotificationSettings() {
        if (Build.VERSION.SDK_INT >= 26) {
            startActivity(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, packageName))
        }
    }

    private companion object {
        const val TAG = "MainActivity"
    }
}
