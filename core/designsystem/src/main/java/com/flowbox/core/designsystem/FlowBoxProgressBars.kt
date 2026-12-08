package com.flowbox.core.designsystem

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.flowbox.core.model.ProgressBarStyle
import java.util.Locale
import kotlin.math.PI
import kotlin.math.sin

/**
 * Clamps raw progress values into [0f, 1f], safely converting NaN/negative values to 0f.
 */
fun clampProgress(progress: Float): Float =
    if (progress.isNaN()) 0f else progress.coerceIn(0f, 1f)

fun ProgressBarStyle.displayLabel(): String = when (this) {
    ProgressBarStyle.SHIMMER_FLOW -> "流光漸層條"
    ProgressBarStyle.LIQUID_WAVE -> "液態水波膠囊"
    ProgressBarStyle.SOFT_PULSE -> "柔霧脈衝條"
}

fun formatTransferSpeed(bytesPerSec: Long): String {
    if (bytesPerSec <= 0L) return "0 B/s"
    val kb = bytesPerSec / 1024.0
    if (kb < 1024.0) return String.format(Locale.US, "%.0f KB/s", kb.coerceAtLeast(1.0))
    val mb = kb / 1024.0
    if (mb < 1024.0) return String.format(Locale.US, "%.1f MB/s", mb)
    val gb = mb / 1024.0
    return String.format(Locale.US, "%.2f GB/s", gb)
}

fun formatTransferSize(bytes: Long): String {
    if (bytes <= 0L) return "0 B"
    val kb = bytes / 1024.0
    if (kb < 1024.0) return String.format(Locale.US, "%.1f KB", kb)
    val mb = kb / 1024.0
    if (mb < 1024.0) return String.format(Locale.US, "%.1f MB", mb)
    val gb = mb / 1024.0
    return String.format(Locale.US, "%.2f GB", gb)
}

@Composable
fun FlowBoxDynamicProgressBar(
    progress: Float,
    style: ProgressBarStyle,
    modifier: Modifier = Modifier,
    isActive: Boolean = true,
    barHeight: Dp? = null,
) {
    val colors = LocalFlowBoxColors.current
    val targetProgress = clampProgress(progress)
    val animatedProgress by animateFloatAsState(
        targetValue = targetProgress,
        animationSpec = tween(durationMillis = 280, easing = FastOutSlowInEasing),
        label = "flowbox_progress_value",
    )

    val transition = rememberInfiniteTransition(label = "flowbox_progress_anim")
    val shimmerPhase by transition.animateFloat(
        initialValue = -0.35f,
        targetValue = 1.35f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1650, easing = LinearEasing),
            repeatMode = RepeatMode.Restart,
        ),
        label = "shimmer_phase",
    )
    val wavePhase by transition.animateFloat(
        initialValue = 0f,
        targetValue = (2.0 * PI).toFloat(),
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1900, easing = LinearEasing),
            repeatMode = RepeatMode.Restart,
        ),
        label = "wave_phase",
    )
    val pulseFactor by transition.animateFloat(
        initialValue = 0.45f,
        targetValue = 1.0f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1300, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "pulse_factor",
    )

    val defaultHeight = barHeight ?: when (style) {
        ProgressBarStyle.LIQUID_WAVE -> 12.dp
        ProgressBarStyle.SHIMMER_FLOW,
        ProgressBarStyle.SOFT_PULSE,
        -> 9.dp
    }

    Canvas(
        modifier = modifier
            .fillMaxWidth()
            .height(defaultHeight)
            .clip(RoundedCornerShape(99.dp)),
    ) {
        val cornerPx = size.height / 2f
        val capsulePath = Path().apply {
            addRoundRect(
                RoundRect(
                    rect = Rect(0f, 0f, size.width, size.height),
                    cornerRadius = CornerRadius(cornerPx, cornerPx),
                ),
            )
        }

        // Base translucent track
        drawRoundRect(
            color = colors.trackBackground,
            cornerRadius = CornerRadius(cornerPx, cornerPx),
        )

        if (animatedProgress <= 0.001f || size.width <= 0f || size.height <= 0f) {
            return@Canvas
        }

        val fillWidth = (size.width * animatedProgress).coerceIn(size.height * 0.6f, size.width)

        when (style) {
            ProgressBarStyle.SHIMMER_FLOW -> drawShimmerFlow(
                capsulePath = capsulePath,
                fillWidth = fillWidth,
                cornerPx = cornerPx,
                shimmerPhase = if (isActive) shimmerPhase else -1f,
                isActive = isActive,
                colors = colors,
            )

            ProgressBarStyle.LIQUID_WAVE -> drawLiquidWave(
                capsulePath = capsulePath,
                fillWidth = fillWidth,
                wavePhase = if (isActive) wavePhase else 0f,
                colors = colors,
            )

            ProgressBarStyle.SOFT_PULSE -> drawSoftPulse(
                capsulePath = capsulePath,
                fillWidth = fillWidth,
                cornerPx = cornerPx,
                pulseFactor = if (isActive) pulseFactor else 0.55f,
                isActive = isActive,
                colors = colors,
            )
        }
    }
}

private fun DrawScope.drawShimmerFlow(
    capsulePath: Path,
    fillWidth: Float,
    cornerPx: Float,
    shimmerPhase: Float,
    isActive: Boolean,
    colors: FlowBoxColors,
) {
    clipPath(capsulePath) {
        drawRoundRect(
            brush = Brush.horizontalGradient(
                colors = listOf(colors.primary, colors.secondary),
                startX = 0f,
                endX = fillWidth.coerceAtLeast(1f),
            ),
            topLeft = Offset.Zero,
            size = Size(fillWidth, size.height),
            cornerRadius = CornerRadius(cornerPx, cornerPx),
        )

        if (isActive && shimmerPhase >= -0.35f) {
            val shimmerWidth = (fillWidth * 0.36f).coerceAtLeast(size.height * 2.4f)
            val center = fillWidth * shimmerPhase
            drawRect(
                brush = Brush.horizontalGradient(
                    colors = listOf(
                        Color.Transparent,
                        Color.White.copy(alpha = if (colors.isDark) 0.42f else 0.52f),
                        Color.Transparent,
                    ),
                    startX = center - shimmerWidth / 2f,
                    endX = center + shimmerWidth / 2f,
                ),
                topLeft = Offset.Zero,
                size = Size(fillWidth, size.height),
            )
        }
    }

    // Luminous tip dot
    val tipX = (fillWidth - cornerPx * 0.65f).coerceIn(cornerPx, size.width - cornerPx)
    val tipCenter = Offset(tipX, size.height / 2f)
    if (isActive) {
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(
                    Color.White.copy(alpha = 0.85f),
                    colors.primary.copy(alpha = 0.45f),
                    Color.Transparent,
                ),
                center = tipCenter,
                radius = size.height * 1.15f,
            ),
            radius = size.height * 1.15f,
            center = tipCenter,
        )
    }
    drawCircle(
        color = Color.White,
        radius = size.height * 0.36f,
        center = tipCenter,
    )
}

private fun DrawScope.drawLiquidWave(
    capsulePath: Path,
    fillWidth: Float,
    wavePhase: Float,
    colors: FlowBoxColors,
) {
    clipPath(capsulePath) {
        val amplitude = (size.height * 0.22f).coerceAtMost(4f)
        val waveRightBase = fillWidth

        // Primary liquid wave with undulating leading edge and surface ripple
        val primaryWave = Path().apply {
            moveTo(0f, 0f)
            val steps = 16
            for (i in 0..steps) {
                val t = i / steps.toFloat()
                val y = size.height * t
                val xOffset = sin(wavePhase + t * PI.toFloat() * 1.6f) * amplitude
                val x = (waveRightBase + xOffset).coerceIn(0f, size.width)
                lineTo(x, y)
            }
            lineTo(0f, size.height)
            close()
        }

        drawPath(
            path = primaryWave,
            brush = Brush.horizontalGradient(
                colors = listOf(colors.primary, colors.secondary),
                startX = 0f,
                endX = (fillWidth + amplitude).coerceAtLeast(1f),
            ),
        )

        // Secondary translucent wave crest
        val secondaryWave = Path().apply {
            moveTo(0f, size.height * 0.42f)
            val xSamples = 20
            for (i in 0..xSamples) {
                val t = i / xSamples.toFloat()
                val x = fillWidth * t
                val y = size.height * 0.50f +
                    sin(wavePhase * 1.2f + t * PI.toFloat() * 3.0f) * (size.height * 0.16f)
                lineTo(x, y)
            }
            lineTo(fillWidth, size.height)
            lineTo(0f, size.height)
            close()
        }

        drawPath(
            path = secondaryWave,
            color = colors.secondary.copy(alpha = 0.35f),
        )

        // Subtle glass top highlight inside filled liquid
        drawRect(
            brush = Brush.verticalGradient(
                colors = listOf(
                    Color.White.copy(alpha = 0.34f),
                    Color.Transparent,
                ),
                startY = 0f,
                endY = size.height * 0.45f,
            ),
            topLeft = Offset.Zero,
            size = Size(fillWidth, size.height * 0.45f),
        )
    }
}

private fun DrawScope.drawSoftPulse(
    capsulePath: Path,
    fillWidth: Float,
    cornerPx: Float,
    pulseFactor: Float,
    isActive: Boolean,
    colors: FlowBoxColors,
) {
    clipPath(capsulePath) {
        drawRoundRect(
            brush = Brush.horizontalGradient(
                colors = listOf(
                    colors.primary.copy(alpha = 0.85f + 0.15f * pulseFactor),
                    colors.secondary,
                ),
                startX = 0f,
                endX = fillWidth.coerceAtLeast(1f),
            ),
            topLeft = Offset.Zero,
            size = Size(fillWidth, size.height),
            cornerRadius = CornerRadius(cornerPx, cornerPx),
        )

        // Soft warm breathing glow wash
        if (isActive) {
            drawRect(
                brush = Brush.horizontalGradient(
                    colors = listOf(
                        Color.Transparent,
                        Color.White.copy(alpha = 0.25f * pulseFactor),
                    ),
                    startX = (fillWidth * 0.45f),
                    endX = fillWidth.coerceAtLeast(1f),
                ),
                topLeft = Offset.Zero,
                size = Size(fillWidth, size.height),
            )
        }
    }

    val dotX = (fillWidth - cornerPx * 0.65f).coerceIn(cornerPx, size.width - cornerPx)
    val dotCenter = Offset(dotX, size.height / 2f)
    val glowRadius = size.height * (0.9f + 0.65f * pulseFactor)
    drawCircle(
        brush = Brush.radialGradient(
            colors = listOf(
                colors.primary.copy(alpha = 0.55f * pulseFactor),
                Color.Transparent,
            ),
            center = dotCenter,
            radius = glowRadius,
        ),
        radius = glowRadius,
        center = dotCenter,
    )
    drawCircle(
        color = colors.primary,
        radius = size.height * (0.42f + 0.12f * pulseFactor),
        center = dotCenter,
    )
    drawCircle(
        color = Color.White.copy(alpha = 0.9f),
        radius = size.height * 0.22f,
        center = dotCenter,
    )
}

/**
 * 雲端傳輸進度條（含即時速度與進度疊加晶片）：
 * - 左側顯示百分比與已傳輸量（例如 `25% · 452.0 MB`）；
 * - 右側顯示即時速度（例如 `1.2 MB/s`），在暫停／排隊／完成時隱藏；
 * - 空間不足或大字體時優先保留「百分比」與「速度」，將已傳輸量放到第二行；
 * - 使用主題 `surfaceElevated` 半透明膠囊襯底與 `onBackground`／`primary` 文字，確保四種配色皆清晰可讀。
 */
@Composable
fun FlowBoxTransferProgressBarWithTelemetry(
    progress: Float,
    style: ProgressBarStyle,
    isActive: Boolean,
    transferredBytes: Long,
    totalBytes: Long,
    speedBytesPerSec: Long,
    modifier: Modifier = Modifier,
) {
    val colors = LocalFlowBoxColors.current
    val clampedProgress = clampProgress(progress)
    val percentText = "${(clampedProgress * 100).toInt()}%"
    val transferredText = if (transferredBytes > 0L) formatTransferSize(transferredBytes) else null
    val totalText = if (totalBytes > 0L) formatTransferSize(totalBytes) else null
    val leftFullText = when {
        totalBytes > 0L && transferredText != null -> "$percentText · $transferredText"
        transferredText != null -> transferredText
        else -> percentText
    }
    val speedText = if (isActive && speedBytesPerSec > 0L) formatTransferSpeed(speedBytesPerSec) else null
    val fontScale = LocalDensity.current.fontScale
    val barHeight = (23f * fontScale.coerceIn(1f, 1.45f)).dp

    BoxWithConstraints(modifier = modifier.fillMaxWidth()) {
        val effectiveWidthDp = maxWidth.value / fontScale.coerceAtLeast(1f)
        val showFullLeftOnBar = effectiveWidthDp >= 215f || speedText == null || transferredText == null
        val leftLabel = if (showFullLeftOnBar) leftFullText else percentText

        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(3.dp),
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(barHeight)
                    .clip(RoundedCornerShape(99.dp)),
            ) {
                FlowBoxDynamicProgressBar(
                    progress = clampedProgress,
                    style = style,
                    isActive = isActive,
                    barHeight = barHeight,
                    modifier = Modifier.matchParentSize(),
                )
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .align(Alignment.Center)
                        .padding(horizontal = 4.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(
                        modifier = Modifier
                            .weight(1f, fill = false)
                            .clip(RoundedCornerShape(99.dp))
                            .background(colors.surfaceElevated.copy(alpha = if (colors.isDark) 0.80f else 0.88f))
                            .border(0.5.dp, colors.glassBorder, RoundedCornerShape(99.dp))
                            .padding(horizontal = 7.dp, vertical = 1.dp),
                    ) {
                        Text(
                            text = leftLabel,
                            color = colors.onBackground,
                            fontSize = 10.sp,
                            lineHeight = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            softWrap = false,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    if (speedText != null) {
                        Spacer(modifier = Modifier.width(6.dp))
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(99.dp))
                                .background(colors.surfaceElevated.copy(alpha = if (colors.isDark) 0.86f else 0.92f))
                                .border(0.5.dp, colors.primary.copy(alpha = 0.55f), RoundedCornerShape(99.dp))
                                .padding(horizontal = 7.dp, vertical = 1.dp),
                        ) {
                            Text(
                                text = speedText,
                                color = colors.primary,
                                fontSize = 10.sp,
                                lineHeight = 12.sp,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                softWrap = false,
                            )
                        }
                    }
                }
            }

            if (!showFullLeftOnBar && transferredText != null) {
                val detailLine = if (totalText != null) "$transferredText / $totalText" else transferredText
                Text(
                    text = detailLine,
                    color = colors.onSurfaceMuted,
                    fontSize = 10.sp,
                    maxLines = 1,
                    softWrap = false,
                    modifier = Modifier.padding(start = 4.dp),
                )
            }
        }
    }
}
