// 用注入的音频时长和文件替换行为模拟意外结束、索引失败与删除恢复；无需真实麦克风。

package com.example.hushtape.recording

import com.example.hushtape.recording.storage.RecordingNotice
import com.example.hushtape.recording.storage.RecordingStore
import com.example.hushtape.recording.storage.readTranscript
import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/** 录音草稿、正式文件和索引的恢复测试，覆盖提交失败与重启场景。 */
class RecordingStoreTest {
    @get:Rule
    val folder = TemporaryFolder()

    @Test
    fun recoveryDistinguishesMissingLegacyAndEmptyStructuredResults() {
        val store = RecordingStore(folder.root) { 1_000L }
        fun restored() = store.recover().recordings.single()
        folder.newFile("1000-test.m4a")
        assertFalse(restored().hasTranscriptResult)
        val legacy = folder.newFile("1000-test.m4a.transcript.txt")
        legacy.writeText("   ")
        assertFalse(restored().hasTranscriptResult)
        legacy.writeText("课堂录音")
        assertTrue(restored().hasTranscriptResult)
        folder.newFile("1000-test.m4a.transcript.json").writeText(
            """{"version":2,"speakers":[],"captions":[]}"""
        )
        val empty = restored()
        assertTrue(empty.hasTranscriptResult)
        assertFalse(empty.hasLegacyText)
        assertTrue(empty.transcriptRevision > 0)
    }

    /** 草稿标题跨越发布和恢复流程保留。 */
    @Test
    fun activeRecordingTitleSurvivesPublicationAndRecovery() {
        val store = RecordingStore(folder.root) { 1_000L }
        val draft = store.createDraft("1000-session")
        store.renameDraft("1000-session", "课堂笔记")
        assertEquals("课堂笔记", store.publish(draft)?.title)
        assertEquals("课堂笔记", store.recover().recordings.single().title)
        assertThrows(IOException::class.java) {
            store.renameDraft(
                "1000-session",
                "不能修改已结束的会话"
            )
        }
    }

    @Test
    fun discardingDraftCleansItsTitleAndBookmarks() {
        val store = RecordingStore(folder.root) { null }
        val draft = store.createDraft("1000-session")
        store.renameDraft("1000-session", "未完成录音")
        val marks = File(folder.root, "1000-session.m4a.bookmarks").apply { writeText("marks") }
        store.discardDraft(draft)
        assertFalse(draft.exists())
        assertFalse(marks.exists())
        assertFalse(File(folder.root, "1000-session.m4a.properties").exists())
    }

    /** 可播放草稿自动发布，同时保留创建时间与媒体时长。 */
    @Test
    fun playableDraftIsPublishedWithItsCreationTimeAndDuration() {
        val store = RecordingStore(folder.root) { 20_000L }
        val draft = store.createDraft("12345-session").apply { writeText("audio") }

        val saved = checkNotNull(store.publish(draft))

        assertFalse(draft.exists())
        assertEquals("12345-session.m4a", saved.file.name)
        assertEquals("audio", saved.file.readText())
        assertEquals(12_345L, saved.createdAt)
        assertEquals(20_000L, saved.durationMillis)
    }

    @Test
    fun unplayableDraftIsNeverPublished() {
        val store = RecordingStore(folder.root) { null }
        val draft = store.createDraft("12345-session")

        assertNull(store.publish(draft))
        assertTrue(draft.exists())
        assertFalse(File(folder.root, "12345-session.m4a").exists())
    }

    /** 发布失败必须保留原草稿和同名正式文件。 */
    @Test
    fun publishFailurePreservesTheDraftAndExistingAudio() {
        val store = RecordingStore(folder.root) { 500L }
        val draft = store.createDraft("12345-session").apply { writeText("new audio") }
        val existing = File(folder.root, "12345-session.m4a").apply { writeText("saved audio") }

        assertThrows(IOException::class.java) { store.publish(draft) }

        assertEquals("new audio", draft.readText())
        assertEquals("saved audio", existing.readText())
    }

    @Test
    // 同时注入能解析和不能解析的草稿，模拟进程突然退出，核对可恢复录音和提示属于不同结果。
            /** 可恢复草稿与不完整草稿分别处理，恢复提示跨重启保留。 */
    fun reopeningPublishesCompleteDraftAndRemembersIncompleteDraft() {
        val probe: (File) -> Long? = { file -> if (file.readText() == "audio") 1_000L else null }
        val firstProcess = RecordingStore(folder.root, audioDuration = probe)
        val alreadySaved = firstProcess.createDraft("1000-old").apply { writeText("audio") }
        firstProcess.publish(alreadySaved)
        val complete = firstProcess.createDraft("2000-complete").apply { writeText("audio") }
        val incomplete = firstProcess.createDraft("3000-incomplete")

        val recovery = RecordingStore(folder.root, audioDuration = probe).recover()

        assertEquals(RecordingNotice.RECOVERED_WITH_LOSS, recovery.notice)
        assertEquals(
            listOf("2000-complete.m4a", "1000-old.m4a"),
            recovery.recordings.map { it.file.name })
        assertFalse(complete.exists())
        assertFalse(incomplete.exists())
        val reopened = RecordingStore(folder.root, audioDuration = probe).recover()
        assertEquals(recovery, reopened)
    }

    @Test
    // 从无索引的已有音频开始，经过恢复、改名及删除，确保每个操作都针对同一稳定文件 ID。
            /** 旧音频补建索引后，重命名与删除仍指向同一条录音。 */
    fun oldAudioGetsAnIndexAndRenameAndDeleteUseTheSameRecording() {
        val oldFile = File(folder.root, "1000-old.m4a").apply { writeText("audio") }
        val transcript =
            File(folder.root, "${oldFile.name}.transcript.txt").apply { writeText("测试字幕") }
        val store = RecordingStore(folder.root, replaceIndex = { source, destination ->
            Files.move(
                source.toPath(),
                destination.toPath(),
                StandardCopyOption.ATOMIC_MOVE,
                StandardCopyOption.REPLACE_EXISTING
            )
            true
        }) { 2_500L }
        val recording = store.recover().recordings.single()
        store.rename(recording, "课堂笔记")

        val reopened =
            RecordingStore(folder.root) { error("An indexed recording should not need to be probed") }
        val renamed = reopened.recover().recordings.single()
        assertEquals(oldFile, renamed.file)
        assertEquals("课堂笔记", renamed.title)
        assertEquals(2_500L, renamed.durationMillis)
        assertTrue(renamed.hasTranscriptResult)
        assertEquals("测试字幕", renamed.readTranscript()?.legacy)

        reopened.delete(renamed)
        assertTrue(reopened.recover().recordings.isEmpty())
        assertFalse(oldFile.exists())
        assertFalse(transcript.exists())
        assertFalse(File(folder.root, "${oldFile.name}.properties").exists())
    }
}
