package com.example.hushtape.offline

import android.util.Log
import androidx.test.core.app.ActivityScenario
import com.example.hushtape.MainActivity
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.example.hushtape.export.ExportFormat
import com.example.hushtape.export.planExport
import com.example.hushtape.export.snapshotSource
import com.example.hushtape.export.writeExport
import com.example.hushtape.recording.RecordingRuntime
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/** Run against the isolated modelcheck package with verified files copied into files/task18. */
@RunWith(AndroidJUnit4::class)
class ExpandedModelsDeviceTest {
    @Test fun installAndTranscribeSavedAudioUsingAllThreeEngines() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val fixtures = File(context.filesDir, "task18")
        assumeTrue(context.packageName.endsWith(".modelcheck") && fixtures.isDirectory)
        val models = OfflineModels(context)
        assertTrue(models.supported)
        assertEquals(AsrModel.Base, models.selected())
        assertEquals(8, AsrModel.entries.size)
        RecordingRuntime.prepare(context)
        val recording = withTimeout(10_000) { RecordingRuntime.state.first { it.ready } }
            .recordings.single { it.id == "task18.m4a" }
        val engines = listOf(AsrModel.ZipformerSmall, AsrModel.FireRedAsr2, AsrModel.SenseVoiceSmall)
        for (model in engines) {
            val directory = File(fixtures, model.id)
            try {
                assertFalse(models.available(model))
                models.download(model, open = { url ->
                    File(directory, url.substringBefore('?').substringAfterLast('/')).inputStream()
                }) { }
                assertTrue(models.available(model))
                models.select(model)
                models.setTranscriptionOptions(TranscriptionOptions(TranscriptionLanguage.Auto, true, true), model)
                val cache = File(context.cacheDir, "task18-${model.id}")
                // Simulate a resume after switching preference before the worker starts.
                TranscriptionCheckpoint(cache).profile(model, models::transcriptionOptions)
                models.select(AsrModel.Base)
                val timeline = TranscriptionPipeline(context).run(recording.id, cache)
                assertEquals(model, TranscriptionCheckpoint(cache).profile(AsrModel.Base, models::transcriptionOptions).selected)
                assertTrue("${model.id}: ${timeline.captions}", timeline.captions.size >= 2)
                assertTrue(timeline.captions.zipWithNext().all { (a, b) -> a.startMillis <= b.startMillis })
                assertTrue(timeline.captions.all { it.endMillis > it.startMillis && it.endMillis <= recording.durationMillis })
                assertTrue(timeline.captions.any { it.startMillis in 0..1500 })
                assertTrue(timeline.captions.any { it.startMillis > 10_000 })
                assertTrue(timeline.captions.any { it.speaker != null })
                val formats = setOf(ExportFormat.SRT)
                val source = snapshotSource(recording, formats)
                assertEquals(timeline.captions.map { it.startMillis }, source.captions.map { it.startMillis })
                val srt = File(context.cacheDir, "task18.srt")
                writeExport(planExport(listOf(source), formats, "probe"), srt, { "Speaker $it" }) {}
                assertEquals(source.captions.size, srt.readLines().count { " --> " in it })
                Log.i("HushtapeTask18", "${model.id}: ${source.captions.map { it.startMillis to it.speaker }}")
                models.select(model)
                models.delete(model)
                assertEquals(AsrModel.Base, models.selected())
                assertFalse(models.available(model))
            } finally {
                if (models.available(model)) models.delete(model)
            }
        }
    }

    @Test fun recordingReservationPreservesThePinnedRecognizer(): Unit = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val fixtures = File(context.filesDir, "task18/ZipformerSmall")
        assumeTrue(context.packageName.endsWith(".modelcheck") && fixtures.isDirectory)
        val models = OfflineModels(context)
        val model = AsrModel.ZipformerSmall
        val id = "task18.m4a"
        models.download(model, open = { url ->
            File(fixtures, url.substringBefore('?').substringAfterLast('/')).inputStream()
        }) {}
        models.select(model)
        models.setTranscriptionOptions(TranscriptionOptions(TranscriptionLanguage.Auto, true), model)
        try {
            ActivityScenario.launch(MainActivity::class.java).use { scenario ->
                withTimeout(15_000) { RecordingRuntime.state.first { it.ready } }
                scenario.onActivity { TranscriptionQueue.enqueue(id) }
                val running = withTimeout(30_000) {
                    TranscriptionQueue.state.first { it.jobs.any { job -> job.recordingId == id && job.status == TranscriptionStatus.Running } }
                        .jobs.first { it.recordingId == id }
                }
                val cache = File(context.noBackupFilesDir, "transcription-work/${running.token}")
                withTimeout(15_000) { while (!File(cache, "profile-v1").isFile) delay(15) }
                val reservation = withContext(Dispatchers.Main) { checkNotNull(TranscriptionQueue.reserveMicrophone()) }
                try {
                    val held = TranscriptionQueue.state.value.jobs.single { it.token == running.token }
                    assertEquals(TranscriptionStatus.Paused, held.status)
                    assertTrue(held.pausedByRecording)
                    models.select(AsrModel.Base)
                    assertEquals(model, TranscriptionCheckpoint(cache).profile(AsrModel.Base, models::transcriptionOptions).selected)
                } finally {
                    withContext(Dispatchers.Main) { TranscriptionQueue.finishRecording(reservation) }
                }
                val resumed = withTimeout(90_000) {
                    TranscriptionQueue.state.first { state ->
                        state.jobs.any { it.token == running.token && it.status in setOf(TranscriptionStatus.Done, TranscriptionStatus.Failed) }
                    }.jobs.single { it.token == running.token }
                }
                assertEquals(resumed.failureReason, TranscriptionStatus.Done, resumed.status)
                assertEquals(AsrModel.Base, models.selected())
                Log.i("HushtapeTask18", "Queue resumed the held token after model preference changed")
            }
        } finally {
            withContext(Dispatchers.Main) { TranscriptionQueue.cancel(id) }
            if (models.available(model)) models.delete(model)
        }
    }

}
