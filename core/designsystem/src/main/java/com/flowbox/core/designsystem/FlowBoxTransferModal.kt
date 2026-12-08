package com.flowbox.core.designsystem

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.CloudUpload
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import com.flowbox.core.model.CloudTransferStatus
import com.flowbox.core.model.CloudTransferTask
import com.flowbox.core.model.ProgressBarStyle
import java.util.Locale

@Composable
fun CloudUploadProgressModal(
    tasks: List<CloudTransferTask>,
    progressBarStyle: ProgressBarStyle,
    onCancelTask: (String) -> Unit,
    onCancelAllActive: () -> Unit,
    onHide: () -> Unit,
) {
    if (tasks.isEmpty()) return
    val colors = LocalFlowBoxColors.current

    val activeTasks = tasks.filter {
        it.status == CloudTransferStatus.QUEUED || it.status == CloudTransferStatus.RUNNING
    }
    val completedCount = tasks.count { it.status == CloudTransferStatus.COMPLETED }
    val failedCount = tasks.count { it.status == CloudTransferStatus.FAILED }
    val cancelledCount = tasks.count { it.status == CloudTransferStatus.CANCELLED }
    val hasActive = activeTasks.isNotEmpty()
    val totalSpeedBytesPerSec = activeTasks
        .filter { it.status == CloudTransferStatus.RUNNING }
        .sumOf { it.speedBytesPerSec }

    val knownTotalBytes = tasks.sumOf { it.totalBytes.coerceAtLeast(0L) }
    val knownTransferredBytes = tasks.sumOf { task ->
        when (task.status) {
            CloudTransferStatus.COMPLETED -> task.totalBytes.coerceAtLeast(task.transferredBytes)
            CloudTransferStatus.QUEUED, CloudTransferStatus.RUNNING -> task.transferredBytes.coerceAtLeast(0L)
            else -> task.transferredBytes.coerceAtLeast(0L)
        }
    }
    val overallProgress = when {
        knownTotalBytes > 0L -> (knownTransferredBytes.toFloat() / knownTotalBytes.toFloat()).coerceIn(0f, 1f)
        completedCount == tasks.size -> 1f
        else -> 0f
    }

    val headerTitle = when {
        hasActive -> "正在上傳至雲端（${tasks.size} 項）"
        failedCount > 0 -> "上傳完成（$failedCount 項失敗）"
        cancelledCount == tasks.size -> "上傳已取消"
        else -> "全部上傳完成"
    }

    Dialog(onDismissRequest = onHide) {
        FlowBoxGlassCard(
            modifier = Modifier.fillMaxWidth(),
            cornerRadius = 22.dp,
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    val iconTint = when {
                        hasActive -> colors.primary
                        failedCount > 0 -> Color(0xFFFF453A)
                        else -> Color(0xFF34D399)
                    }
                    val headerIcon = when {
                        hasActive -> Icons.Rounded.CloudUpload
                        failedCount > 0 -> Icons.Rounded.ErrorOutline
                        else -> Icons.Rounded.CheckCircle
                    }
                    Box(
                        modifier = Modifier
                            .size(36.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(iconTint.copy(alpha = 0.16f)),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(headerIcon, contentDescription = null, tint = iconTint, modifier = Modifier.size(20.dp))
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = headerTitle,
                            fontSize = 15.sp,
                            fontWeight = FontWeight.Bold,
                            color = colors.onBackground,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        val summarySub = buildString {
                            if (knownTotalBytes > 0L) {
                                append("${formatTransferBytes(knownTransferredBytes)} / ${formatTransferBytes(knownTotalBytes)} · ${(overallProgress * 100).toInt()}%")
                            } else {
                                append("已完成 $completedCount / ${tasks.size}")
                            }
                            if (hasActive && totalSpeedBytesPerSec > 0L) {
                                append(" · ${formatTransferSpeed(totalSpeedBytesPerSec)}")
                            }
                        }
                        Text(
                            text = summarySub,
                            fontSize = 12.sp,
                            color = colors.onSurfaceMuted,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    IconButton(
                        onClick = onHide,
                        modifier = Modifier.size(28.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Close,
                            contentDescription = "隱藏視窗",
                            tint = colors.onSurfaceMuted,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                }

                FlowBoxDynamicProgressBar(
                    progress = overallProgress,
                    style = progressBarStyle,
                    isActive = hasActive,
                    modifier = Modifier.fillMaxWidth(),
                )

                HorizontalDivider(color = colors.glassBorder.copy(alpha = 0.6f))

                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 220.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    items(tasks, key = { it.id }) { task ->
                        val isTaskActive = task.status == CloudTransferStatus.QUEUED ||
                            task.status == CloudTransferStatus.RUNNING
                        val statusColor = when (task.status) {
                            CloudTransferStatus.RUNNING -> colors.primary
                            CloudTransferStatus.QUEUED -> colors.secondary
                            CloudTransferStatus.COMPLETED -> Color(0xFF34D399)
                            CloudTransferStatus.FAILED -> Color(0xFFFF453A)
                            CloudTransferStatus.CANCELLED -> colors.onSurfaceMuted
                        }
                        val statusLabel = when (task.status) {
                            CloudTransferStatus.QUEUED -> if (task.errorMessage?.contains("Wi-Fi") == true) "等待 Wi-Fi" else "排隊中"
                            CloudTransferStatus.RUNNING -> if (task.totalBytes > 0L) {
                                "${(task.progress * 100).toInt()}% · ${formatTransferBytes(task.transferredBytes)}"
                            } else {
                                "上傳中 ${formatTransferBytes(task.transferredBytes)}"
                            }
                            CloudTransferStatus.COMPLETED -> "已完成"
                            CloudTransferStatus.FAILED -> "失敗"
                            CloudTransferStatus.CANCELLED -> "已取消"
                        }

                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = colors.glassSurface.copy(alpha = 0.65f),
                            border = BorderStroke(0.5.dp, colors.glassBorder),
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 10.dp, vertical = 8.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    Text(
                                        text = task.fileName,
                                        fontSize = 12.5.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        color = colors.onBackground,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f),
                                    )
                                    Text(
                                        text = statusLabel,
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.Medium,
                                        color = statusColor,
                                        maxLines = 1,
                                        softWrap = false,
                                    )
                                    if (isTaskActive) {
                                        Box(
                                            modifier = Modifier
                                                .size(22.dp)
                                                .clip(CircleShape)
                                                .background(Color(0xFFFF453A).copy(alpha = 0.14f))
                                                .clickable { onCancelTask(task.id) },
                                            contentAlignment = Alignment.Center,
                                        ) {
                                            Icon(
                                                imageVector = Icons.Rounded.Close,
                                                contentDescription = "取消此項目",
                                                tint = Color(0xFFFF453A),
                                                modifier = Modifier.size(13.dp),
                                            )
                                        }
                                    }
                                }
                                if (isTaskActive) {
                                    FlowBoxTransferProgressBarWithTelemetry(
                                        progress = task.progress,
                                        style = progressBarStyle,
                                        isActive = task.status == CloudTransferStatus.RUNNING,
                                        transferredBytes = task.transferredBytes,
                                        totalBytes = task.totalBytes,
                                        speedBytesPerSec = task.speedBytesPerSec,
                                        modifier = Modifier.fillMaxWidth(),
                                    )
                                }
                                if (task.errorMessage != null && task.status == CloudTransferStatus.FAILED) {
                                    Text(
                                        text = task.errorMessage.orEmpty(),
                                        fontSize = 11.sp,
                                        lineHeight = 14.sp,
                                        color = Color(0xFFFF453A),
                                        maxLines = 3,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }
                        }
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    if (hasActive) {
                        OutlinedButton(
                            onClick = onCancelAllActive,
                            modifier = Modifier
                                .weight(1f)
                                .height(42.dp),
                            shape = RoundedCornerShape(12.dp),
                            border = BorderStroke(1.dp, Color(0xFFFF453A).copy(alpha = 0.55f)),
                            colors = ButtonDefaults.outlinedButtonColors(contentColor = Color(0xFFFF453A)),
                        ) {
                            Icon(Icons.Rounded.Close, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("取消上傳", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
                        }
                    }
                    Button(
                        onClick = onHide,
                        modifier = Modifier
                            .weight(1f)
                            .height(42.dp),
                        shape = RoundedCornerShape(12.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = colors.primary),
                    ) {
                        Icon(Icons.Rounded.VisibilityOff, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text(
                            text = if (hasActive) "隱藏" else "關閉",
                            fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                        )
                    }
                }
            }
        }
    }
}

private fun formatTransferBytes(bytes: Long): String {
    if (bytes <= 0L) return "0 B"
    val kb = bytes / 1024.0
    if (kb < 1024.0) return String.format(Locale.US, "%.1f KB", kb)
    val mb = kb / 1024.0
    if (mb < 1024.0) return String.format(Locale.US, "%.1f MB", mb)
    val gb = mb / 1024.0
    return String.format(Locale.US, "%.2f GB", gb)
}
