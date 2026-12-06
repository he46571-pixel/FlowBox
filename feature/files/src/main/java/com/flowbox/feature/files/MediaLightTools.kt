package com.flowbox.feature.files

import android.content.Context
import android.media.MediaMetadataRetriever
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Environment
import android.os.Handler
import android.os.Looper
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.UnstableApi
import androidx.media3.effect.Presentation
import androidx.media3.transformer.Composition
import androidx.media3.transformer.EditedMediaItem
import androidx.media3.transformer.Effects
import androidx.media3.transformer.ExportException
import androidx.media3.transformer.ExportResult
import androidx.media3.transformer.ProgressHolder
import androidx.media3.transformer.Transformer
import com.flowbox.core.model.MediaProcessOperation
import com.flowbox.core.model.MediaProcessProgress
import com.flowbox.core.model.MediaProcessRequest
import com.yausername.ffmpeg.FFmpeg
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.io.BufferedReader
import java.io.File
import java.io.InputStreamReader
import java.util.UUID
import kotlin.coroutines.resume

@androidx.annotation.OptIn(UnstableApi::class)
class MediaLightTools(private val context: Context) {

    fun probeMediaDurationMs(filePath: String): Long {
        val retriever = MediaMetadataRetriever()
        return try {
            retriever.setDataSource(filePath)
            retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)
                ?.toLongOrNull()
                ?.coerceAtLeast(0L)
                ?: 0L
        } catch (_: Throwable) {
            0L
        } finally {
            try {
                retriever.release()
            } catch (_: Throwable) {
            }
        }
    }

    fun buildDefaultOutputPath(
        sourcePath: String,
        operation: MediaProcessOperation,
    ): String {
        val src = File(sourcePath)
        val baseName = src.nameWithoutExtension.ifEmpty { "flowbox_media" }
        val musicDir = File(
            Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MUSIC),
            "FlowBox",
        )
        val processedDir = File(
            src.parentFile ?: Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS),
            if (src.parentFile != null) "." else "FlowBox",
        )

        val (targetDir, fileName) = when (operation) {
            MediaProcessOperation.EXTRACT_MP3 -> musicDir to "${baseName}.mp3"
            MediaProcessOperation.EXTRACT_M4A -> musicDir to "${baseName}.m4a"
            MediaProcessOperation.TRIM_LOSSLESS -> processedDir to "${baseName}_trimmed.mp4"
            MediaProcessOperation.COMPRESS_SOCIAL_720P -> processedDir to "${baseName}_720p.mp4"
            MediaProcessOperation.COMPRESS_BALANCED_1080P -> processedDir to "${baseName}_1080p.mp4"
        }

        if (!targetDir.exists()) {
            targetDir.mkdirs()
        }
        return resolveUniqueFile(targetDir, fileName).absolutePath
    }

    fun process(request: MediaProcessRequest): Flow<MediaProcessProgress> = callbackFlow {
        val taskId = UUID.randomUUID().toString()
        val sourceFile = File(request.sourcePath)
        if (!sourceFile.exists() || !sourceFile.isFile) {
            trySend(
                MediaProcessProgress(
                    taskId = taskId,
                    operation = request.operation,
                    progress = 0f,
                    isRunning = false,
                    errorMessage = "找不到原始媒體檔案",
                ),
            )
            close()
            return@callbackFlow
        }

        trySend(
            MediaProcessProgress(
                taskId = taskId,
                operation = request.operation,
                progress = 0.02f,
                isRunning = true,
            ),
        )

        val outputFile = File(request.outputPath)
        outputFile.parentFile?.mkdirs()

        if (request.operation == MediaProcessOperation.EXTRACT_MP3) {
            val mp3Result = runFfmpegExtractMp3(
                sourceFile = sourceFile,
                outputFile = outputFile,
                onProgress = { pct ->
                    trySend(
                        MediaProcessProgress(
                            taskId = taskId,
                            operation = request.operation,
                            progress = pct,
                            isRunning = true,
                        ),
                    )
                },
            )
            if (mp3Result.isSuccess) {
                scanMediaFile(outputFile.absolutePath)
                trySend(
                    MediaProcessProgress(
                        taskId = taskId,
                        operation = request.operation,
                        progress = 1f,
                        isRunning = false,
                        outputPath = outputFile.absolutePath,
                    ),
                )
                close()
                return@callbackFlow
            }
            // Fallback to Media3 Transformer AAC (.m4a) when bundled ffmpeg binary cannot execute.
            val m4aFallback = File(outputFile.parentFile, "${outputFile.nameWithoutExtension}.m4a")
            val m4aRequest = request.copy(
                outputPath = m4aFallback.absolutePath,
                operation = MediaProcessOperation.EXTRACT_M4A,
            )
            val fallbackRes = runMedia3Transform(
                request = m4aRequest,
                onProgress = { pct ->
                    trySend(
                        MediaProcessProgress(
                            taskId = taskId,
                            operation = request.operation,
                            progress = pct,
                            isRunning = true,
                        ),
                    )
                },
            )
            fallbackRes.fold(
                onSuccess = { outPath ->
                    scanMediaFile(outPath)
                    trySend(
                        MediaProcessProgress(
                            taskId = taskId,
                            operation = request.operation,
                            progress = 1f,
                            isRunning = false,
                            outputPath = outPath,
                        ),
                    )
                },
                onFailure = { err ->
                    trySend(
                        MediaProcessProgress(
                            taskId = taskId,
                            operation = request.operation,
                            progress = 0f,
                            isRunning = false,
                            errorMessage = err.message ?: "音訊提取失敗",
                        ),
                    )
                },
            )
            close()
            return@callbackFlow
        }

        val transformResult = runMedia3Transform(
            request = request,
            onProgress = { pct ->
                trySend(
                    MediaProcessProgress(
                        taskId = taskId,
                        operation = request.operation,
                        progress = pct,
                        isRunning = true,
                    ),
                )
            },
        )

        transformResult.fold(
            onSuccess = { outPath ->
                scanMediaFile(outPath)
                trySend(
                    MediaProcessProgress(
                        taskId = taskId,
                        operation = request.operation,
                        progress = 1f,
                        isRunning = false,
                        outputPath = outPath,
                    ),
                )
            },
            onFailure = { err ->
                trySend(
                    MediaProcessProgress(
                        taskId = taskId,
                        operation = request.operation,
                        progress = 0f,
                        isRunning = false,
                        errorMessage = err.message ?: "媒體處理失敗",
                    ),
                )
            },
        )

        close()
        awaitClose { }
    }

    private suspend fun runFfmpegExtractMp3(
        sourceFile: File,
        outputFile: File,
        onProgress: (Float) -> Unit,
    ): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            FFmpeg.getInstance().init(context)
            val ffmpegPkgDir = File(context.noBackupFilesDir, "youtubedl-android/packages/ffmpeg")
            val ffmpegBin = listOf(
                File(context.applicationInfo.nativeLibraryDir, "libffmpeg.so"),
                File(context.applicationInfo.nativeLibraryDir, "libffmpeg.bin.so"),
                File(ffmpegPkgDir, "usr/bin/ffmpeg"),
            ).firstOrNull { it.exists() && it.canExecute() }
                ?: throw IllegalStateException("找不到可執行的 FFmpeg 二進位檔")

            val libDir = File(ffmpegPkgDir, "usr/lib")
            val ldPath = listOfNotNull(
                libDir.takeIf { it.exists() }?.absolutePath,
                context.applicationInfo.nativeLibraryDir,
            ).joinToString(":")

            val safeSourcePath = validateCanonicalLocalPath(sourceFile)
            val safeOutputPath = validateCanonicalLocalPath(outputFile)
            val durationMs = probeMediaDurationMs(safeSourcePath).coerceAtLeast(1L)
            val pb = ProcessBuilder(
                ffmpegBin.absolutePath,
                "-nostdin",
                "-y",
                "-protocol_whitelist",
                "file",
                "-i",
                "file:$safeSourcePath",
                "-vn",
                "-acodec",
                "libmp3lame",
                "-q:a",
                "2",
                "--",
                safeOutputPath,
            ).redirectErrorStream(true)
            pb.environment()["LD_LIBRARY_PATH"] = ldPath

            val process = pb.start()
            val reader = BufferedReader(InputStreamReader(process.inputStream))
            var line: String?
            val tailLog = ArrayDeque<String>(12)
            while (reader.readLine().also { line = it } != null) {
                if (!coroutineContext.isActive) {
                    process.destroyForcibly()
                    outputFile.delete()
                    throw IllegalStateException("已取消處理")
                }
                val currentLine = line.orEmpty()
                if (tailLog.size >= 12) tailLog.removeFirst()
                tailLog.addLast(currentLine)

                val timeMs = parseFfmpegProgressTimeMs(currentLine)
                if (timeMs != null && durationMs > 0L) {
                    onProgress((timeMs.toFloat() / durationMs.toFloat()).coerceIn(0.05f, 0.98f))
                }
            }

            val exitCode = process.waitFor()
            if (exitCode != 0 || !outputFile.exists() || outputFile.length() <= 0L) {
                outputFile.delete()
                throw IllegalStateException("FFmpeg 轉檔失敗（exit=$exitCode）：${tailLog.lastOrNull().orEmpty()}")
            }
            outputFile.absolutePath
        }
    }

    private suspend fun runMedia3Transform(
        request: MediaProcessRequest,
        onProgress: (Float) -> Unit,
    ): Result<String> = suspendCancellableCoroutine { continuation ->
        val mainHandler = Handler(Looper.getMainLooper())
        mainHandler.post {
            val sourceUri = Uri.fromFile(File(request.sourcePath))
            val mediaItemBuilder = MediaItem.Builder().setUri(sourceUri)

            if (request.operation == MediaProcessOperation.TRIM_LOSSLESS) {
                val clipBuilder = MediaItem.ClippingConfiguration.Builder()
                    .setStartPositionMs(request.startMs.coerceAtLeast(0L))
                val endMs = request.endMs
                if (endMs != null && endMs > request.startMs) {
                    clipBuilder.setEndPositionMs(endMs)
                } else {
                    clipBuilder.setEndPositionMs(C.TIME_END_OF_SOURCE)
                }
                mediaItemBuilder.setClippingConfiguration(clipBuilder.build())
            }

            val mediaItem = mediaItemBuilder.build()
            val editedBuilder = EditedMediaItem.Builder(mediaItem)

            val transformerBuilder = Transformer.Builder(context)
                .setLooper(Looper.getMainLooper())

            when (request.operation) {
                MediaProcessOperation.EXTRACT_M4A,
                MediaProcessOperation.EXTRACT_MP3, -> {
                    editedBuilder.setRemoveVideo(true)
                    transformerBuilder.setAudioMimeType(MimeTypes.AUDIO_AAC)
                }
                MediaProcessOperation.TRIM_LOSSLESS -> {
                    transformerBuilder.experimentalSetTrimOptimizationEnabled(true)
                }
                MediaProcessOperation.COMPRESS_SOCIAL_720P -> {
                    editedBuilder.setEffects(
                        Effects(emptyList(), listOf(Presentation.createForHeight(720))),
                    )
                    transformerBuilder
                        .setVideoMimeType(MimeTypes.VIDEO_H264)
                        .setAudioMimeType(MimeTypes.AUDIO_AAC)
                }
                MediaProcessOperation.COMPRESS_BALANCED_1080P -> {
                    editedBuilder.setEffects(
                        Effects(emptyList(), listOf(Presentation.createForHeight(1080))),
                    )
                    transformerBuilder
                        .setVideoMimeType(MimeTypes.VIDEO_H264)
                        .setAudioMimeType(MimeTypes.AUDIO_AAC)
                }
            }

            val progressHolder = ProgressHolder()
            var transformer: Transformer? = null
            val pollRunnable = object : Runnable {
                override fun run() {
                    val t = transformer ?: return
                    val state = t.getProgress(progressHolder)
                    if (state == Transformer.PROGRESS_STATE_AVAILABLE) {
                        onProgress((progressHolder.progress / 100f).coerceIn(0.02f, 0.99f))
                    }
                    if (continuation.isActive) {
                        mainHandler.postDelayed(this, 150L)
                    }
                }
            }

            transformerBuilder.addListener(
                object : Transformer.Listener {
                    override fun onCompleted(composition: Composition, exportResult: ExportResult) {
                        mainHandler.removeCallbacks(pollRunnable)
                        if (continuation.isActive) {
                            continuation.resume(Result.success(request.outputPath))
                        }
                    }

                    override fun onError(
                        composition: Composition,
                        exportResult: ExportResult,
                        exportException: ExportException,
                    ) {
                        mainHandler.removeCallbacks(pollRunnable)
                        File(request.outputPath).delete()
                        if (continuation.isActive) {
                            continuation.resume(Result.failure(exportException))
                        }
                    }
                },
            )

            val built = transformerBuilder.build()
            transformer = built

            continuation.invokeOnCancellation {
                mainHandler.post {
                    mainHandler.removeCallbacks(pollRunnable)
                    built.cancel()
                    File(request.outputPath).delete()
                }
            }

            try {
                built.start(editedBuilder.build(), request.outputPath)
                mainHandler.postDelayed(pollRunnable, 150L)
            } catch (t: Throwable) {
                mainHandler.removeCallbacks(pollRunnable)
                File(request.outputPath).delete()
                if (continuation.isActive) {
                    continuation.resume(Result.failure(t))
                }
            }
        }
    }

    private fun scanMediaFile(path: String) {
        try {
            MediaScannerConnection.scanFile(context, arrayOf(path), null, null)
        } catch (_: Throwable) {
        }
    }

    private fun resolveUniqueFile(dir: File, fileName: String): File {
        val candidate = File(dir, fileName)
        if (!candidate.exists()) return candidate
        val dot = fileName.lastIndexOf('.')
        val name = if (dot > 0) fileName.substring(0, dot) else fileName
        val ext = if (dot > 0) fileName.substring(dot) else ""
        var idx = 1
        while (true) {
            val next = File(dir, "${name}_$idx$ext")
            if (!next.exists()) return next
            idx++
        }
    }

    companion object {
        private val TIME_REGEX = Regex("time=(\\d{2}):(\\d{2}):(\\d{2}(?:\\.\\d+)?)")

        internal fun validateCanonicalLocalPath(file: File): String {
            val canonical = file.canonicalPath
            require(canonical.startsWith("/")) { "FFmpeg 檔案路徑必須為絕對路徑" }
            require(!canonical.startsWith("-")) { "不允許以破折號開頭的檔案路徑" }
            require(canonical.indexOf('\u0000') < 0 && !canonical.contains('\n') && !canonical.contains('\r')) {
                "FFmpeg 檔案路徑包含無效控制字元"
            }
            return canonical
        }

        internal fun parseFfmpegProgressTimeMs(line: String): Long? {
            val match = TIME_REGEX.find(line) ?: return null
            val hours = match.groupValues[1].toLongOrNull() ?: return null
            val minutes = match.groupValues[2].toLongOrNull() ?: return null
            val seconds = match.groupValues[3].toDoubleOrNull() ?: return null
            return ((hours * 3600L + minutes * 60L) * 1000L) + (seconds * 1000.0).toLong()
        }
    }
}
