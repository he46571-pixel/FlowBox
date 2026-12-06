package com.flowbox.feature.cloud.transfer

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.pm.ServiceInfo
import android.media.MediaScannerConnection
import android.os.Build
import java.io.File
import androidx.core.app.NotificationCompat
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.Data
import androidx.work.ExistingWorkPolicy
import androidx.work.ForegroundInfo
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.flowbox.core.model.CloudTransferDirection
import com.flowbox.core.model.CloudTransferStatus
import com.flowbox.feature.cloud.CloudServiceLocator
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import java.util.concurrent.TimeUnit

class CloudTransferWorker(
    appContext: Context,
    workerParams: WorkerParameters,
) : CoroutineWorker(appContext, workerParams) {

    override suspend fun getForegroundInfo(): ForegroundInfo =
        buildForegroundInfo(
            title = "FlowBox 雲端傳輸",
            contentText = "正在準備背景傳輸作業...",
            isDownload = false,
        )

    override suspend fun doWork(): Result {
        val taskId = inputData.getString(KEY_TASK_ID)
        val container = CloudServiceLocator.appContainerOrNull() ?: return Result.retry()
        val engine = CloudServiceLocator.getOrCreateTransferEngine(container)

        if (!taskId.isNullOrBlank()) {
            val task = container.repositories.cloudTransfers.observeTransfers().first()
                .firstOrNull { it.id == taskId } ?: return Result.success()
            if (task.status == CloudTransferStatus.CANCELLED || task.status == CloudTransferStatus.COMPLETED) {
                return Result.success()
            }
            val isDownload = task.direction == CloudTransferDirection.DOWNLOAD
            val actionLabel = if (isDownload) "正在下載" else "正在上傳"
            promoteToForeground(
                title = "$actionLabel：${task.fileName}",
                contentText = "背景傳輸進行中，請保持網路連線",
                isDownload = isDownload,
            )
            val result = engine.executeTransfer(task)
            val completedTask = result.getOrNull()
            if (completedTask?.status == CloudTransferStatus.COMPLETED &&
                completedTask.direction == CloudTransferDirection.DOWNLOAD
            ) {
                val file = File(completedTask.localPath)
                if (file.exists()) {
                    runCatching {
                        MediaScannerConnection.scanFile(
                            applicationContext,
                            arrayOf(file.absolutePath),
                            null,
                            null,
                        )
                    }
                }
            }
            return if (result.isSuccess) Result.success() else Result.failure()
        }

        val ruleId = inputData.getString(KEY_AUTO_ARCHIVE_RULE_ID)
        val localPath = inputData.getString(KEY_LOCAL_PATH)
        val sourceTaskId = inputData.getString(KEY_SOURCE_TASK_ID).orEmpty()
        if (!ruleId.isNullOrBlank() && !localPath.isNullOrBlank()) {
            promoteToForeground(
                title = "FlowBox 自動歸檔同步",
                contentText = "正在將下載檔案上傳至雲端...",
                isDownload = false,
            )
            val result = engine.triggerAutoArchive(sourceTaskId, localPath, ruleId)
            return if (result.isSuccess) Result.success() else Result.failure()
        }

        return Result.success()
    }

    private suspend fun promoteToForeground(
        title: String,
        contentText: String,
        isDownload: Boolean,
    ) {
        val info = buildForegroundInfo(title, contentText, isDownload)
        withContext(Dispatchers.IO) {
            runCatching {
                setForegroundAsync(info).get(3, TimeUnit.SECONDS)
            }
        }
    }

    private fun buildForegroundInfo(
        title: String,
        contentText: String,
        isDownload: Boolean,
    ): ForegroundInfo {
        ensureNotificationChannel()
        val launchIntent = applicationContext.packageManager
            .getLaunchIntentForPackage(applicationContext.packageName)
        val contentPendingIntent = launchIntent?.let { intent ->
            PendingIntent.getActivity(
                applicationContext,
                0,
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
        }
        val iconRes = if (isDownload) {
            android.R.drawable.stat_sys_download
        } else {
            android.R.drawable.stat_sys_upload
        }
        val notification = NotificationCompat.Builder(applicationContext, CHANNEL_ID)
            .setSmallIcon(iconRes)
            .setContentTitle(title)
            .setContentText(contentText)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .apply {
                if (contentPendingIntent != null) setContentIntent(contentPendingIntent)
            }
            .build()

        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ForegroundInfo(
                NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC,
            )
        } else {
            ForegroundInfo(NOTIFICATION_ID, notification)
        }
    }

    private fun ensureNotificationChannel() {
        val manager = applicationContext.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
            ?: return
        if (manager.getNotificationChannel(CHANNEL_ID) == null) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "FlowBox 雲端傳輸",
                NotificationManager.IMPORTANCE_LOW,
            ).apply {
                description = "保持大型雲端上傳與下載於背景穩定執行"
                setShowBadge(false)
            }
            manager.createNotificationChannel(channel)
        }
    }

    companion object {
        const val CHANNEL_ID = "flowbox_cloud_transfers"
        const val NOTIFICATION_ID = 4201
        const val KEY_TASK_ID = "cloud_transfer_task_id"
        const val KEY_AUTO_ARCHIVE_RULE_ID = "auto_archive_rule_id"
        const val KEY_LOCAL_PATH = "local_path"
        const val KEY_SOURCE_TASK_ID = "source_task_id"

        fun enqueueTransfer(
            context: Context,
            taskId: String,
            wifiOnly: Boolean = false,
        ) {
            val constraints = Constraints.Builder()
                .setRequiredNetworkType(if (wifiOnly) NetworkType.UNMETERED else NetworkType.CONNECTED)
                .build()
            val data = Data.Builder()
                .putString(KEY_TASK_ID, taskId)
                .build()
            val request = OneTimeWorkRequestBuilder<CloudTransferWorker>()
                .setConstraints(constraints)
                .setInputData(data)
                .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 15, TimeUnit.SECONDS)
                .addTag("cloud_transfer_$taskId")
                .build()
            WorkManager.getInstance(context)
                .enqueueUniqueWork("cloud_transfer_$taskId", ExistingWorkPolicy.KEEP, request)
        }

        fun enqueueAutoArchive(
            context: Context,
            sourceTaskId: String,
            localPath: String,
            ruleId: String,
            wifiOnly: Boolean = false,
        ) {
            val constraints = Constraints.Builder()
                .setRequiredNetworkType(if (wifiOnly) NetworkType.UNMETERED else NetworkType.CONNECTED)
                .build()
            val data = Data.Builder()
                .putString(KEY_SOURCE_TASK_ID, sourceTaskId)
                .putString(KEY_LOCAL_PATH, localPath)
                .putString(KEY_AUTO_ARCHIVE_RULE_ID, ruleId)
                .build()
            val uniqueName = "auto_archive_${sourceTaskId}_${ruleId}"
            val request = OneTimeWorkRequestBuilder<CloudTransferWorker>()
                .setConstraints(constraints)
                .setInputData(data)
                .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 15, TimeUnit.SECONDS)
                .addTag(uniqueName)
                .build()
            WorkManager.getInstance(context)
                .enqueueUniqueWork(uniqueName, ExistingWorkPolicy.KEEP, request)
        }
    }
}
