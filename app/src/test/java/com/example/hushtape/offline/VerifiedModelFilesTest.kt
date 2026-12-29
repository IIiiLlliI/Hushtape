// 以小型测试字节模拟完整、损坏和取消的模型文件，验证失败不会发布不完整套件。

package com.example.hushtape.offline

import com.example.hushtape.offline.models.ModelArtifact
import com.example.hushtape.offline.models.VerifiedModelFiles
import java.io.IOException
import java.security.MessageDigest
import java.util.concurrent.CancellationException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/** 模型文件安装的失败隔离与重试行为。 */
class VerifiedModelFilesTest {
    @get:Rule
    val folder = TemporaryFolder()

    /** 中断或校验失败不能破坏已经可用的默认模型。 */
    @Test
    fun interruptedOrCorruptDownloadLeavesDefaultUsable() {
        val store = VerifiedModelFiles(folder.root)
        val default = artifact("base.bin", "default")
        val optional = artifact("small.bin", "optional")
        store.install(default, open = { "default".byteInputStream() })

        assertThrows(IOException::class.java) {
            store.install(optional, open = { "corrupt!".byteInputStream() })
        }
        assertThrows(CancellationException::class.java) {
            store.install(
                optional,
                open = { "optional".byteInputStream() },
                checkCancelled = { throw CancellationException() })
        }
        assertTrue(store.isVerified(default))
        assertFalse(store.path(optional).exists())
        assertEquals(listOf("base.bin"), folder.root.list()!!.toList())

        assertTrue(store.install(optional, open = { "optional".byteInputStream() }).exists())
        assertTrue(store.isVerified(optional))
    }

    /** 截断传输允许重新安装，进度回调按实际已读字节推进。 */
    @Test
    fun reportsProgressAndCanRetryAfterTruncatedTransfer() {
        val store = VerifiedModelFiles(folder.root)
        val content = "x".repeat(150000)
        val model = artifact("candidate.bin", content)
        val progress = mutableListOf<Long>()
        assertThrows(IOException::class.java) {
            store.install(
                model,
                open = { content.take(100).byteInputStream() },
                onProgress = progress::add
            )
        }
        assertFalse(store.path(model).exists())
        assertTrue(folder.root.listFiles()!!.isEmpty())
        progress.clear()
        store.install(model, open = { content.byteInputStream() }, onProgress = progress::add)
        assertEquals(model.size, progress.last())
        assertTrue(progress.zipWithNext().all { (a, b) -> b > a })
        assertTrue(store.isVerified(model))
    }

    @Test
    fun explainsNetworkAndIntegrityFailures() {
        assertTrue(modelFailureReason(java.net.SocketTimeoutException()).contains("超时"))
        assertTrue(modelFailureReason(java.net.UnknownHostException()).contains("DNS"))
        assertTrue(
            modelFailureReason(IOException("Model failed size or SHA-256 verification")).contains(
                "校验"
            )
        )
        assertTrue(modelFailureReason(IOException("HTTP 503")).contains("503"))
    }

    private fun artifact(name: String, content: String): ModelArtifact {
        val bytes = content.toByteArray()
        val hash = MessageDigest.getInstance("SHA-256").digest(bytes)
            .joinToString("") { "%02x".format(it.toInt() and 255) }
        return ModelArtifact(name, bytes.size.toLong(), hash)
    }
}
