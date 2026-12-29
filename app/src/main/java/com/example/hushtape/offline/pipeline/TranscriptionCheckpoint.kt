// 每个执行 token 对应一套本地检查点，保存模型 ID、版本、选项和已完成窗口。
// 窗口写入使用临时文件并同步后发布；读取失败时允许重算窗口，模型配置错误则明确交给队列处理。

package com.example.hushtape.offline.pipeline

import com.example.hushtape.offline.models.AsrModel
import com.example.hushtape.offline.models.TranscriptionLanguage
import com.example.hushtape.offline.models.TranscriptionOptions
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.IOException

/** 单窗推理缓存，窗口时间与全局字幕之间的换算由流水线负责。 */
internal data class WindowResult(val speech: List<SpeechSegment>, val diarization: DiarizedWindow)

/** 每个任务独占检查点目录，执行配置与窗口结果分开存储。只保存完整窗口，恢复时按序重放以重建说话人匹配。 */
internal class TranscriptionCheckpoint(private val directory: File) {
    data class Profile(val selected: AsrModel, val options: TranscriptionOptions)

    /** 恢复已固定的模型版本和识别选项，旧任务缺失字段时按兼容规则补齐。 */
    fun profile(selection: AsrModel, preferences: (AsrModel) -> TranscriptionOptions): Profile {
        createDirectory()
        // Profile 存在任务 token 的根目录。续跑优先用它，用户切模型只影响尚未锁定配置的执行。
        val saved = File(directory, "profile-v1")
        if (saved.isFile) {
            val values = saved.readLines()
            val model = AsrModel.fromId(values.getOrNull(0))
                ?: throw IOException("Invalid checkpoint model")
            if (values.getOrNull(1) != model.version) throw IOException("Checkpoint model version is no longer installed")
            val options = parseOptions(values.getOrNull(2).orEmpty())
            if (options.language !in model.languageOptions) throw IOException("Invalid checkpoint model language")
            return Profile(model, options)
        }
        // 旧版分别保存模型名和选项，新格式同时记录版本。首次读取旧布局时用已有值补齐 profile。
        val legacy = File(directory, "model")
        val model = if (legacy.isFile) AsrModel.fromId(legacy.readText())
            ?: throw IOException("Invalid checkpoint model") else selection
        val oldOptions = File(directory, "options")
        val effective = when {
            oldOptions.isFile -> parseOptions(oldOptions.readText())
            legacy.isFile -> TranscriptionOptions.Legacy
            else -> preferences(model)
        }
        val options =
            if (effective.language in model.languageOptions) effective else effective.copy(language = TranscriptionLanguage.Auto)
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
        return TranscriptionOptions(
            language,
            enabled,
            values.getOrNull(2)?.toBooleanStrictOrNull() ?: true
        )
    }

    /** 读取匹配窗口的缓存，缺失或损坏时交给流水线重新计算。 */
    fun read(window: PcmWindow): WindowResult? {
        val file = windowFile(window)
        if (!file.isFile) return null
        return try {
            DataInputStream(file.inputStream().buffered()).use { input ->
                // 文件格式或窗口范围不匹配时让当前窗口重算；长度上限防止损坏的内容驱动大内存分配。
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

    /**
     * 保存可重放的窗口结果。
     * 二进制布局按版本、窗口终点、字幕、说话区间和声纹的顺序写入。read 必须按相同顺序解析。
     */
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

    /** 同目录写入临时文件，完成同步后再提交，避免中断暴露半份检查点。 */
    private fun atomic(file: File, write: (FileOutputStream) -> Unit) {
        val pending = File(directory, "${file.name}.part")
        try {
            // 写临时文件并同步，再公布正式窗口文件。半途退出时，读取器不会把临时文件当成成功结果。
            FileOutputStream(pending).use { write(it); it.fd.sync() }
            if (!pending.renameTo(file)) throw IOException("Cannot publish transcription checkpoint")
        } finally {
            pending.delete()
        }
    }

    /** 限制反序列化的集合长度，避免损坏的计数字段触发过量分配。 */
    private fun DataInputStream.count(limit: Int): Int = readInt().also {
        if (it !in 0..limit) throw IOException("Invalid checkpoint count")
    }

    private companion object {
        const val VERSION = 1
    }
}
