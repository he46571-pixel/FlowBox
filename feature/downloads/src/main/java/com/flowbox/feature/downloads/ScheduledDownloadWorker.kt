package com.flowbox.feature.downloads

import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.flowbox.core.model.DownloadStatus
import com.flowbox.core.model.SchedulePolicy
import kotlinx.coroutines.flow.first
import java.util.Calendar
import java.util.concurrent.TimeUnit

class ScheduledDownloadWorker(
    appContext: Context,
    params: WorkerParameters,
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val container = DownloadRuntimeRegistry.appContainer ?: return Result.retry()
        val bridge = DownloadRuntimeRegistry.bridge ?: return Result.retry()

        val settings = container.repositories.settings.getSettings()
        val policy = settings.schedulePolicy

        val scheduledTasks = container.repositories.downloads.observeTasks()
            .first()
            .filter { it.status == DownloadStatus.SCHEDULED }

        if (scheduledTasks.isEmpty()) {
            return Result.success()
        }

        if (!arePolicyConditionsSatisfied(applicationContext, policy)) {
            return Result.retry()
        }

        scheduledTasks.forEach { task ->
            bridge.resumeTask(task.id)
        }
        return Result.success()
    }

    companion object {
        private const val WORK_NAME = "flowbox_scheduled_downloads"

        fun arePolicyConditionsSatisfied(
            context: Context,
            policy: SchedulePolicy,
            currentHour24: Int = Calendar.getInstance().get(Calendar.HOUR_OF_DAY),
        ): Boolean {
            if (!SourceClassifier.isHourInScheduleWindow(currentHour24, policy)) {
                return false
            }
            if (policy.requireCharging && !NetworkGuard.isDeviceCharging(context)) {
                return false
            }
            if (policy.requireWifi && !policy.allowMeteredOverride && !NetworkGuard.isUnmeteredWifiConnected(context)) {
                return false
            }
            return true
        }

        fun enqueue(context: Context, policy: SchedulePolicy) {
            runCatching {
                val networkType = if (policy.requireWifi && !policy.allowMeteredOverride) {
                    NetworkType.UNMETERED
                } else {
                    NetworkType.CONNECTED
                }
                val constraints = Constraints.Builder()
                    .setRequiredNetworkType(networkType)
                    .setRequiresCharging(policy.requireCharging)
                    .build()

                val delayMinutes = computeInitialDelayMinutes(
                    policy = policy,
                    currentHour = Calendar.getInstance().get(Calendar.HOUR_OF_DAY),
                    currentMinute = Calendar.getInstance().get(Calendar.MINUTE),
                )

                val request = OneTimeWorkRequestBuilder<ScheduledDownloadWorker>()
                    .setConstraints(constraints)
                    .apply {
                        if (delayMinutes > 0L) {
                            setInitialDelay(delayMinutes, TimeUnit.MINUTES)
                        }
                    }
                    .build()

                WorkManager.getInstance(context.applicationContext).enqueueUniqueWork(
                    WORK_NAME,
                    ExistingWorkPolicy.REPLACE,
                    request,
                )
            }
        }

        internal fun computeInitialDelayMinutes(
            policy: SchedulePolicy,
            currentHour: Int,
            currentMinute: Int,
        ): Long {
            if (!policy.enabled || SourceClassifier.isHourInScheduleWindow(currentHour, policy)) {
                return 0L
            }
            val nowTotalMinutes = (currentHour.coerceIn(0, 23) * 60) + currentMinute.coerceIn(0, 59)
            val startTotalMinutes = policy.startHour.coerceIn(0, 23) * 60
            val delta = if (startTotalMinutes >= nowTotalMinutes) {
                startTotalMinutes - nowTotalMinutes
            } else {
                (24 * 60 - nowTotalMinutes) + startTotalMinutes
            }
            return delta.toLong()
        }
    }
}
