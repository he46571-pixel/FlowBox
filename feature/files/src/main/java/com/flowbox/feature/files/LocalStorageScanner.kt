package com.flowbox.feature.files

import android.content.ContentUris
import android.content.Context
import android.os.Build
import android.os.Environment
import android.os.StatFs
import android.provider.MediaStore
import com.flowbox.core.model.FileCategory
import com.flowbox.core.model.LocalFileItem
import com.flowbox.core.model.StorageStats
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

data class StorageOverviewSnapshot(
    val stats: StorageStats,
    val categoryCounts: Map<FileCategory, Int>,
    val categoryBytes: Map<FileCategory, Long> = emptyMap(),
    val recentFiles: List<LocalFileItem>,
    val permissionState: StoragePermissionState,
)

class LocalStorageScanner(private val context: Context) {

    fun getRootStoragePath(): String {
        return Environment.getExternalStorageDirectory().absolutePath
    }

    fun getDownloadsPath(): String {
        return Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS).absolutePath
    }

    fun getFlowBoxDownloadsPath(): String {
        val dir = File(getDownloadsPath(), "FlowBox")
        if (!dir.exists()) {
            dir.mkdirs()
        }
        return dir.absolutePath
    }

    fun getMusicFlowBoxPath(): String {
        val musicDir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MUSIC)
        val dir = File(musicDir, "FlowBox")
        if (!dir.exists()) {
            dir.mkdirs()
        }
        return dir.absolutePath
    }

    fun readStatFs(): Pair<Long, Long> {
        return try {
            val dataDir = Environment.getDataDirectory()
            val stat = StatFs(dataDir.path)
            val total = stat.totalBytes
            val free = stat.availableBytes
            total to free
        } catch (_: Throwable) {
            try {
                val ext = Environment.getExternalStorageDirectory()
                val stat = StatFs(ext.path)
                stat.totalBytes to stat.availableBytes
            } catch (_: Throwable) {
                0L to 0L
            }
        }
    }

    suspend fun scanOverview(): StorageOverviewSnapshot = withContext(Dispatchers.IO) {
        val permissionState = StoragePermissionHelper.checkPermissionState(context)
        val (totalBytes, freeBytes) = readStatFs()

        val allScanned = mutableMapOf<String, LocalFileItem>()

        // 1. Scan MediaStore if readable (works with or without MANAGE_EXTERNAL_STORAGE).
        if (permissionState.canReadMedia) {
            queryMediaStoreFiles(limit = 5000).forEach { item ->
                allScanned[item.path] = item
            }
        }

        // 2. Scan Download/ and Download/FlowBox/ directly when accessible.
        val downloadsDir = File(getDownloadsPath())
        if (downloadsDir.exists() && downloadsDir.canRead()) {
            scanDirectoryTree(downloadsDir, maxDepth = 3, maxItems = 1500).forEach { item ->
                allScanned[item.path] = item
            }
        }

        // Also scan Music/FlowBox if present
        val musicFlowBox = File(getMusicFlowBoxPath())
        if (musicFlowBox.exists() && musicFlowBox.canRead()) {
            scanDirectoryTree(musicFlowBox, maxDepth = 2, maxItems = 500).forEach { item ->
                allScanned[item.path] = item
            }
        }

        val items = allScanned.values.filter { !it.isDirectory }
        val categoryCounts = mutableMapOf<FileCategory, Int>()
        val segmentCategoryBytes = mutableMapOf<FileCategory, Long>()
        val displayCategoryBytes = mutableMapOf<FileCategory, Long>()

        for (item in items) {
            val inDownloads = FileCategorizer.isInDownloadsFolder(item.path)
            if (inDownloads) {
                categoryCounts[FileCategory.DOWNLOADS] = (categoryCounts[FileCategory.DOWNLOADS] ?: 0) + 1
                displayCategoryBytes[FileCategory.DOWNLOADS] =
                    (displayCategoryBytes[FileCategory.DOWNLOADS] ?: 0L) + item.sizeBytes
            }
            categoryCounts[item.category] = (categoryCounts[item.category] ?: 0) + 1
            displayCategoryBytes[item.category] =
                (displayCategoryBytes[item.category] ?: 0L) + item.sizeBytes

            // Avoid double-counting bytes in the segmented bar:
            // files inside Download/ count toward DOWNLOADS bucket unless counted elsewhere.
            val bucket = if (inDownloads) FileCategory.DOWNLOADS else item.category
            segmentCategoryBytes[bucket] = (segmentCategoryBytes[bucket] ?: 0L) + item.sizeBytes
        }

        val stats = FileCategorizer.computeStorageStats(
            totalBytes = totalBytes,
            freeBytes = freeBytes,
            categoryBytes = segmentCategoryBytes,
        )

        val recent = FileCategorizer.sortFiles(items, FileSortOption.DATE_DESC, directoriesFirst = false)
            .take(30)
        categoryCounts[FileCategory.RECENT] = recent.size
        displayCategoryBytes[FileCategory.RECENT] = recent.sumOf { it.sizeBytes }

        StorageOverviewSnapshot(
            stats = stats,
            categoryCounts = categoryCounts,
            categoryBytes = displayCategoryBytes,
            recentFiles = recent,
            permissionState = permissionState,
        )
    }

    suspend fun listDirectory(dirPath: String, showHidden: Boolean = false): List<LocalFileItem> =
        withContext(Dispatchers.IO) {
            val dir = File(dirPath)
            if (!dir.exists() || !dir.isDirectory || !dir.canRead()) {
                return@withContext emptyList()
            }
            val children = dir.listFiles() ?: return@withContext emptyList()
            children.mapNotNull { file ->
                if (!showHidden && file.name.startsWith(".")) return@mapNotNull null
                fileToLocalItem(file)
            }
        }

    suspend fun listByCategory(category: FileCategory): List<LocalFileItem> = withContext(Dispatchers.IO) {
        val permissionState = StoragePermissionHelper.checkPermissionState(context)
        val collected = mutableMapOf<String, LocalFileItem>()

        if (category == FileCategory.DOWNLOADS) {
            val downloadsDir = File(getDownloadsPath())
            if (downloadsDir.exists() && downloadsDir.canRead()) {
                scanDirectoryTree(downloadsDir, maxDepth = 4, maxItems = 2000)
                    .filter { !it.isDirectory }
                    .forEach { collected[it.path] = it }
            }
        }

        if (permissionState.canReadMedia) {
            queryMediaStoreFiles(limit = 5000).forEach { item ->
                val match = when (category) {
                    FileCategory.RECENT -> true
                    FileCategory.DOWNLOADS -> FileCategorizer.isInDownloadsFolder(item.path)
                    else -> item.category == category
                }
                if (match) collected[item.path] = item
            }
        }

        // Also include direct Download/FlowBox items for non-MediaStore types like ZIP/documents.
        if (category != FileCategory.DOWNLOADS) {
            val downloadsDir = File(getDownloadsPath())
            if (downloadsDir.exists() && downloadsDir.canRead()) {
                scanDirectoryTree(downloadsDir, maxDepth = 4, maxItems = 1500)
                    .filter { !it.isDirectory && (category == FileCategory.RECENT || it.category == category) }
                    .forEach { collected[it.path] = it }
            }
        }

        FileCategorizer.sortFiles(collected.values.toList(), FileSortOption.DATE_DESC, directoriesFirst = false)
    }

    suspend fun searchAll(query: String, scopeDirPath: String? = null): List<LocalFileItem> =
        withContext(Dispatchers.IO) {
            val trimmed = query.trim()
            if (trimmed.isEmpty()) return@withContext emptyList()

            val results = mutableMapOf<String, LocalFileItem>()
            if (scopeDirPath != null) {
                val scopeDir = File(scopeDirPath)
                if (scopeDir.exists() && scopeDir.canRead()) {
                    scanDirectoryTree(scopeDir, maxDepth = 4, maxItems = 2000).forEach { item ->
                        results[item.path] = item
                    }
                }
            }

            if (StoragePermissionHelper.checkPermissionState(context).canReadMedia) {
                queryMediaStoreFiles(limit = 3000, nameFilter = trimmed).forEach { item ->
                    results[item.path] = item
                }
            }

            val downloadsDir = File(getDownloadsPath())
            if (downloadsDir.exists() && downloadsDir.canRead()) {
                scanDirectoryTree(downloadsDir, maxDepth = 3, maxItems = 1500).forEach { item ->
                    results[item.path] = item
                }
            }

            FileCategorizer.sortFiles(
                FileCategorizer.filterFiles(results.values.toList(), query = trimmed),
                FileSortOption.DATE_DESC,
            )
        }

    fun fileToLocalItem(file: File): LocalFileItem {
        val isDir = file.isDirectory
        val mime = if (isDir) null else FileCategorizer.inferMimeType(file.name)
        val category = FileCategorizer.categorizeFile(file.name, mime, isDirectory = isDir)
        val childCount = if (isDir) file.list()?.size ?: 0 else 0
        val thumbUri = if (!isDir && (category == FileCategory.IMAGE || category == FileCategory.VIDEO)) {
            file.toURI().toString()
        } else {
            null
        }
        return LocalFileItem(
            path = file.absolutePath,
            name = file.name,
            parentPath = file.parentFile?.absolutePath.orEmpty(),
            isDirectory = isDir,
            sizeBytes = if (isDir) 0L else file.length().coerceAtLeast(0L),
            lastModifiedMillis = file.lastModified(),
            mimeType = mime,
            category = category,
            childCount = childCount,
            thumbnailUri = thumbUri,
        )
    }

    private fun scanDirectoryTree(
        root: File,
        maxDepth: Int,
        maxItems: Int,
    ): List<LocalFileItem> {
        val output = mutableListOf<LocalFileItem>()
        val queue = ArrayDeque<Pair<File, Int>>()
        queue.add(root to 0)

        while (queue.isNotEmpty() && output.size < maxItems) {
            val (dir, depth) = queue.removeFirst()
            val children = dir.listFiles() ?: continue
            for (child in children) {
                if (child.name.startsWith(".")) continue
                if (child.isDirectory) {
                    if (depth < maxDepth) {
                        queue.add(child to (depth + 1))
                    }
                } else {
                    output.add(fileToLocalItem(child))
                    if (output.size >= maxItems) break
                }
            }
        }
        return output
    }

    private fun queryMediaStoreFiles(
        limit: Int = 3000,
        nameFilter: String? = null,
    ): List<LocalFileItem> {
        val results = mutableListOf<LocalFileItem>()
        val collection = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            MediaStore.Files.getContentUri(MediaStore.VOLUME_EXTERNAL)
        } else {
            MediaStore.Files.getContentUri("external")
        }

        val projection = arrayOf(
            MediaStore.Files.FileColumns._ID,
            MediaStore.Files.FileColumns.DISPLAY_NAME,
            MediaStore.Files.FileColumns.DATA,
            MediaStore.Files.FileColumns.SIZE,
            MediaStore.Files.FileColumns.DATE_MODIFIED,
            MediaStore.Files.FileColumns.MIME_TYPE,
            MediaStore.MediaColumns.DURATION,
        )

        val selection = if (!nameFilter.isNullOrBlank()) {
            "${MediaStore.Files.FileColumns.DISPLAY_NAME} LIKE ?"
        } else {
            "${MediaStore.Files.FileColumns.SIZE} > 0"
        }
        val selectionArgs = if (!nameFilter.isNullOrBlank()) {
            arrayOf("%$nameFilter%")
        } else {
            null
        }
        val sortOrder = "${MediaStore.Files.FileColumns.DATE_MODIFIED} DESC"

        try {
            context.contentResolver.query(
                collection,
                projection,
                selection,
                selectionArgs,
                sortOrder,
            )?.use { cursor ->
                val idCol = cursor.getColumnIndex(MediaStore.Files.FileColumns._ID)
                val nameCol = cursor.getColumnIndex(MediaStore.Files.FileColumns.DISPLAY_NAME)
                val dataCol = cursor.getColumnIndex(MediaStore.Files.FileColumns.DATA)
                val sizeCol = cursor.getColumnIndex(MediaStore.Files.FileColumns.SIZE)
                val modCol = cursor.getColumnIndex(MediaStore.Files.FileColumns.DATE_MODIFIED)
                val mimeCol = cursor.getColumnIndex(MediaStore.Files.FileColumns.MIME_TYPE)
                val durCol = cursor.getColumnIndex(MediaStore.MediaColumns.DURATION)

                while (cursor.moveToNext() && results.size < limit) {
                    val path = if (dataCol >= 0) cursor.getString(dataCol) else null
                    if (path.isNullOrBlank()) continue
                    val file = File(path)
                    if (!file.exists() || file.isDirectory) continue

                    val name = (if (nameCol >= 0) cursor.getString(nameCol) else null) ?: file.name
                    val size = if (sizeCol >= 0) cursor.getLong(sizeCol) else file.length()
                    val dateModSec = if (modCol >= 0) cursor.getLong(modCol) else (file.lastModified() / 1000L)
                    val mime = (if (mimeCol >= 0) cursor.getString(mimeCol) else null)
                        ?: FileCategorizer.inferMimeType(name)
                    val duration = if (durCol >= 0) cursor.getLong(durCol).takeIf { it > 0L } else null
                    val id = if (idCol >= 0) cursor.getLong(idCol) else 0L

                    val category = FileCategorizer.categorizeFile(name, mime, isDirectory = false)
                    val contentUri = if (id > 0L) {
                        when (category) {
                            FileCategory.VIDEO -> ContentUris.withAppendedId(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, id).toString()
                            FileCategory.IMAGE -> ContentUris.withAppendedId(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, id).toString()
                            FileCategory.AUDIO -> ContentUris.withAppendedId(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, id).toString()
                            else -> null
                        }
                    } else {
                        null
                    }

                    results.add(
                        LocalFileItem(
                            path = path,
                            name = name,
                            parentPath = file.parentFile?.absolutePath.orEmpty(),
                            isDirectory = false,
                            sizeBytes = size.coerceAtLeast(0L),
                            lastModifiedMillis = dateModSec * 1000L,
                            mimeType = mime,
                            category = category,
                            durationMillis = duration,
                            thumbnailUri = contentUri ?: file.toURI().toString(),
                        ),
                    )
                }
            }
        } catch (_: SecurityException) {
            // Permission denied on scoped storage; caller handles gracefully.
        } catch (_: Throwable) {
            // Best-effort MediaStore query.
        }
        return results
    }
}
