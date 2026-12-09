package com.example.hushtape.recording
import org.junit.Assert.assertTrue

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Test
import org.junit.Rule
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.nio.file.StandardCopyOption

class RecordingFolderStoreTest {
    @Test
    fun batchMoveCommitsTogetherAndSupportsReturningToUncategorized() {
        val catalog = FolderCatalog().add(RecordingFolder("1", "课堂")).add(RecordingFolder("2", "备忘"))
        val first = checkNotNull(catalog.moveAll(setOf("a", "b"), "1"))
        store().save(first)
        val moved = checkNotNull(first.moveAll(setOf("a", "b"), "2"))
        val failingStore = RecordingFolderStore(folder.root) { _, _ -> false }
        assertThrows(IOException::class.java) { failingStore.save(moved) }
        assertEquals(first, store().load())
        store().save(moved)
        assertEquals(mapOf("a" to "2", "b" to "2"), store().load().assignments)
        assertNull(moved.moveAll(setOf("a", "b"), "missing"))
        store().save(checkNotNull(moved.moveAll(setOf("a", "b"), null)))
        assertTrue(store().load().assignments.isEmpty())
    }

    @get:Rule
    val folder = TemporaryFolder()

    private fun store() = RecordingFolderStore(folder.root) { source, destination ->
        Files.move(source.toPath(), destination.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
        true
    }

    @Test
    fun movingReplacesThePreviousAssignmentAndSurvivesReopening() {
        val first = RecordingFolder("1", "课堂")
        val second = RecordingFolder("2", "备忘")
        val twoFolders = store().load().add(first).add(second)
        val moved = checkNotNull(checkNotNull(twoFolders.move("recording.m4a", "1")).move("recording.m4a", "2"))
        store().save(moved)

        assertEquals(mapOf("recording.m4a" to "2"), store().load().assignments)
        assertNull(moved.move("recording.m4a", "missing"))
        assertFalse(moved.canAdd("课堂", "未分类"))
        assertFalse(moved.canAdd("未分类", "未分类"))
        store().save(checkNotNull(moved.move("recording.m4a", null)))
        assertEquals(emptyMap<String, String>(), store().load().assignments)
    }

    @Test
    fun deletingAFolderClearsItsAssignmentsAndKeepsAudio() {
        val audio = File(folder.root, "recording.m4a").apply { writeText("original audio") }
        val catalog = FolderCatalog().add(RecordingFolder("1", "课堂")).add(RecordingFolder("2", "备忘"))
        val first = checkNotNull(catalog.move(audio.name, "1"))
        val assigned = checkNotNull(first.move("another.m4a", "2"))
        store().save(assigned)
        store().save(store().load().removeFolder("1"))

        assertEquals(listOf(RecordingFolder("2", "备忘")), store().load().folders)
        assertEquals(mapOf("another.m4a" to "2"), store().load().assignments)
        assertEquals("original audio", audio.readText())
    }

    @Test
    fun failingToCommitDeletionKeepsBothFolderAndAssignment() {
        val original = checkNotNull(FolderCatalog().add(RecordingFolder("1", "课堂")).move("recording.m4a", "1"))
        store().save(original)
        val failingStore = RecordingFolderStore(folder.root) { _, _ -> false }

        assertThrows(IOException::class.java) { failingStore.save(original.removeFolder("1")) }
        assertEquals(original, store().load())
        assertFalse(File(folder.root, "folders.properties.part").exists())
    }
}
