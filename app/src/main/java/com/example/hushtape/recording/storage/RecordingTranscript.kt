package com.example.hushtape.recording.storage

import com.example.hushtape.offline.pipeline.TranscriptDocument
import com.example.hushtape.offline.pipeline.readTranscriptDocument

/** 有时间轴的字幕优先，旧录音仅有纯文本文件。缺失时交给调用方决定如何展示。 */
internal data class RecordingTranscript(val document: TranscriptDocument? = null, val legacy: String? = null)

internal fun SavedRecording.readTranscript(): RecordingTranscript? = when {
    timelineFile.isFile -> RecordingTranscript(document = readTranscriptDocument(timelineFile))
    transcriptFile.isFile -> RecordingTranscript(legacy = transcriptFile.readText())
    else -> null
}
