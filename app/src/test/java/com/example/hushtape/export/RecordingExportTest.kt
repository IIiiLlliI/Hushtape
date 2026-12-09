package com.example.hushtape.export

import com.example.hushtape.offline.Caption
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.util.concurrent.CancellationException
import java.util.zip.ZipFile

class RecordingExportTest {
    @get:Rule val folder = TemporaryFolder()

    @Test
    fun directFormatsKeepNamesTimestampsAndOriginalAudio() {
        val content = byteArrayOf(0, 1, 2, 3)
        val raw = folder.newFile("raw.m4a").apply { writeBytes(content) }
        val source = ExportSource("课堂", raw, listOf(Caption(1_023, 61_504, 4, "第一句\n\n第二句")), mapOf(4 to "小林"))
        val txt = planExport(listOf(source), setOf(ExportFormat.TXT), "archive")
        val txtFile = folder.newFile(txt.name)
        writeExport(txt, txtFile, { "说话人 $it" }) {}
        assertFalse(txt.zip)
        assertEquals("小林：第一句\n第二句\n", txtFile.readText())

        val srt = planExport(listOf(source), setOf(ExportFormat.SRT), "archive")
        val srtFile = folder.newFile(srt.name)
        writeExport(srt, srtFile, { "说话人 $it" }) {}
        assertEquals("1\n00:00:01,023 --> 00:01:01,504\n小林：第一句\n第二句\n\n", srtFile.readText())

        val audio = planExport(listOf(source), setOf(ExportFormat.M4A), "archive")
        val audioFile = folder.newFile(audio.name)
        writeExport(audio, audioFile, { "" }) {}
        assertArrayEquals(content, audioFile.readBytes())
    }

    @Test
    fun zipKeepsBothRecordingsAndReportsUnavailableFormats() {
        val first = folder.newFile("first.m4a").apply { writeText("first audio") }
        val second = folder.newFile("second.m4a").apply { writeText("second audio") }
        val sources = listOf(ExportSource("../Unit", first, listOf(Caption(0, 1_000, 0, "上课"))),
            ExportSource("../unit", second))
        val plan = planExport(sources, setOf(ExportFormat.M4A, ExportFormat.SRT), "Hushtape")
        val work = folder.newFile(plan.name)
        writeExport(plan, work, { "说话人 1" }) {}
        assertTrue(plan.zip)
        assertEquals(listOf(ExportMissing("_unit (2)", setOf(ExportFormat.SRT))), plan.missing)
        ZipFile(work).use { zip ->
            val entries = zip.entries().asSequence().toList()
            assertEquals(3, entries.size)
            assertTrue(entries.none { "../" in it.name || '\\' in it.name })
            assertEquals(2, entries.map { it.name.substringBefore('/') }.distinct().size)
            assertEquals(setOf("first audio", "second audio"), entries.filter { it.name.endsWith(".m4a") }
                .map { entry -> zip.getInputStream(entry).bufferedReader().use { it.readText() } }.toSet())
        }
    }

    @Test
    fun legacyTranscriptCanExportTxtButCannotInventSrtTimes() {
        val source = ExportSource("旧录音", null, legacyText = "一段没有时间戳的文本")
        val plan = planExport(listOf(source), setOf(ExportFormat.TXT, ExportFormat.SRT), "archive")
        assertTrue(plan.zip)
        assertEquals(listOf(ExportFormat.TXT), plan.entries.map(ExportEntry::format))
        assertEquals(setOf(ExportFormat.SRT), plan.missing.single().formats)
        assertThrows(CancellationException::class.java) {
            writeExport(plan, folder.newFile("cancelled.zip"), { "" }) { throw CancellationException() }
        }
    }
}
