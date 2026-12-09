package com.example.hushtape.offline

import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.IOException

internal data class WindowResult(val speech: List<SpeechSegment>, val diarization: DiarizedWindow)

/** Store only completed windows. Replaying these records reconstructs speaker matching after preemption. */
internal class TranscriptionCheckpoint(private val directory: File) {
    data class Profile(val selected: AsrModel, val options: TranscriptionOptions)

    fun profile(selection: AsrModel, preferences: (AsrModel) -> TranscriptionOptions): Profile {
        createDirectory()
        val saved = File(directory, "profile-v1")
        if (saved.isFile) {
            val values = saved.readLines()
            val model = AsrModel.fromId(values.getOrNull(0)) ?: throw IOException("Invalid checkpoint model")
            if (values.getOrNull(1) != model.version) throw IOException("Checkpoint model version is no longer installed")
            val options = parseOptions(values.getOrNull(2).orEmpty())
            if (options.language !in model.languageOptions) throw IOException("Invalid checkpoint model language")
            return Profile(model, options)
        }
        val legacy = File(directory, "model")
        val model = if (legacy.isFile) AsrModel.fromId(legacy.readText()) ?: throw IOException("Invalid checkpoint model") else selection
        val oldOptions = File(directory, "options")
        val effective = when {
            oldOptions.isFile -> parseOptions(oldOptions.readText())
            legacy.isFile -> TranscriptionOptions.Legacy
            else -> preferences(model)
        }
        val options = if (effective.language in model.languageOptions) effective else effective.copy(language = TranscriptionLanguage.Auto)
        atomic(saved) {
            it.write("${model.id}\n${model.version}\n${options.language.code},${options.vad},${options.speakers}".toByteArray())
        }
        return Profile(model, options)
    }

    private fun parseOptions(content: String): TranscriptionOptions {
        val values = content.split(',')
        val language = TranscriptionLanguage.entries.firstOrNull { it.code == values.firstOrNull() }
        val enabled = values.getOrNull(1)?.toBooleanStrictOrNull()
        if (language == null || enabled == null) throw IOException("Invalid checkpoint options")
        return TranscriptionOptions(language, enabled, values.getOrNull(2)?.toBooleanStrictOrNull() ?: true)
    }

    fun read(window: PcmWindow): WindowResult? {
        val file = windowFile(window)
        if (!file.isFile) return null
        return try {
            DataInputStream(file.inputStream().buffered()).use { input ->
                if (input.readInt() != VERSION || input.readLong() != window.coreEnd) return null
                val speech = List(input.count(4096)) {
                    SpeechSegment(input.readLong(), input.readLong(), input.readUTF())
                }
                val speakers = List(input.count(4096)) {
                    SpeakerSegment(input.readLong(), input.readLong(), input.readInt())
                }
                val voices = List(input.count(256)) {
                    val speaker = input.readInt()
                    speaker to FloatArray(input.count(4096)) { input.readFloat() }
                }.toMap()
                WindowResult(speech, DiarizedWindow(speakers, voices))
            }
        } catch (_: IOException) {
            null
        }
    }

    fun write(window: PcmWindow, result: WindowResult) {
        createDirectory()
        atomic(windowFile(window)) { stream ->
            val output = DataOutputStream(stream.buffered())
            output.writeInt(VERSION)
            output.writeLong(window.coreEnd)
            output.writeInt(result.speech.size)
            for (segment in result.speech) {
                output.writeLong(segment.startMillis)
                output.writeLong(segment.endMillis)
                output.writeUTF(segment.text)
            }
            output.writeInt(result.diarization.segments.size)
            for (segment in result.diarization.segments) {
                output.writeLong(segment.startMillis)
                output.writeLong(segment.endMillis)
                output.writeInt(segment.speaker)
            }
            output.writeInt(result.diarization.voices.size)
            for ((speaker, voice) in result.diarization.voices) {
                output.writeInt(speaker)
                output.writeInt(voice.size)
                voice.forEach(output::writeFloat)
            }
            output.flush()
        }
    }

    private fun windowFile(window: PcmWindow) = File(directory, "${window.coreStart}.chunk")

    private fun createDirectory() {
        if (!directory.isDirectory && !directory.mkdirs()) throw IOException("Cannot create checkpoint directory")
    }

    private fun atomic(file: File, write: (FileOutputStream) -> Unit) {
        val pending = File(directory, "${file.name}.part")
        try {
            FileOutputStream(pending).use { write(it); it.fd.sync() }
            if (!pending.renameTo(file)) throw IOException("Cannot publish transcription checkpoint")
        } finally {
            pending.delete()
        }
    }

    private fun DataInputStream.count(limit: Int): Int = readInt().also {
        if (it !in 0..limit) throw IOException("Invalid checkpoint count")
    }

    private companion object { const val VERSION = 1 }
}
