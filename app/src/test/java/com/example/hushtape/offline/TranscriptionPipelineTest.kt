package com.example.hushtape.offline

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TranscriptionPipelineTest {
    @Test fun suppressesRegularCaptionLoopButKeepsShortRepetitionsAndSpeakerChanges() {
        val repeated = (0..6).map {
            Caption(649_000L + it * 2_000L, 651_000L + it * 2_000L, null, "我會把這次的權力提升")
        }
        val following = Caption(667_000, 670_000, null, "下一句")
        assertEquals(listOf(repeated.first(), following), suppressCaptionLoops(repeated + following))
        assertEquals(repeated.take(2), suppressCaptionLoops(repeated.take(2)))
        val twoSpeakers = repeated.mapIndexed { index, caption -> caption.copy(speaker = index % 2) }
        assertEquals(twoSpeakers, suppressCaptionLoops(twoSpeakers))
    }

    @Test fun suppressesShortAndUnevenLoopsFromDeviceTranscript() {
        val short = (0..2).map {
            Caption(357_108L + it * 1_000, 358_108L + it * 1_000, null, "(好,那我先走了)")
        }
        val unevenTimes = listOf(1_619_836L, 1_621_836L, 1_622_836L, 1_624_836L, 1_626_836L, 1_628_194L)
        val uneven = unevenTimes.zipWithNext { start, end -> Caption(start, end, null, "(我現在要去找個老闆)") }
        assertEquals(listOf(short.first(), uneven.first()), suppressCaptionLoops(short + uneven))
        assertEquals("", cleanTranscriptText("(字幕製作:貝爾)"))
        assertEquals("我負責字幕製作", cleanTranscriptText("我負責字幕製作"))
    }

    @Test fun croppedSpeechKeepsOriginalTimesAndClampsEdges() {
        assertEquals(listOf(VoiceRange(0, 40000), VoiceRange(72000, 96000)),
            paddedVoiceRanges(listOf(VoiceRange(8000, 16000), VoiceRange(24000, 32000), VoiceRange(80000, 88000)), 96000))
        assertEquals(listOf(SpeechSegment(2000, 3000, "hello")),
            restoreSpeechTimes(listOf(SpeechSegment(-50, 2000, "hello")), VoiceRange(32000, 48000)))
        assertEquals(emptyList<VoiceRange>(), paddedVoiceRanges(emptyList(), 100))
    }
    @Test fun oldCheckpointKeepsSpeakerSettingAndNewOptionsArePinned() {
        val directory = java.nio.file.Files.createTempDirectory("options").toFile()
        try {
            java.io.File(directory, "options").writeText("zh,true")
            assertTrue(TranscriptionCheckpoint(directory).profile(AsrModel.Base) { TranscriptionOptions.Legacy }.options.speakers)
            java.io.File(directory, "options").delete()
            java.io.File(directory, "profile-v1").delete()
            val selected = TranscriptionOptions(TranscriptionLanguage.Chinese, true, false)
            assertEquals(selected, TranscriptionCheckpoint(directory).profile(AsrModel.Base) { selected }.options)
            assertEquals(selected, TranscriptionCheckpoint(directory).profile(AsrModel.Base) { TranscriptionOptions.Legacy }.options)
        } finally { directory.deleteRecursively() }
    }

    @Test
    fun voiceActivityFiltersSilentCuesWithoutMovingTimestamps() {
        val silent = SpeechSegment(0, 500, "noise")
        val spoken = SpeechSegment(850, 1700, "你好")
        val tail = SpeechSegment(2300, 2900, "noise")
        assertEquals(listOf(spoken), keepSpeechSegments(listOf(silent, spoken, tail), listOf(VoiceRange(16_000, 28_800))))
        assertEquals(emptyList<SpeechSegment>(), keepSpeechSegments(listOf(spoken), emptyList()))
    }

    @Test
    fun discardsBlankAudioMarkersAndKeepsSpeech() {
        val timeline = TimelineBuilder()
        timeline.append(PcmWindow(0, 0, 48_000, FloatArray(48_000)), listOf(
            SpeechSegment(0, 1_000, " [BLANK_AUDIO] [blank_audio] "),
            SpeechSegment(1_000, 2_000, " [BLANK_AUDIO] 你好 "),
        ), DiarizedWindow(emptyList(), emptyMap()))
        assertEquals(listOf(Caption(1_000, 2_000, null, "你好")), timeline.build().captions)
        assertEquals("", cleanTranscriptText(" [BLANK_AUDIO]\n[blank_audio] "))
    }

    @Test
    fun convertsOneSecondOf44100HzTo16000SamplesWithoutLosingPhase() = runBlocking {
        var emitted = 0
        val converter = MonoResampler(44_100) {
            assertEquals(0.25f, it, 0.000001f)
            emitted++
        }
        repeat(39_999) { converter.push(0.25f) }
        repeat(4_101) { converter.push(0.25f) }
        converter.finish()
        assertEquals(16_000, emitted)
    }

    @Test
    fun windowsRetainContextButTheirCoresCoverInputExactlyOnce() = runBlocking {
        val windows = mutableListOf<PcmWindow>()
        val chunks = PcmWindows(24, 2) { windows += it }
        repeat(58) { chunks.push(it.toFloat()) }
        chunks.finish()
        assertEquals(listOf(0L to 24L, 24L to 48L, 48L to 58L), windows.map { it.coreStart to it.coreEnd })
        assertEquals(listOf(0L, 22L, 46L), windows.map { it.start })
        assertEquals(listOf(26, 28, 12), windows.map { it.samples.size })
        windows.forEach { window ->
            assertEquals((window.start until window.start + window.samples.size).map(Long::toFloat), window.samples.toList())
        }
    }

    @Test
    fun timingAndSpeakerIdentitySurviveSwappedLocalLabelsAndSilence() {
        val timeline = TimelineBuilder()
        fun window(start: Int, core: Int, finish: Int, length: Int) =
            PcmWindow(start * 16_000L, core * 16_000L, finish * 16_000L, FloatArray(length * 16_000))
        val alice = floatArrayOf(1f, 0f)
        val bob = floatArrayOf(0f, 1f)
        timeline.append(window(0, 0, 24, 26), listOf(SpeechSegment(21_000, 23_000, "first")),
            DiarizedWindow(listOf(SpeakerSegment(20_000, 26_000, 0)), mapOf(0 to alice)))
        timeline.append(window(22, 24, 48, 28), listOf(
            SpeechSegment(0, 2_000, "first"), SpeechSegment(5_000, 6_000, "second"), SpeechSegment(8_000, 9_000, "third")),
            DiarizedWindow(listOf(SpeakerSegment(0, 6_500, 1), SpeakerSegment(7_000, 10_000, 0)), mapOf(1 to alice, 0 to bob)))
        timeline.append(window(46, 48, 72, 28), emptyList(), DiarizedWindow(emptyList(), emptyMap()))
        timeline.append(window(70, 72, 80, 10), listOf(SpeechSegment(4_000, 7_000, "fourth")),
            DiarizedWindow(listOf(SpeakerSegment(4_000, 7_000, 4)), mapOf(4 to alice)))

        val result = timeline.build()
        assertEquals(listOf(21_000L, 27_000L, 30_000L, 74_000L), result.captions.map(Caption::startMillis))
        assertEquals(listOf(0, 0, 1, 0), result.captions.map(Caption::speaker))
        assertTrue(result.speakers.none { it.endMillis <= it.startMillis })
    }
}
