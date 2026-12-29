// 离线推理的本地诊断记录，记录阶段耗时和运行资源信号，输出文件有容量限制。音频和识别文本不写入该日志。

package com.example.hushtape.offline.pipeline

import android.app.ActivityManager
import android.content.Context
import android.os.Debug
import android.os.SystemClock
import android.util.Log
import java.io.File

/** 本地性能记录器，按阶段收集耗时与资源指标，不记录输入音频和识别内容。诊断日志有容量上限。 */
internal class TranscriptionDiagnostics(context: Context) {
    private val file = File(context.noBackupFilesDir, "transcription-performance.log")
    suspend fun <T> measure(stage: String, block: suspend () -> T): T {
        // 单调时钟与 CPU 计时分别反映实际等待时间和计算消耗。
        val started = SystemClock.elapsedRealtime()
        val cpuStarted = android.os.Process.getElapsedCpuTime()
        try {
            return block()
        } finally {
            // 在 finally 中采集阶段结束时的进程和内存快照，中断的阶段也留下耗时记录。
            val process = ActivityManager.RunningAppProcessInfo()
            ActivityManager.getMyMemoryState(process)
            val memory = Debug.MemoryInfo().also(Debug::getMemoryInfo)
            val line =
                "uptime=${SystemClock.elapsedRealtime()} stage=$stage elapsedMs=${SystemClock.elapsedRealtime() - started} processCpuMs=${android.os.Process.getElapsedCpuTime()} cpuMs=${android.os.Process.getElapsedCpuTime() - cpuStarted} pssKb=${memory.totalPss} importance=${process.importance}"
            Log.i("TranscriptionPerformance", line)
            try {
                // 日志超过容量阈值后从本次记录重新开始，诊断写入失败不改变推理结果。
                if (file.length() > 512_000) file.writeText("")
                file.appendText(line + "\n")
            } catch (_: java.io.IOException) { /* Diagnostics must not fail inference. */
            }
        }
    }
}
