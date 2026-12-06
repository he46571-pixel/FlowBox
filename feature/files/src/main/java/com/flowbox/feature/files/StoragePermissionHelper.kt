package com.flowbox.feature.files

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.Settings
import androidx.core.content.ContextCompat

data class StoragePermissionState(
    val hasAllFilesAccess: Boolean,
    val hasMediaStoreFallback: Boolean,
    val isAndroid11Plus: Boolean,
) {
    val needsPermissionBanner: Boolean
        get() = !hasAllFilesAccess

    val canReadMedia: Boolean
        get() = hasAllFilesAccess || hasMediaStoreFallback
}

object StoragePermissionHelper {

    fun checkPermissionState(context: Context): StoragePermissionState {
        val isAndroid11Plus = Build.VERSION.SDK_INT >= Build.VERSION_CODES.R
        val hasAllFilesAccess = if (isAndroid11Plus) {
            Environment.isExternalStorageManager()
        } else {
            hasPermission(context, Manifest.permission.READ_EXTERNAL_STORAGE) &&
                (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q ||
                    hasPermission(context, Manifest.permission.WRITE_EXTERNAL_STORAGE))
        }

        val hasMediaStoreFallback = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            hasPermission(context, Manifest.permission.READ_MEDIA_VIDEO) ||
                hasPermission(context, Manifest.permission.READ_MEDIA_IMAGES) ||
                hasPermission(context, Manifest.permission.READ_MEDIA_AUDIO)
        } else {
            hasPermission(context, Manifest.permission.READ_EXTERNAL_STORAGE)
        }

        return StoragePermissionState(
            hasAllFilesAccess = hasAllFilesAccess,
            hasMediaStoreFallback = hasMediaStoreFallback,
            isAndroid11Plus = isAndroid11Plus,
        )
    }

    fun createAllFilesAccessIntent(context: Context): Intent {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val appSpecificIntent = Intent(
                Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION,
                Uri.fromParts("package", context.packageName, null),
            )
            if (appSpecificIntent.resolveActivity(context.packageManager) != null) {
                return appSpecificIntent
            }
            return Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION)
        }
        return Intent(
            Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
            Uri.fromParts("package", context.packageName, null),
        )
    }

    fun runtimeFallbackPermissions(): Array<String> {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            arrayOf(
                Manifest.permission.READ_MEDIA_VIDEO,
                Manifest.permission.READ_MEDIA_IMAGES,
                Manifest.permission.READ_MEDIA_AUDIO,
            )
        } else {
            arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE)
        }
    }

    private fun hasPermission(context: Context, permission: String): Boolean {
        return ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED
    }
}
