// 核对多引擎目录、选项及旧记录兼容所需的契约；JVM 用例侧重配置和时间映射边界。

package com.example.hushtape.offline

import com.example.hushtape.offline.models.AsrModel
import com.example.hushtape.offline.models.ModelArtifact
import com.example.hushtape.offline.models.TranscriptionLanguage
import com.example.hushtape.offline.models.TranscriptionOptions
import com.example.hushtape.offline.models.VerifiedModelBundle
import com.example.hushtape.offline.pipeline.TranscriptionCheckpoint
import java.io.File
import java.io.IOException
import java.security.MessageDigest
import java.util.concurrent.CancellationException
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/** 覆盖模型套件发布、任务配置固定与录音抢占后的恢复顺序。 */
class AsrModelIntegrationTest {
    @get:Rule
    val folder = TemporaryFolder()

    /** 部分文件就绪时模型不可选，重试完成后整套文件同时可见。 */
    @Test
    fun partialSuiteCannotBeSelectedAndRetryPublishesAllFiles() {
        val a = artifact("model.onnx", "weights")
        val b = artifact("tokens.txt", "tokens")
        val dir = File(folder.root, "model")
        val bundle = VerifiedModelBundle(dir, listOf(a, b))
        assertThrows(IOException::class.java) {
            bundle.install({ if (it == a) "weights".byteInputStream() else "broken".byteInputStream() })
        }
        assertFalse(dir.exists())
        assertFalse(bundle.available())
        assertNull(bundle.resolve())
        assertTrue(folder.root.listFiles()!!.isEmpty())

        val progress = mutableListOf<Long>()
        bundle.install(
            { if (it == a) "weights".byteInputStream() else "tokens".byteInputStream() },
            progress = progress::add
        )
        assertEquals(listOf(a.size, a.size + b.size), progress)
        assertEquals(listOf(a.name, b.name), bundle.resolve()!!.map(File::getName))
        assertTrue(File(dir, b.name).delete())
        assertFalse(bundle.available())
        assertThrows(CancellationException::class.java) {
            bundle.install(
                { error("cancelled before download") },
                { throw CancellationException() })
        }
        assertNull(bundle.resolve())
        bundle.install({ if (it == a) "weights".byteInputStream() else "tokens".byteInputStream() })
        assertTrue(bundle.available())
        assertTrue(bundle.delete())
        assertFalse(bundle.available())
    }

    /** 检查点恢复沿用原引擎、版本和语言，并兼容旧模型标识。 */
    @Test
    fun checkpointPinsEngineRevisionAndLanguageAndReadsLegacyModel() {
        val directory = folder.newFolder()
        val checkpoint = TranscriptionCheckpoint(directory)
        val first = TranscriptionOptions(TranscriptionLanguage.Cantonese, true, true)
        assertEquals(first, checkpoint.profile(AsrModel.SenseVoiceSmall) { first }.options)
        val reopened =
            checkpoint.profile(AsrModel.FireRedAsr2) { error("must not read new preferences") }
        assertEquals(AsrModel.SenseVoiceSmall, reopened.selected)
        assertEquals(first, reopened.options)
        File(directory, "profile-v1").writeText("SenseVoiceSmall\nunknown-version\nyue,true,true")
        assertThrows(IOException::class.java) { checkpoint.profile(AsrModel.Base) { first } }

        val old = folder.newFolder()
        File(old, "model").writeText("Small")
        File(old, "options").writeText("zh,true,false")
        val migrated = TranscriptionCheckpoint(old).profile(AsrModel.SenseVoiceSmall) { first }
        assertEquals(AsrModel.Small, migrated.selected)
        assertEquals("small.bin", migrated.selected.cacheName)
        assertEquals(TranscriptionLanguage.Chinese, migrated.options.language)
    }

    /** 录音结束后优先恢复被抢占的队首，用户暂停的任务保持原状。 */
    @Test
    fun endingRecordingRestoresOnlyPreemptedHeadBeforeNewJobs() {
        val queue = TranscriptionQueueState(
            jobs = listOf(
                TranscriptionJob(
                    "a",
                    "first",
                    TranscriptionStatus.Running,
                    processedMillis = 8_000
                ),
                TranscriptionJob("manual", "manual", TranscriptionStatus.Paused),
                TranscriptionJob("b", "second"),
            )
        )
        val held = queue.holdForRecording()
        assertTrue(held.jobs.first().pausedByRecording)
        val resumed = held.releaseRecordingHold().enqueue("new-audio", "last")
        assertEquals("first", resumed.next!!.token)
        assertEquals(8_000L, resumed.next!!.processedMillis)
        assertEquals(TranscriptionStatus.Paused, resumed.jobs[1].status)
        assertEquals("last", resumed.jobs.last().token)
        assertEquals("first", held.recoverInterrupted().next!!.token)
    }

    private fun artifact(file: String, content: String): ModelArtifact {
        val bytes = content.toByteArray()
        val sha = MessageDigest.getInstance("SHA-256").digest(bytes)
            .joinToString("") { "%02x".format(it.toInt() and 255) }
        return ModelArtifact(file, bytes.size.toLong(), sha)
    }
}
