// 使用准备脚本生成的测试资源验证内置模型，包含可选权重以及关闭网络后的推理检查。

package com.example.hushtape.offline

import android.provider.Settings
import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.example.hushtape.offline.models.AsrModel
import com.example.hushtape.offline.pipeline.SpeakerSegment
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith

/** 设备端离线模型检查，覆盖随包文件与已验证的可选模型。 */
@RunWith(AndroidJUnit4::class)
class OfflineModelsDeviceTest {
    /** 断网条件下从安装包解析模型并执行推理。 */
    @Test
    fun bundledModelsResolveAndRunWithRadiosOff() = runBlocking {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val target = instrumentation.targetContext
        val testAssets = instrumentation.context.assets
        val models = OfflineModels(target)
        assumeTrue(models.supported && testAssets.list("")?.contains("sample.pcm") == true)
        assertEquals(
            1,
            Settings.Global.getInt(target.contentResolver, Settings.Global.AIRPLANE_MODE_ON, 0)
        )
        assertEquals(0, Settings.Global.getInt(target.contentResolver, Settings.Global.WIFI_ON, 0))
        val raw = testAssets.open("sample.pcm").use { it.readBytes() }
        val bytes = ByteBuffer.wrap(raw).order(ByteOrder.LITTLE_ENDIAN)
        val samples = FloatArray(raw.size / 2) { bytes.short / 32768f }
        val speech =
            OfflineInference.transcribe(models.transcriptionModel().files.single(), samples)
        assertTrue(speech.any { it.endMillis > it.startMillis && it.text.any { char -> char in '\u4e00'..'\u9fff' } })
        val (segmentation, embedding) = models.speakerModels()
        val speakers = OfflineInference.diarize(segmentation, embedding, samples)
        assertEquals(2, speakers.map(SpeakerSegment::speaker).distinct().size)
        assertTrue(speakers.all { it.endMillis > it.startMillis })
        Log.i("HushtapeOfflineTest", "${speech.size} timestamped speech segments, $speakers")
        Unit
    }

    /** 可选模型必须校验通过后才能成为当前选择。 */
    @Test
    fun selectVerifiedOptionalModel() = runBlocking {
        val target = InstrumentationRegistry.getInstrumentation().targetContext
        val models = OfflineModels(target)
        assumeTrue(models.supported && models.available(AsrModel.Small))
        try {
            models.select(AsrModel.Small)
            assertEquals(AsrModel.Small, OfflineModels(target).selected())
            assertEquals("small.bin", models.transcriptionModel().files.single().name)
        } finally {
            models.select(AsrModel.Base)
        }
    }
}
