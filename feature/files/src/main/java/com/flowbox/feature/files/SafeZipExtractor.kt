package com.flowbox.feature.files

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import net.lingala.zip4j.ZipFile
import net.lingala.zip4j.model.FileHeader
import java.io.File
import java.io.FileOutputStream
import java.io.IOException

class ZipSlipSecurityException(
    val entryName: String,
    message: String = "偵測到不安全的路徑穿越 ZIP 項目（Zip Slip）：$entryName",
) : SecurityException(message)

data class ZipEntryInfo(
    val entryPath: String,
    val displayName: String,
    val isDirectory: Boolean,
    val uncompressedSize: Long,
    val compressedSize: Long,
    val isEncrypted: Boolean,
    val lastModifiedMillis: Long,
)

data class ZipExtractionResult(
    val targetDirectory: String,
    val extractedPaths: List<String>,
    val extractedCount: Int,
)

class SafeZipExtractor {

    suspend fun listEntries(
        zipPath: String,
        password: CharArray? = null,
    ): Result<List<ZipEntryInfo>> = withContext(Dispatchers.IO) {
        runCatching {
            val file = File(zipPath)
            require(file.exists() && file.isFile) { "找不到 ZIP 檔案：$zipPath" }
            ZipFile(file).use { zip ->
                if (password != null && password.isNotEmpty()) {
                    zip.setPassword(password)
                }
                val headers = zip.fileHeaders
                headers.map { header ->
                    val rawName = header.fileName.orEmpty()
                    val cleanName = rawName.trimEnd('/', '\\').substringAfterLast('/').substringAfterLast('\\')
                    ZipEntryInfo(
                        entryPath = rawName,
                        displayName = cleanName.ifEmpty { rawName },
                        isDirectory = header.isDirectory,
                        uncompressedSize = header.uncompressedSize.coerceAtLeast(0L),
                        compressedSize = header.compressedSize.coerceAtLeast(0L),
                        isEncrypted = header.isEncrypted,
                        lastModifiedMillis = header.lastModifiedTimeEpoch,
                    )
                }
            }
        }
    }

    suspend fun extractAllSafely(
        zipPath: String,
        targetDirPath: String,
        password: CharArray? = null,
        onProgress: (Float) -> Unit = {},
    ): Result<ZipExtractionResult> = withContext(Dispatchers.IO) {
        runCatching {
            val archiveFile = File(zipPath)
            require(archiveFile.exists() && archiveFile.isFile) { "找不到 ZIP 檔案：$zipPath" }

            val targetDir = File(targetDirPath)
            if (!targetDir.exists() && !targetDir.mkdirs()) {
                throw IOException("無法建立解壓目標資料夾：$targetDirPath")
            }
            val canonicalTargetDir = targetDir.canonicalFile

            ZipFile(archiveFile).use { zip ->
                if (password != null && password.isNotEmpty()) {
                    zip.setPassword(password)
                }

                val headers: List<FileHeader> = zip.fileHeaders
                if (headers.isEmpty()) {
                    onProgress(1f)
                    return@runCatching ZipExtractionResult(
                        targetDirectory = canonicalTargetDir.absolutePath,
                        extractedPaths = emptyList(),
                        extractedCount = 0,
                    )
                }

                // Pass 1: Fail-fast validation of EVERY entry before writing anything to disk.
                val validatedPairs = headers.map { header ->
                    val destFile = validateEntryDestination(canonicalTargetDir, header.fileName.orEmpty())
                    header to destFile
                }

                // Pass 2: Extract validated entries safely via ZipInputStream.
                val extractedPaths = mutableListOf<String>()
                val totalEntries = validatedPairs.size.coerceAtLeast(1)
                val buffer = ByteArray(DEFAULT_BUFFER_SIZE)

                validatedPairs.forEachIndexed { index, (header, destFile) ->
                    if (header.isDirectory) {
                        if (!destFile.exists() && !destFile.mkdirs()) {
                            throw IOException("無法建立資料夾：${destFile.absolutePath}")
                        }
                    } else {
                        val parent = destFile.parentFile
                        if (parent != null && !parent.exists() && !parent.mkdirs()) {
                            throw IOException("無法建立父資料夾：${parent.absolutePath}")
                        }
                        // Ensure destination stays strictly inside canonicalTargetDir even if parent existed.
                        val canonicalParent = parent?.canonicalFile
                        if (canonicalParent != null &&
                            canonicalParent != canonicalTargetDir &&
                            !canonicalParent.path.startsWith(canonicalTargetDir.path + File.separator)
                        ) {
                            throw ZipSlipSecurityException(header.fileName.orEmpty())
                        }

                        zip.getInputStream(header).use { input ->
                            FileOutputStream(destFile).use { output ->
                                while (true) {
                                    val read = input.read(buffer)
                                    if (read <= 0) break
                                    output.write(buffer, 0, read)
                                }
                            }
                        }
                        if (header.lastModifiedTimeEpoch > 0L) {
                            destFile.setLastModified(header.lastModifiedTimeEpoch)
                        }
                        extractedPaths.add(destFile.absolutePath)
                    }
                    onProgress(((index + 1).toFloat() / totalEntries.toFloat()).coerceIn(0f, 1f))
                }

                ZipExtractionResult(
                    targetDirectory = canonicalTargetDir.absolutePath,
                    extractedPaths = extractedPaths,
                    extractedCount = extractedPaths.size,
                )
            }
        }
    }

    /**
     * Validates a ZIP entry path against [targetCanonicalDir] to prevent Zip Slip / Path Traversal.
     * Throws [ZipSlipSecurityException] for absolute paths, drive prefixes, null bytes, or any path
     * whose canonical resolution escapes [targetCanonicalDir].
     */
    fun validateEntryDestination(
        targetCanonicalDir: File,
        entryName: String,
    ): File {
        val targetRoot = targetCanonicalDir.canonicalFile
        if (entryName.isBlank() || entryName.indexOf('\u0000') >= 0) {
            throw ZipSlipSecurityException(entryName, "ZIP 項目名稱無效或包含空字元")
        }

        val normalized = entryName.replace('\\', '/')
        if (normalized.startsWith("/") || WINDOWS_DRIVE_REGEX.containsMatchIn(normalized)) {
            throw ZipSlipSecurityException(entryName, "ZIP 項目不可使用絕對路徑：$entryName")
        }

        val segments = normalized.split('/')
        if (segments.any { it == ".." }) {
            throw ZipSlipSecurityException(entryName, "偵測到路徑穿越（..）：$entryName")
        }

        val candidate = File(targetRoot, normalized).canonicalFile
        val expectedPrefix = targetRoot.path.let {
            if (it.endsWith(File.separator)) it else it + File.separator
        }

        val isInsideTarget = candidate.path == targetRoot.path || candidate.path.startsWith(expectedPrefix)
        if (!isInsideTarget) {
            throw ZipSlipSecurityException(entryName)
        }
        return candidate
    }

    companion object {
        private val WINDOWS_DRIVE_REGEX = Regex("^[A-Za-z]:")
    }
}
