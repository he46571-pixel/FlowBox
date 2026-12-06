package com.flowbox.feature.downloads

import android.content.ContentValues
import android.content.Context
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.webkit.MimeTypeMap
import java.io.File
import java.util.Locale

object MediaStoreExporter {

    fun resolveDownloadDirectory(context: Context, configuredRelativeDir: String): File {
        val sanitized = configuredRelativeDir.trim().trim('/')
            .ifBlank { "Download/FlowBox" }
        val basePublic = runCatching {
            Environment.getExternalStorageDirectory()
        }.getOrNull()
        val candidate = if (basePublic != null && (basePublic.canWrite() || Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q)) {
            File(basePublic, sanitized)
        } else {
            null
        }
        if (candidate != null && (candidate.exists() || candidate.mkdirs()) && candidate.canWrite()) {
            return candidate
        }
        val appExternal = context.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS)
        val fallback = File(appExternal ?: context.filesDir, "FlowBox")
        fallback.mkdirs()
        return fallback
    }

    fun exportToMediaStore(context: Context, file: File): Result<Uri?> = runCatching {
        if (!file.exists() || !file.isFile) return@runCatching null

        val ext = file.extension.lowercase(Locale.ROOT)
        val mimeType = MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext)
            ?: inferMimeType(ext)

        val isAudio = mimeType.startsWith("audio/")
        val isVideo = mimeType.startsWith("video/")
        val isImage = mimeType.startsWith("image/")

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && (isAudio || isVideo || isImage)) {
            val (collection, relativePath) = when {
                isVideo -> MediaStore.Video.Media.EXTERNAL_CONTENT_URI to "${Environment.DIRECTORY_MOVIES}/FlowBox"
                isAudio -> MediaStore.Audio.Media.EXTERNAL_CONTENT_URI to "${Environment.DIRECTORY_MUSIC}/FlowBox"
                else -> MediaStore.Images.Media.EXTERNAL_CONTENT_URI to "${Environment.DIRECTORY_PICTURES}/FlowBox"
            }

            val values = ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, file.name)
                put(MediaStore.MediaColumns.MIME_TYPE, mimeType)
                put(MediaStore.MediaColumns.RELATIVE_PATH, relativePath)
                put(MediaStore.MediaColumns.IS_PENDING, 1)
            }
            val resolver = context.contentResolver
            val uri = resolver.insert(collection, values)
            if (uri != null) {
                resolver.openOutputStream(uri)?.use { out ->
                    file.inputStream().use { input ->
                        input.copyTo(out)
                    }
                }
                values.clear()
                values.put(MediaStore.MediaColumns.IS_PENDING, 0)
                resolver.update(uri, values, null, null)
                return@runCatching uri
            }
        }

        MediaScannerConnection.scanFile(
            context,
            arrayOf(file.absolutePath),
            arrayOf(mimeType),
            null,
        )
        Uri.fromFile(file)
    }

    fun inferMimeType(ext: String): String = when (ext.lowercase(Locale.ROOT)) {
        "mp4", "m4v" -> "video/mp4"
        "mkv" -> "video/x-matroska"
        "webm" -> "video/webm"
        "mov" -> "video/quicktime"
        "mp3" -> "audio/mpeg"
        "m4a", "aac" -> "audio/mp4"
        "flac" -> "audio/flac"
        "opus", "ogg" -> "audio/ogg"
        "jpg", "jpeg" -> "image/jpeg"
        "png" -> "image/png"
        else -> "application/octet-stream"
    }
}
