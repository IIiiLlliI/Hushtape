// 结构化字幕的读写边界。时间、说话人标签和重转写核对状态一起序列化；旧版结构化字幕仍可打开。
// 提交临时文件的职责由 RecordingStore 完成，便于在发布前检查取消。

package com.example.hushtape.offline.pipeline

import android.util.JsonWriter
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

/** 序列化结构化字幕。时间轴、说话人名称与校对状态由同一文档提交。 */
internal fun writeTranscriptDocument(file: File, document: TranscriptDocument) {
    FileOutputStream(file).use { stream ->
        JsonWriter(stream.writer(Charsets.UTF_8)).use { json ->
            // 版本 2 把标签、显示姓名和核对状态一起写入。时间字段用毫秒，供详情、搜索和 SRT 共用。
            json.beginObject().name("version").value(2)
            json.name("reviewSpeakers").value(document.reviewSpeakers)
            json.name("speakerNames").beginObject()
            for ((speaker, name) in document.names) json.name(speaker.toString()).value(name)
            json.endObject()
            json.name("speakers").beginArray()
            for (segment in document.timeline.speakers) {
                json.beginObject().name("startMs").value(segment.startMillis).name("endMs")
                    .value(segment.endMillis)
                    .name("speaker").value(segment.speaker).endObject()
            }
            json.endArray().name("captions").beginArray()
            for (caption in document.timeline.captions) {
                json.beginObject().name("startMs").value(caption.startMillis).name("endMs")
                    .value(caption.endMillis)
                    .name("speaker")
                if (caption.speaker == null) json.nullValue() else json.value(caption.speaker)
                json.name("text").value(caption.text).endObject()
            }
            json.endArray().endObject()
            json.flush()
            stream.fd.sync()
        }
    }
}

/** 恢复字幕与声纹分段，读取时清理无效文字并兼容缺失的可选字段。 */
internal fun readTranscriptDocument(file: File): TranscriptDocument = try {
    val root = JSONObject(file.readText())
    if (root.getInt("version") !in 1..2) throw IOException("Unsupported transcript version")
    val captions = root.getJSONArray("captions").objects().mapNotNull { item ->
        val start = item.getLong("startMs")
        val end = item.getLong("endMs")
        val text = cleanTranscriptText(item.getString("text"))
        if (start < 0 || end <= start || text.isBlank()) null
        else Caption(start, end, if (item.isNull("speaker")) null else item.getInt("speaker"), text)
    }.sortedBy(Caption::startMillis).toList()
    val segments = root.getJSONArray("speakers").objects().mapNotNull { item ->
        val start = item.getLong("startMs")
        val end = item.getLong("endMs")
        if (start < 0 || end <= start) null else SpeakerSegment(start, end, item.getInt("speaker"))
    }.toList()
    // 旧版结构只有字幕与说话区间，缺少姓名字典时读成空表，减少历史录音迁移成本。
    val names = root.optJSONObject("speakerNames")?.let { table ->
        table.keys().asSequence()
            .mapNotNull { key -> key.toIntOrNull()?.let { it to table.getString(key) } }.toMap()
    }.orEmpty()
    TranscriptDocument(
        TranscriptTimeline(suppressCaptionLoops(captions), segments),
        names,
        root.optBoolean("reviewSpeakers")
    )
} catch (error: JSONException) {
    throw IOException("Invalid transcript", error)
}

private fun JSONArray.objects() = (0 until length()).asSequence().map(::getJSONObject)
