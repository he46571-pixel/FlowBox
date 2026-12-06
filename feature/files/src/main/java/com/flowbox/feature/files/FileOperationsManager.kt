package com.flowbox.feature.files

import android.content.Context
import android.content.Intent
import android.media.MediaScannerConnection
import android.net.Uri
import androidx.core.content.FileProvider
import com.flowbox.core.data.CloudSyncBridge
import com.flowbox.core.model.LocalFileItem
import com.flowbox.core.model.PlaybackItem
import com.flowbox.core.model.PlaybackSourceType
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException

data class BatchOperationReport(
    val succeededCount: Int,
    val failedPaths: List<String> = emptyList(),
    val errorMessage: String? = null,
)

data class LocalTransferProgress(
    val mode: FolderPickerMode,
    val currentFileName: String,
    val completedItems: Int,
    val totalItems: Int,
    val transferredBytes: Long,
    val totalBytes: Long,
    val speedBytesPerSec: Long,
) {
    val fraction: Float
        get() = when {
            totalBytes > 0L -> (transferredBytes.toFloat() / totalBytes.toFloat()).coerceIn(0f, 1f)
            totalItems > 0 -> (completedItems.toFloat() / totalItems.toFloat()).coerceIn(0f, 1f)
            else -> 0f
        }
}

class FileOperationsManager(
    private val context: Context,
) {

    suspend fun createDirectory(parentPath: String, folderName: String): Result<File> =
        withContext(Dispatchers.IO) {
            runCatching {
                val sanitized = folderName.trim()
                require(isValidSinglePathSegment(sanitized)) {
                    "資料夾名稱無效或包含不允許字元"
                }
                val parentCanonical = File(parentPath).canonicalFile
                val target = File(parentCanonical, sanitized).canonicalFile
                require(target.parentFile == parentCanonical) { "偵測到不安全的路徑穿越操作" }
                if (target.exists()) {
                    throw IOException("資料夾或檔案已存在：$sanitized")
                }
                if (!target.mkdirs()) {
                    throw IOException("無法建立資料夾（請檢查儲存權限）")
                }
                target
            }
        }

    suspend fun renameItem(path: String, newName: String): Result<File> =
        withContext(Dispatchers.IO) {
            runCatching {
                val sanitized = newName.trim()
                require(isValidSinglePathSegment(sanitized)) {
                    "名稱無效或包含不允許字元"
                }
                val source = File(path)
                if (!source.exists()) {
                    throw IOException("找不到原始檔案")
                }
                val parent = source.parentFile?.canonicalFile ?: throw IOException("無效的父目錄")
                val dest = File(parent, sanitized).canonicalFile
                require(dest.parentFile == parent) { "偵測到不安全的路徑穿越操作" }
                if (dest.exists()) {
                    throw IOException("目標名稱已存在：$sanitized")
                }
                if (!source.renameTo(dest)) {
                    throw IOException("重新命名失敗")
                }
                notifyMediaScanner(listOf(dest.absolutePath))
                dest
            }
        }

    suspend fun deleteItems(paths: List<String>): BatchOperationReport =
        withContext(Dispatchers.IO) {
            var success = 0
            val failed = mutableListOf<String>()
            var lastErr: String? = null

            for (path in paths) {
                val target = File(path)
                val deleted = try {
                    if (!target.exists()) {
                        false
                    } else if (target.isDirectory) {
                        target.deleteRecursively()
                    } else {
                        target.delete()
                    }
                } catch (t: Throwable) {
                    lastErr = t.message
                    false
                }
                if (deleted) {
                    success++
                } else {
                    failed.add(path)
                }
            }
            BatchOperationReport(
                succeededCount = success,
                failedPaths = failed,
                errorMessage = if (failed.isNotEmpty()) lastErr ?: "部分項目刪除失敗" else null,
            )
        }

    suspend fun copyItems(
        paths: List<String>,
        targetDirPath: String,
        onProgress: (LocalTransferProgress) -> Unit = {},
    ): BatchOperationReport =
        withContext(Dispatchers.IO) {
            val targetDir = File(targetDirPath)
            if (!targetDir.exists()) targetDir.mkdirs()
            if (!targetDir.isDirectory) {
                return@withContext BatchOperationReport(0, paths, "目標路徑不是資料夾")
            }

            var success = 0
            val failed = mutableListOf<String>()
            val createdPaths = mutableListOf<String>()
            var lastErr: String? = null
            val totalBytes = estimateTotalBytes(paths)
            var transferredBytes = 0L
            var speedSampleStartMs = System.currentTimeMillis()
            var speedSampleBytes = 0L
            var currentSpeed = 0L
            var lastEmitMs = 0L

            fun emitProgress(fileName: String, force: Boolean = false) {
                val now = System.currentTimeMillis()
                val elapsedSample = (now - speedSampleStartMs).coerceAtLeast(1L)
                if (elapsedSample >= 450L) {
                    currentSpeed = (speedSampleBytes * 1000L) / elapsedSample
                    speedSampleStartMs = now
                    speedSampleBytes = 0L
                }
                if (force || now - lastEmitMs >= 120L) {
                    lastEmitMs = now
                    onProgress(
                        LocalTransferProgress(
                            mode = FolderPickerMode.COPY,
                            currentFileName = fileName,
                            completedItems = success,
                            totalItems = paths.size,
                            transferredBytes = transferredBytes,
                            totalBytes = totalBytes,
                            speedBytesPerSec = currentSpeed,
                        ),
                    )
                }
            }

            emitProgress(paths.firstOrNull()?.let { File(it).name }.orEmpty(), force = true)

            for (path in paths) {
                currentCoroutineContext().ensureActive()
                val source = File(path)
                if (!source.exists()) {
                    failed.add(path)
                    continue
                }
                try {
                    val dest = resolveUniqueDestination(targetDir, source.name)
                    if (source.canonicalPath == dest.canonicalPath ||
                        (source.isDirectory && dest.canonicalPath.startsWith(source.canonicalPath + File.separator))
                    ) {
                        failed.add(path)
                        lastErr = "無法將資料夾複製到自身子目錄中"
                        continue
                    }
                    if (source.isDirectory) {
                        copyDirectoryWithProgress(source, dest) { fileName, delta ->
                            transferredBytes += delta
                            speedSampleBytes += delta
                            emitProgress(fileName)
                        }
                    } else {
                        copyFileWithProgress(source, dest) { delta ->
                            transferredBytes += delta
                            speedSampleBytes += delta
                            emitProgress(source.name)
                        }
                    }
                    createdPaths.add(dest.absolutePath)
                    success++
                    emitProgress(source.name, force = true)
                } catch (c: CancellationException) {
                    throw c
                } catch (t: Throwable) {
                    failed.add(path)
                    lastErr = t.message
                }
            }

            if (createdPaths.isNotEmpty()) {
                notifyMediaScanner(createdPaths)
            }
            BatchOperationReport(success, failed, lastErr)
        }

    suspend fun moveItems(
        paths: List<String>,
        targetDirPath: String,
        onProgress: (LocalTransferProgress) -> Unit = {},
    ): BatchOperationReport =
        withContext(Dispatchers.IO) {
            val targetDir = File(targetDirPath)
            if (!targetDir.exists()) targetDir.mkdirs()
            if (!targetDir.isDirectory) {
                return@withContext BatchOperationReport(0, paths, "目標路徑不是資料夾")
            }

            var success = 0
            val failed = mutableListOf<String>()
            val movedPaths = mutableListOf<String>()
            var lastErr: String? = null
            val totalBytes = estimateTotalBytes(paths)
            var transferredBytes = 0L
            var speedSampleStartMs = System.currentTimeMillis()
            var speedSampleBytes = 0L
            var currentSpeed = 0L
            var lastEmitMs = 0L

            fun emitProgress(fileName: String, force: Boolean = false) {
                val now = System.currentTimeMillis()
                val elapsedSample = (now - speedSampleStartMs).coerceAtLeast(1L)
                if (elapsedSample >= 450L) {
                    currentSpeed = (speedSampleBytes * 1000L) / elapsedSample
                    speedSampleStartMs = now
                    speedSampleBytes = 0L
                }
                if (force || now - lastEmitMs >= 120L) {
                    lastEmitMs = now
                    onProgress(
                        LocalTransferProgress(
                            mode = FolderPickerMode.MOVE,
                            currentFileName = fileName,
                            completedItems = success,
                            totalItems = paths.size,
                            transferredBytes = transferredBytes,
                            totalBytes = totalBytes,
                            speedBytesPerSec = currentSpeed,
                        ),
                    )
                }
            }

            emitProgress(paths.firstOrNull()?.let { File(it).name }.orEmpty(), force = true)

            for (path in paths) {
                currentCoroutineContext().ensureActive()
                val source = File(path)
                if (!source.exists()) {
                    failed.add(path)
                    continue
                }
                try {
                    if (source.parentFile?.canonicalPath == targetDir.canonicalPath) {
                        success++
                        continue
                    }
                    val dest = resolveUniqueDestination(targetDir, source.name)
                    if (source.isDirectory && dest.canonicalPath.startsWith(source.canonicalPath + File.separator)) {
                        failed.add(path)
                        lastErr = "無法將資料夾移動到自身子目錄中"
                        continue
                    }
                    val moved = source.renameTo(dest)
                    if (moved) {
                        val sizeDelta = if (dest.isDirectory) estimateTotalBytes(listOf(dest.absolutePath)) else dest.length()
                        transferredBytes += sizeDelta
                    } else {
                        if (source.isDirectory) {
                            copyDirectoryWithProgress(source, dest) { fileName, delta ->
                                transferredBytes += delta
                                speedSampleBytes += delta
                                emitProgress(fileName)
                            }
                            source.deleteRecursively()
                        } else {
                            copyFileWithProgress(source, dest) { delta ->
                                transferredBytes += delta
                                speedSampleBytes += delta
                                emitProgress(source.name)
                            }
                            source.delete()
                        }
                    }
                    movedPaths.add(dest.absolutePath)
                    success++
                    emitProgress(source.name, force = true)
                } catch (c: CancellationException) {
                    throw c
                } catch (t: Throwable) {
                    failed.add(path)
                    lastErr = t.message
                }
            }

            if (movedPaths.isNotEmpty()) {
                notifyMediaScanner(movedPaths)
            }
            BatchOperationReport(success, failed, lastErr)
        }

    private fun estimateTotalBytes(paths: List<String>): Long =
        paths.sumOf { p ->
            val f = File(p)
            when {
                !f.exists() -> 0L
                f.isDirectory -> f.walkTopDown().filter { it.isFile }.sumOf { it.length() }
                else -> f.length()
            }
        }

    private suspend fun copyDirectoryWithProgress(
        sourceDir: File,
        destDir: File,
        onDelta: (fileName: String, deltaBytes: Long) -> Unit,
    ) {
        if (!destDir.exists()) destDir.mkdirs()
        val children = sourceDir.listFiles() ?: return
        for (child in children) {
            currentCoroutineContext().ensureActive()
            val targetChild = File(destDir, child.name)
            if (child.isDirectory) {
                copyDirectoryWithProgress(child, targetChild, onDelta)
            } else {
                copyFileWithProgress(child, targetChild) { delta ->
                    onDelta(child.name, delta)
                }
            }
        }
    }

    private suspend fun copyFileWithProgress(
        source: File,
        dest: File,
        onDelta: (Long) -> Unit,
    ) {
        val buf = ByteArray(64 * 1024)
        var completed = false
        try {
            FileInputStream(source).use { input ->
                FileOutputStream(dest).use { output ->
                    while (true) {
                        currentCoroutineContext().ensureActive()
                        val read = input.read(buf)
                        if (read < 0) break
                        output.write(buf, 0, read)
                        onDelta(read.toLong())
                    }
                    output.flush()
                }
            }
            completed = true
        } finally {
            if (!completed && dest.exists()) {
                dest.delete()
            }
        }
    }

    fun shareFiles(paths: List<String>): Result<Unit> = runCatching {
        val existingFiles = paths.map { File(it) }.filter { it.exists() && it.isFile }
        require(existingFiles.isNotEmpty()) { "沒有可分享的有效檔案" }

        val authority = "${context.packageName}.fileprovider"
        val uris = ArrayList<Uri>(existingFiles.size)
        for (file in existingFiles) {
            uris.add(FileProvider.getUriForFile(context, authority, file))
        }

        val shareIntent = if (uris.size == 1) {
            val mime = FileCategorizer.inferMimeType(existingFiles.first().name) ?: "*/*"
            Intent(Intent.ACTION_SEND).apply {
                type = mime
                putExtra(Intent.EXTRA_STREAM, uris.first())
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
        } else {
            Intent(Intent.ACTION_SEND_MULTIPLE).apply {
                type = "*/*"
                putParcelableArrayListExtra(Intent.EXTRA_STREAM, uris)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
        }

        val chooser = Intent.createChooser(shareIntent, "分享檔案").apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(chooser)
    }

    suspend fun uploadToCloud(
        bridge: CloudSyncBridge,
        paths: List<String>,
        accountId: String,
        remoteFolder: String,
        deleteLocalAfterUpload: Boolean,
    ): Result<List<String>> {
        val validPaths = paths.filter { File(it).let { f -> f.exists() && f.isFile } }
        if (validPaths.isEmpty()) {
            return Result.failure(IllegalArgumentException("沒有可上傳的本機檔案（請勿僅勾選資料夾）"))
        }
        return bridge.enqueueUpload(
            localPaths = validPaths,
            accountId = accountId,
            remoteFolder = remoteFolder,
            deleteLocalAfterUpload = deleteLocalAfterUpload,
        )
    }

    fun toPlaybackItem(item: LocalFileItem): PlaybackItem {
        val fileUri = Uri.fromFile(File(item.path)).toString()
        return PlaybackItem(
            id = item.path,
            title = item.name,
            uri = fileUri,
            sourceType = PlaybackSourceType.LOCAL_FILE,
            mimeType = item.mimeType ?: FileCategorizer.inferMimeType(item.name),
            durationMillis = item.durationMillis ?: 0L,
            thumbnailUrl = item.thumbnailUri,
        )
    }

    fun notifyMediaScanner(paths: List<String>) {
        if (paths.isEmpty()) return
        try {
            MediaScannerConnection.scanFile(context, paths.toTypedArray(), null, null)
        } catch (_: Throwable) {
            // Best effort.
        }
    }

    internal fun resolveUniqueDestination(targetDir: File, originalName: String): File {
        val candidate = File(targetDir, originalName)
        if (!candidate.exists()) return candidate

        val dotIndex = originalName.lastIndexOf('.')
        val base = if (dotIndex > 0) originalName.substring(0, dotIndex) else originalName
        val ext = if (dotIndex > 0) originalName.substring(dotIndex) else ""
        var counter = 1
        while (true) {
            val next = File(targetDir, "$base ($counter)$ext")
            if (!next.exists()) return next
            counter++
        }
    }

    companion object {
        internal fun isValidSinglePathSegment(name: String): Boolean {
            if (name.isEmpty() || name == "." || name == "..") return false
            if (name.contains('/') || name.contains('\\')) return false
            if (name.any { it.code < 0x20 || it.code == 0x7F }) return false
            return true
        }
    }
}
