// 在隔离的 ARM64 测试包中检查三套新增模型，利用预备权重与样本验证离线安装、推理、时间轴和队列协作。

package com.example.hushtape.offline

import android.util.Log
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.example.hushtape.MainActivity
import com.example.hushtape.export.ExportFormat
import com.example.hushtape.export.planExport
import com.example.hushtape.export.snapshotSource
import com.example.hushtape.export.writeExport
import com.example.hushtape.offline.models.AsrModel
import com.example.hushtape.offline.models.TranscriptionLanguage
import com.example.hushtape.offline.models.TranscriptionOptions
import com.example.hushtape.offline.pipeline.TranscriptionCheckpoint
import com.example.hushtape.recording.session.RecordingRuntime
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith

/** 在独立 modelcheck 包中验证扩展模型，测试文件来自 files/task18。 */
@RunWith(AndroidJUnit4::class)
class ExpandedModelsDeviceTest {
    /** 用同一份已保存音频覆盖三种识别后端的安装与推理路径。 */
    @Test
    fun installAndTranscribeSavedAudioUsingAllThreeEngines() = runBlocking {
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
        val engines =
            listOf(AsrModel.ZipformerSmall, AsrModel.FireRedAsr2, AsrModel.SenseVoiceSmall)
        for (model in engines) {
            val directory = File(fixtures, model.id)
            try {
                assertFalse(models.available(model))
                models.download(model, open = { url ->
                    File(directory, url.substringBefore('?').substringAfterLast('/')).inputStream()
                }) { }
                assertTrue(models.available(model))
                models.select(model)
                models.setTranscriptionOptions(
                    TranscriptionOptions(
                        TranscriptionLanguage.Auto,
                        true,
                        true
                    ), model
                )
                val cache = File(context.cacheDir, "task18-${model.id}")
                // 任务启动前切换偏好，模拟恢复时默认模型已变化的场景。
                TranscriptionCheckpoint(cache).profile(model, models::transcriptionOptions)
                models.select(AsrModel.Base)
                val timeline = TranscriptionPipeline(context).run(recording.id, cache)
                // 推理完成后重新读取检查点，确认任务使用了启动时固定的模型。
                assertEquals(
                    model,
                    TranscriptionCheckpoint(cache).profile(
                        AsrModel.Base,
                        models::transcriptionOptions
                    ).selected
                )
                assertTrue("${model.id}: ${timeline.captions}", timeline.captions.size >= 2)
                assertTrue(
                    timeline.captions.zipWithNext()
                        .all { (a, b) -> a.startMillis <= b.startMillis })
                assertTrue(timeline.captions.all { it.endMillis > it.startMillis && it.endMillis <= recording.durationMillis })
                assertTrue(timeline.captions.any { it.startMillis in 0..1500 })
                assertTrue(timeline.captions.any { it.startMillis > 10_000 })
                assertTrue(timeline.captions.any { it.speaker != null })
                // 将已发布字幕重新作为导出输入，逐条核对时间位置，覆盖推理和文件读取的交界。
                val formats = setOf(ExportFormat.SRT)
                val source = snapshotSource(recording, formats)
                assertEquals(
                    timeline.captions.map { it.startMillis },
                    source.captions.map { it.startMillis })
                val srt = File(context.cacheDir, "task18.srt")
                writeExport(planExport(listOf(source), formats, "probe"), srt, { "Speaker $it" }) {}
                assertEquals(source.captions.size, srt.readLines().count { " --> " in it })
                Log.i(
                    "HushtapeTask18",
                    "${model.id}: ${source.captions.map { it.startMillis to it.speaker }}"
                )
                // 删除当前选用的可选模型后，默认项必须回退到可用的内置模型。
                models.select(model)
                models.delete(model)
                assertEquals(AsrModel.Base, models.selected())
                assertFalse(models.available(model))
            } finally {
                if (models.available(model)) models.delete(model)
            }
        }
    }

    /** 录音抢占不应改变待恢复任务的识别器。 */
    @Test
    fun recordingReservationPreservesThePinnedRecognizer(): Unit = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val fixtures = File(context.filesDir, "task18/ZipformerSmall")
        // 仅在独立测试变体中使用设备上的模型夹具，避免修改普通应用的模型偏好。
        assumeTrue(context.packageName.endsWith(".modelcheck") && fixtures.isDirectory)
        val models = OfflineModels(context)
        val model = AsrModel.ZipformerSmall
        val id = "task18.m4a"
        models.download(model, open = { url ->
            File(fixtures, url.substringBefore('?').substringAfterLast('/')).inputStream()
        }) {}
        models.select(model)
        models.setTranscriptionOptions(
            TranscriptionOptions(TranscriptionLanguage.Auto, true),
            model
        )
        try {
            ActivityScenario.launch(MainActivity::class.java).use { scenario ->
                withTimeout(15_000) { RecordingRuntime.state.first { it.ready } }
                scenario.onActivity { TranscriptionQueue.enqueue(id) }
                val running = withTimeout(30_000) {
                    TranscriptionQueue.state.first { it.jobs.any { job -> job.recordingId == id && job.status == TranscriptionStatus.Running } }
                        .jobs.first { it.recordingId == id }
                }
                // 等待执行批次创建检查点后再预留麦克风，确保覆盖运行中抢占路径。
                val cache = File(context.noBackupFilesDir, "transcription-work/${running.token}")
                withTimeout(15_000) { while (!File(cache, "profile-v1").isFile) delay(15) }
                val reservation =
                    withContext(Dispatchers.Main) { checkNotNull(TranscriptionQueue.reserveMicrophone()) }
                try {
                    withContext(Dispatchers.Main) { TranscriptionQueue.holdForRecording() }
                    val held =
                        TranscriptionQueue.state.value.jobs.single { it.token == running.token }
                    assertEquals(TranscriptionStatus.Paused, held.status)
                    assertTrue(held.pausedByRecording)
                    // 暂停期间切换默认模型。恢复依据来自本次任务目录，不能跟随新设置变化。
                    models.select(AsrModel.Base)
                    assertEquals(
                        model,
                        TranscriptionCheckpoint(cache).profile(
                            AsrModel.Base,
                            models::transcriptionOptions
                        ).selected
                    )
                } finally {
                    withContext(Dispatchers.Main) { TranscriptionQueue.finishRecording(reservation) }
                }
                // 释放麦克风后等待队列状态变化，避免把释放请求返回误作任务已恢复。
                val resumed = withTimeout(90_000) {
                    TranscriptionQueue.state.first { state ->
                        state.jobs.any {
                            it.token == running.token && it.status in setOf(
                                TranscriptionStatus.Done,
                                TranscriptionStatus.Failed
                            )
                        }
                    }.jobs.single { it.token == running.token }
                }
                assertEquals(resumed.failureReason, TranscriptionStatus.Done, resumed.status)
                assertEquals(AsrModel.Base, models.selected())
                Log.i(
                    "HushtapeTask18",
                    "Queue resumed the held token after model preference changed"
                )
            }
        } finally {
            withContext(Dispatchers.Main) { TranscriptionQueue.cancel(id) }
            if (models.available(model)) models.delete(model)
        }
    }

}
