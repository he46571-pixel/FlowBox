package com.flowbox.feature.downloads

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.flowbox.core.data.di.FlowBoxAppContainer
import com.flowbox.core.model.DownloadStatus
import com.flowbox.core.model.DownloadTask
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch

object DownloadRuntimeRegistry {
    @Volatile
    var appContainer: FlowBoxAppContainer? = null

    @Volatile
    var bridge: FlowBoxDownloadEngineBridge? = null
}

class DownloadForegroundService : Service() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var observerJob: Job? = null

    override fun onCreate() {
        super.onCreate()
        ensureChannel()
        startForegroundCompat(buildNotification(emptyList()))
        observeDownloads()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_PAUSE_TASK -> {
                val taskId = intent.getStringExtra(EXTRA_TASK_ID)
                if (!taskId.isNullOrBlank()) {
                    serviceScope.launch { DownloadRuntimeRegistry.bridge?.pauseTask(taskId) }
                }
            }
            ACTION_RESUME_TASK -> {
                val taskId = intent.getStringExtra(EXTRA_TASK_ID)
                if (!taskId.isNullOrBlank()) {
                    serviceScope.launch { DownloadRuntimeRegistry.bridge?.resumeTask(taskId) }
                }
            }
            ACTION_CANCEL_TASK -> {
                val taskId = intent.getStringExtra(EXTRA_TASK_ID)
                if (!taskId.isNullOrBlank()) {
                    serviceScope.launch { DownloadRuntimeRegistry.bridge?.cancelTask(taskId) }
                }
            }
            ACTION_PAUSE_ALL -> {
                serviceScope.launch {
                    val tasks = DownloadRuntimeRegistry.appContainer?.repositories?.downloads
                    val bridge = DownloadRuntimeRegistry.bridge ?: return@launch
                    tasks?.observeTasks()?.collectOnceAndPause(bridge)
                }
            }
        }
        return START_STICKY
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onTimeout(startId: Int, fgsType: Int) {
        observerJob?.cancel()
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_DETACH)
        stopSelf(startId)
    }

    override fun onDestroy() {
        observerJob?.cancel()
        serviceScope.cancel()
        super.onDestroy()
    }

    private fun observeDownloads() {
        val repo = DownloadRuntimeRegistry.appContainer?.repositories?.downloads ?: run {
            stopSelf()
            return
        }
        observerJob?.cancel()
        observerJob = serviceScope.launch {
            repo.observeTasks().collectLatest { tasks ->
                val activeTasks = tasks.filter { it.isActive }
                val pausedPrimary = tasks.firstOrNull { it.status == DownloadStatus.PAUSED }
                if (activeTasks.isEmpty()) {
                    ServiceCompat.stopForeground(this@DownloadForegroundService, ServiceCompat.STOP_FOREGROUND_REMOVE)
                    stopSelf()
                } else {
                    val manager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
                    manager.notify(NOTIFICATION_ID, buildNotification(activeTasks, pausedPrimary))
                }
            }
        }
    }

    private fun startForegroundCompat(notification: Notification) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ServiceCompat.startForeground(
                this,
                NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC,
            )
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    private fun buildNotification(
        activeTasks: List<DownloadTask>,
        fallbackPausedTask: DownloadTask? = null,
    ): Notification {
        val primary = activeTasks.firstOrNull() ?: fallbackPausedTask
        val totalSpeed = activeTasks.sumOf { it.speedBytesPerSec }
        val avgProgress = if (activeTasks.isEmpty()) {
            0
        } else {
            ((activeTasks.map { it.progress }.average()) * 100).toInt().coerceIn(0, 100)
        }

        val title = when {
            activeTasks.size > 1 -> "FlowBox 正在下載 ${activeTasks.size} 個項目"
            primary != null -> primary.title
            else -> "FlowBox 下載引擎準備中"
        }
        val contentText = when {
            activeTasks.isNotEmpty() -> {
                val speedText = SourceClassifier.formatSpeed(totalSpeed)
                val etaText = SourceClassifier.formatEta(primary?.etaSeconds)
                listOfNotNull(
                    "$avgProgress%",
                    speedText.takeIf { totalSpeed > 0 },
                    etaText.takeIf { it.isNotBlank() },
                ).joinToString(" · ")
            }
            else -> "背景傳輸服務待命中"
        }

        val launchIntent = packageManager.getLaunchIntentForPackage(packageName)
        val contentPendingIntent = if (launchIntent != null) {
            PendingIntent.getActivity(
                this,
                0,
                launchIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
        } else {
            null
        }

        val builder = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setContentTitle(title)
            .setContentText(contentText)
            .setOngoing(activeTasks.isNotEmpty())
            .setOnlyAlertOnce(true)
            .setProgress(100, avgProgress, activeTasks.isNotEmpty() && avgProgress == 0)
            .apply {
                if (contentPendingIntent != null) setContentIntent(contentPendingIntent)
            }

        if (primary != null) {
            if (primary.status == DownloadStatus.PAUSED) {
                builder.addAction(
                    android.R.drawable.ic_media_play,
                    "繼續",
                    serviceActionIntent(ACTION_RESUME_TASK, primary.id, 101),
                )
            } else {
                builder.addAction(
                    android.R.drawable.ic_media_pause,
                    "暫停",
                    serviceActionIntent(ACTION_PAUSE_TASK, primary.id, 102),
                )
            }
            builder.addAction(
                android.R.drawable.ic_menu_close_clear_cancel,
                "取消",
                serviceActionIntent(ACTION_CANCEL_TASK, primary.id, 103),
            )
        }

        return builder.build()
    }

    private fun serviceActionIntent(action: String, taskId: String, requestCode: Int): PendingIntent {
        val intent = Intent(this, DownloadForegroundService::class.java).apply {
            this.action = action
            putExtra(EXTRA_TASK_ID, taskId)
        }
        return PendingIntent.getService(
            this,
            requestCode,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    private fun ensureChannel() {
        val manager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val existing = manager.getNotificationChannel(CHANNEL_ID)
        if (existing == null) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "FlowBox 下載進度",
                NotificationManager.IMPORTANCE_LOW,
            ).apply {
                description = "顯示即時下載進度、網速與通知列暫停控制"
                setShowBadge(false)
            }
            manager.createNotificationChannel(channel)
        }
    }

    private suspend fun kotlinx.coroutines.flow.Flow<List<DownloadTask>>.collectOnceAndPause(
        bridge: FlowBoxDownloadEngineBridge,
    ) {
        collect { list ->
            list.filter { it.isActive }.forEach { bridge.pauseTask(it.id) }
            throw kotlinx.coroutines.CancellationException("Single batch pause complete")
        }
    }

    companion object {
        const val CHANNEL_ID = "flowbox_downloads"
        const val NOTIFICATION_ID = 4101
        const val ACTION_PAUSE_TASK = "com.flowbox.feature.downloads.PAUSE_TASK"
        const val ACTION_RESUME_TASK = "com.flowbox.feature.downloads.RESUME_TASK"
        const val ACTION_CANCEL_TASK = "com.flowbox.feature.downloads.CANCEL_TASK"
        const val ACTION_PAUSE_ALL = "com.flowbox.feature.downloads.PAUSE_ALL"
        const val EXTRA_TASK_ID = "extra_task_id"

        fun ensureStarted(context: Context) {
            runCatching {
                val intent = Intent(context, DownloadForegroundService::class.java)
                ContextCompat.startForegroundService(context, intent)
            }
        }
    }
}
