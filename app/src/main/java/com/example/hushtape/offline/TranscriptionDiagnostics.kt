package com.example.hushtape.offline

import android.app.ActivityManager
import android.content.Context
import android.os.Debug
import android.os.SystemClock
import android.util.Log
import java.io.File

/** Bounded local diagnostic log; never includes audio or transcript text. */
internal class TranscriptionDiagnostics(context: Context) {
    private val file = File(context.noBackupFilesDir, "transcription-performance.log")
    suspend fun <T> measure(stage: String, block: suspend () -> T): T {
        val started = SystemClock.elapsedRealtime()
        val cpuStarted = android.os.Process.getElapsedCpuTime()
        try { return block() } finally {
            val process = ActivityManager.RunningAppProcessInfo()
            ActivityManager.getMyMemoryState(process)
            val memory = Debug.MemoryInfo().also(Debug::getMemoryInfo)
            val line = "uptime=${SystemClock.elapsedRealtime()} stage=$stage elapsedMs=${SystemClock.elapsedRealtime() - started} processCpuMs=${android.os.Process.getElapsedCpuTime()} cpuMs=${android.os.Process.getElapsedCpuTime() - cpuStarted} pssKb=${memory.totalPss} importance=${process.importance}"
            Log.i("TranscriptionPerformance", line)
            try {
                if (file.length() > 512_000) file.writeText("")
                file.appendText(line + "\n")
            } catch (_: java.io.IOException) { /* Diagnostics must not fail inference. */ }
        }
    }
}
