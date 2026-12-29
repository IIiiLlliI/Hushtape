package com.example.hushtape.export

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import androidx.core.content.FileProvider
import com.example.hushtape.R
import java.io.File
import java.io.IOException
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

/** 给系统分享面板提供缓存文件的内容 URI，文件范围由 export_paths.xml 定义。 */
class ExportFileProvider : FileProvider()

private fun exportRoot(context: Context) = File(context.cacheDir, "recording-exports")

/** 在独立缓存目录生成本次产物，写入中断时清理未完成文件。 */
internal suspend fun stageExport(context: Context, plan: ExportPlan): File =
    withContext(Dispatchers.IO) {
        val current = currentCoroutineContext()
        val root = exportRoot(context)
        // 分享的目标应用可能延时读取，已生成的缓存不会在对话框关闭时立刻删掉。下次准备导出时清理一天前的缓存。
        val expiredBefore = System.currentTimeMillis() - 24 * 60 * 60 * 1_000L
        root.listFiles()?.filter { it.isDirectory && it.lastModified() < expiredBefore }
            ?.forEach(File::deleteRecursively)
        val directory = File(root, UUID.randomUUID().toString())
        if (!directory.mkdirs()) throw IOException("Cannot create export directory")
        val output = File(directory, plan.name)
        var finished = false
        try {
            writeExport(
                plan,
                output,
                { context.getString(R.string.transcript_speaker_number, it.toLong() + 1) },
                current::ensureActive
            )
            current.ensureActive()
            finished = true
            output
        } finally {
            if (!finished) directory.deleteRecursively()
        }
    }

/** 将缓存文件复制至用户选定的文档，输出失败时尝试清理不完整文档。 */
internal suspend fun saveExport(context: Context, file: File, uri: Uri) =
    withContext(Dispatchers.IO) {
        // 只写系统授权的 content URI，并排除应用自己用来分享的 provider，避免把来源地址当成保存目的地。
        if (uri.scheme != "content" || uri.authority == "${context.packageName}.exports") throw IOException(
            "Invalid export destination"
        )
        val current = currentCoroutineContext()
        val root = exportRoot(context).canonicalPath + File.separator
        if (!file.canonicalPath.startsWith(root) || !file.isFile) throw IOException("Export file is unavailable")
        val resolver = context.contentResolver
        var finished = false
        try {
            file.inputStream().use { input ->
                val output = resolver.openOutputStream(uri, "wt")
                    ?: throw IOException("Cannot open export destination")
                output.use { copyExport(input, it, current::ensureActive) }
            }
            finished = true
        } finally {
            // 复制中断时尽量移除系统选择器创建的半成品；第三方文档提供器可能不支持该操作。
            if (!finished) runCatching { DocumentsContract.deleteDocument(resolver, uri) }
        }
    }
