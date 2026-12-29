package com.example.hushtape.offline

import android.content.SharedPreferences
import android.util.Log
import java.util.UUID
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

/** 只保存任务和自动转写偏好。进程内的麦克风占用与服务连接不跨启动恢复。 */
internal class TranscriptionQueueStore(private val prefs: SharedPreferences) {

    fun load(): TranscriptionQueueState {
        val settings = TranscriptionQueueState(
            automatic = prefs.getBoolean("automatic", false),
            askAboutAutomatic = !prefs.contains("automatic")
        )
        return try {
            val data = JSONArray(prefs.getString("jobs", "[]"))
            val jobs = List(data.length()) { index ->
                val item = data.getJSONObject(index)
                TranscriptionJob(
                    recordingId = item.getString("recordingId"),
                    // token 同时用作检查点目录名，只接受 UUID。
                    token = UUID.fromString(item.getString("token")).toString(),
                    status = TranscriptionStatus.valueOf(item.getString("status")),
                    processedMillis = item.optLong("processedMillis"),
                    failureReason = item.optString("failureReason").takeUnless { it.isBlank() || it == "null" },
                    pausedByRecording = item.optBoolean("pausedByRecording")
                )
            }
            settings.copy(jobs = jobs).recoverInterrupted()
        } catch (error: Exception) {
            if (error !is JSONException && error !is IllegalArgumentException) throw error
            Log.e("TranscriptionQueue", "Cannot read transcription queue", error)
            // 禁止空队列覆盖损坏但仍可能恢复的记录。
            settings.copy(storageFailed = true)
        }
    }

    fun saveAutomatic(enabled: Boolean) = prefs.edit().putBoolean("automatic", enabled).commit()

    fun saveJobs(jobs: List<TranscriptionJob>): Boolean {
        val data = JSONArray()
        for (job in jobs) {
            data.put(JSONObject()
                .put("recordingId", job.recordingId)
                .put("token", job.token)
                .put("status", job.status.name)
                .put("processedMillis", job.processedMillis)
                .put("failureReason", job.failureReason ?: JSONObject.NULL)
                .put("pausedByRecording", job.pausedByRecording))
        }
        return prefs.edit().putString("jobs", data.toString()).commit()
    }
}
