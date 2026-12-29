// 验证分类的单归属规则和持久化，包括分类消失时退回未分类。

package com.example.hushtape.recording

import com.example.hushtape.recording.storage.FolderCatalog
import com.example.hushtape.recording.storage.RecordingFolder
import com.example.hushtape.recording.storage.RecordingFolderStore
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

/** 分类定义和归属的共同提交边界，覆盖重新打开及提交失败。 */
class RecordingFolderStoreTest {
    /** 批量移动同时生效，并允许返回未分类状态。 */
    @Test
    fun batchMoveCommitsTogetherAndSupportsReturningToUncategorized() {
        val catalog =
            FolderCatalog().add(RecordingFolder("1", "课堂")).add(RecordingFolder("2", "备忘"))
        val first = checkNotNull(catalog.moveAll(setOf("a", "b"), "1"))
        store().save(first)
        val moved = checkNotNull(first.moveAll(setOf("a", "b"), "2"))
        // 在目录替换阶段注入失败，再通过新存储实例读盘，确认两条录音均保留提交前的分类。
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

    // 测试目录使用原子移动模拟正式环境的同目录替换，避免直接覆写目标文件。
    private fun store() = RecordingFolderStore(folder.root) { source, destination ->
        Files.move(
            source.toPath(),
            destination.toPath(),
            StandardCopyOption.ATOMIC_MOVE,
            StandardCopyOption.REPLACE_EXISTING
        )
        true
    }

    @Test
    fun movingReplacesThePreviousAssignmentAndSurvivesReopening() {
        val first = RecordingFolder("1", "课堂")
        val second = RecordingFolder("2", "备忘")
        val twoFolders = store().load().add(first).add(second)
        val moved = checkNotNull(
            checkNotNull(twoFolders.moveAll(setOf("recording.m4a"), "1")).moveAll(setOf("recording.m4a"), "2"
            )
        )
        store().save(moved)

        // 按同一录音标识重复移动后只保留最后一次归属，重新打开目录验证磁盘状态。
        assertEquals(mapOf("recording.m4a" to "2"), store().load().assignments)
        assertNull(moved.moveAll(setOf("recording.m4a"), "missing"))
        assertFalse(moved.canAdd("课堂", "未分类"))
        assertFalse(moved.canAdd("未分类", "未分类"))
        store().save(checkNotNull(moved.moveAll(setOf("recording.m4a"), null)))
        assertEquals(emptyMap<String, String>(), store().load().assignments)
    }

    /** 删除分类只解除归属，不删除原音。 */
    @Test
    fun deletingAFolderClearsItsAssignmentsAndKeepsAudio() {
        val audio = File(folder.root, "recording.m4a").apply { writeText("original audio") }
        val catalog =
            FolderCatalog().add(RecordingFolder("1", "课堂")).add(RecordingFolder("2", "备忘"))
        val first = checkNotNull(catalog.moveAll(setOf(audio.name), "1"))
        val assigned = checkNotNull(first.moveAll(setOf("another.m4a"), "2"))
        store().save(assigned)
        store().save(store().load().removeFolder("1"))

        assertEquals(listOf(RecordingFolder("2", "备忘")), store().load().folders)
        assertEquals(mapOf("another.m4a" to "2"), store().load().assignments)
        assertEquals("original audio", audio.readText())
    }

    /** 模拟提交失败，检查分类及归属仍与原版本一致。 */
    @Test
    fun failingToCommitDeletionKeepsBothFolderAndAssignment() {
        val original = checkNotNull(
            FolderCatalog().add(RecordingFolder("1", "课堂")).moveAll(setOf("recording.m4a"), "1")
        )
        store().save(original)
        val failingStore = RecordingFolderStore(folder.root) { _, _ -> false }

        assertThrows(IOException::class.java) { failingStore.save(original.removeFolder("1")) }
        assertEquals(original, store().load())
        assertFalse(File(folder.root, "folders.properties.part").exists())
    }
}
