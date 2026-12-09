package com.example.hushtape.recording

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.nio.file.StandardCopyOption

class RecordingStoreTest {
    @get:Rule
    val folder = TemporaryFolder()

    @Test
    fun activeRecordingTitleSurvivesPublicationAndRecovery() {
        val store = RecordingStore(folder.root) { 1_000L }
        val draft = store.createDraft("1000-session")
        store.renameDraft("1000-session", "课堂笔记")
        assertEquals("课堂笔记", store.publish(draft)?.title)
        assertEquals("课堂笔记", store.recover().recordings.single().title)
        assertThrows(IOException::class.java) { store.renameDraft("1000-session", "不能修改已结束的会话") }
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
    fun reopeningPublishesCompleteDraftAndRemembersIncompleteDraft() {
        val probe: (File) -> Long? = { file -> if (file.readText() == "audio") 1_000L else null }
        val firstProcess = RecordingStore(folder.root, audioDuration = probe)
        val alreadySaved = firstProcess.createDraft("1000-old").apply { writeText("audio") }
        firstProcess.publish(alreadySaved)
        val complete = firstProcess.createDraft("2000-complete").apply { writeText("audio") }
        val incomplete = firstProcess.createDraft("3000-incomplete")

        val recovery = RecordingStore(folder.root, audioDuration = probe).recover()

        assertEquals(RecordingNotice.RECOVERED_WITH_LOSS, recovery.notice)
        assertEquals(listOf("2000-complete.m4a", "1000-old.m4a"), recovery.recordings.map { it.file.name })
        assertFalse(complete.exists())
        assertFalse(incomplete.exists())
        val reopened = RecordingStore(folder.root, audioDuration = probe).recover()
        assertEquals(recovery, reopened)
    }

    @Test
    fun oldAudioGetsAnIndexAndRenameAndDeleteUseTheSameRecording() {
        val oldFile = File(folder.root, "1000-old.m4a").apply { writeText("audio") }
        val transcript = File(folder.root, "${oldFile.name}.transcript.txt").apply { writeText("测试字幕") }
        val store = RecordingStore(folder.root, replaceIndex = { source, destination ->
            Files.move(source.toPath(), destination.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
            true
        }) { 2_500L }
        val recording = store.recover().recordings.single()
        store.rename(recording, "课堂笔记")

        val reopened = RecordingStore(folder.root) { error("An indexed recording should not need to be probed") }
        val renamed = reopened.recover().recordings.single()
        assertEquals(oldFile, renamed.file)
        assertEquals("课堂笔记", renamed.title)
        assertEquals(2_500L, renamed.durationMillis)
        assertEquals("测试字幕", renamed.transcriptPreview)

        reopened.delete(renamed)
        assertTrue(reopened.recover().recordings.isEmpty())
        assertFalse(oldFile.exists())
        assertFalse(transcript.exists())
        assertFalse(File(folder.root, "${oldFile.name}.properties").exists())
    }
}
