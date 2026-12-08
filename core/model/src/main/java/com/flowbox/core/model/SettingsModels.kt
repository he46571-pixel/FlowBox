package com.flowbox.core.model

import kotlinx.serialization.Serializable

@Serializable
enum class AppThemePreset {
    OBSIDIAN,
    PORCELAIN,
    MILK_TEA,
    MATCHA,
}

@Serializable
enum class ProgressBarStyle {
    SHIMMER_FLOW,
    LIQUID_WAVE,
    SOFT_PULSE,
}

@Serializable
enum class ContentViewMode {
    COMPACT,
    CARD,
    GRID,
}

@Serializable
enum class CloudSortField(val label: String) {
    NAME("名稱"),
    MODIFIED_DATE("修改日期"),
    SIZE("檔案大小"),
    CREATED_DATE("新增日期"),
    TYPE("類型"),
}

@Serializable
enum class SortDirection(val label: String) {
    ASCENDING("由上到下（遞增）"),
    DESCENDING("由下到上（遞減）"),
}

@Serializable
data class AutoArchiveRule(
    val id: String,
    val name: String,
    val enabled: Boolean = true,
    val targetAccountId: String,
    val targetRemoteFolder: String,
    val deleteLocalAfterUpload: Boolean = false,
    val syncToGalleryIfKept: Boolean = true,
    val sourceFilterTypes: Set<DownloadSourceType> = emptySet(),
)

@Serializable
data class SchedulePolicy(
    val enabled: Boolean = false,
    val requireWifi: Boolean = true,
    val requireCharging: Boolean = true,
    val startHour: Int = 1,
    val endHour: Int = 7,
    val allowMeteredOverride: Boolean = false,
)

@Serializable
data class AppSettings(
    val themePreset: AppThemePreset = AppThemePreset.OBSIDIAN,
    val progressBarStyle: ProgressBarStyle = ProgressBarStyle.SHIMMER_FLOW,
    val glassBlurIntensity: Float = 0.78f,
    val wifiOnlyDownloads: Boolean = false,
    val warnOnCellular: Boolean = true,
    val cellularWarnThresholdMb: Int = 100,
    val maxConcurrentDownloads: Int = 3,
    val maxConcurrentYtDownloads: Int = 3,
    val downloadThreads: Int = 4,
    val contentViewMode: ContentViewMode = ContentViewMode.COMPACT,
    val speedLimitKbps: Int = 0,
    val autoStopSeedingOnComplete: Boolean = true,
    val clipboardAutoDetect: Boolean = true,
    val defaultDownloadDirectory: String = "Download/FlowBox",
    val defaultFormatId: String = MediaFormatOption.PRESET_1080P_MP4.id,
    val defaultAutoArchiveRuleId: String? = null,
    val playlistMinTracks: Int = 1,
    val playlistMaxTracks: Int = 25,
    val schedulePolicy: SchedulePolicy = SchedulePolicy(),
    val ytDlpVersion: String = "bundled",
    val ytDlpLastUpdatedMillis: Long = 0L,
    val autoUpdateYtDlp: Boolean = true,
    val cloudSortField: CloudSortField = CloudSortField.NAME,
    val cloudSortDirection: SortDirection = SortDirection.ASCENDING,
)
