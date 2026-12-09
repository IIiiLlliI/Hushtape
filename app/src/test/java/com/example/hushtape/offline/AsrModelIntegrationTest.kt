package com.example.hushtape.offline

import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.IOException
import java.security.MessageDigest
import java.util.concurrent.CancellationException

class AsrModelIntegrationTest {
    @get:Rule val folder = TemporaryFolder()

    @Test fun partialSuiteCannotBeSelectedAndRetryPublishesAllFiles() {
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
        bundle.install({ if (it == a) "weights".byteInputStream() else "tokens".byteInputStream() }, progress = progress::add)
        assertEquals(listOf(a.size, a.size + b.size), progress)
        assertEquals(listOf(a.name, b.name), bundle.resolve()!!.map(File::getName))
        assertTrue(File(dir, b.name).delete())
        assertFalse(bundle.available())
        assertThrows(CancellationException::class.java) {
            bundle.install({ error("cancelled before download") }, { throw CancellationException() })
        }
        assertNull(bundle.resolve())
        bundle.install({ if (it == a) "weights".byteInputStream() else "tokens".byteInputStream() })
        assertTrue(bundle.available())
        assertTrue(bundle.delete())
        assertFalse(bundle.available())
    }

    @Test fun checkpointPinsEngineRevisionAndLanguageAndReadsLegacyModel() {
        val directory = folder.newFolder()
        val checkpoint = TranscriptionCheckpoint(directory)
        val first = TranscriptionOptions(TranscriptionLanguage.Cantonese, true, true)
        assertEquals(first, checkpoint.profile(AsrModel.SenseVoiceSmall) { first }.options)
        val reopened = checkpoint.profile(AsrModel.FireRedAsr2) { error("must not read new preferences") }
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

    @Test fun endingRecordingRestoresOnlyPreemptedHeadBeforeNewJobs() {
        val queue = TranscriptionQueueState(jobs = listOf(
            TranscriptionJob("a", "first", TranscriptionStatus.Running, processedMillis = 8_000),
            TranscriptionJob("manual", "manual", TranscriptionStatus.Paused),
            TranscriptionJob("b", "second"),
        ))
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
        val sha = MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it.toInt() and 255) }
        return ModelArtifact(file, bytes.size.toLong(), sha)
    }
}
