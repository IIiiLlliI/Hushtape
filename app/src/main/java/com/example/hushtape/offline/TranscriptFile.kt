package com.example.hushtape.offline

import android.util.JsonReader
import android.util.JsonWriter
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.io.IOException

internal fun writeTranscriptDocument(file: File, document: TranscriptDocument) {
    FileOutputStream(file).use { stream ->
        JsonWriter(stream.writer(Charsets.UTF_8)).use { json ->
            json.beginObject().name("version").value(2)
            json.name("reviewSpeakers").value(document.reviewSpeakers)
            json.name("speakerNames").beginObject()
            for ((speaker, name) in document.names) json.name(speaker.toString()).value(name)
            json.endObject()
            json.name("speakers").beginArray()
            for (segment in document.timeline.speakers) {
                json.beginObject().name("startMs").value(segment.startMillis).name("endMs").value(segment.endMillis)
                    .name("speaker").value(segment.speaker).endObject()
            }
            json.endArray().name("captions").beginArray()
            for (caption in document.timeline.captions) {
                json.beginObject().name("startMs").value(caption.startMillis).name("endMs").value(caption.endMillis)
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
    val names = root.optJSONObject("speakerNames")?.let { table ->
        table.keys().asSequence().mapNotNull { key -> key.toIntOrNull()?.let { it to table.getString(key) } }.toMap()
    }.orEmpty()
    TranscriptDocument(TranscriptTimeline(suppressCaptionLoops(captions), segments), names, root.optBoolean("reviewSpeakers"))
} catch (error: JSONException) {
    throw IOException("Invalid transcript", error)
}

private fun JSONArray.objects() = (0 until length()).asSequence().map(::getJSONObject)

/** The history reads only enough caption text to fill the preview. */
internal fun readTimelineText(file: File, limit: Int = Int.MAX_VALUE): String =
    JsonReader(file.bufferedReader()).use { json ->
        json.beginObject()
        while (json.hasNext()) {
            if (json.nextName() != "captions") {
                json.skipValue()
                continue
            }
            return@use buildString {
                json.beginArray()
                while (length < limit && json.hasNext()) {
                    json.beginObject()
                    while (json.hasNext()) {
                        if (json.nextName() == "text") {
                            val text = cleanTranscriptText(json.nextString())
                            if (text.isNotEmpty() && length < limit) {
                                if (isNotEmpty()) append('\n')
                                append(text.take(limit - length))
                            }
                        } else {
                            json.skipValue()
                        }
                    }
                    json.endObject()
                }
            }
        }
        ""
    }
