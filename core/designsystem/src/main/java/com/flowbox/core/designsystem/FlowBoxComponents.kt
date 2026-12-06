package com.flowbox.core.designsystem

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

internal fun estimateDisplayUnits(label: String): Int {
    var units = 0
    for (ch in label) {
        units += if (ch.code > 0x7F) 2 else 1
    }
    return units
}

internal fun shouldUseAdaptiveSegments(options: List<String>): Boolean {
    if (options.size > 3) return true
    var totalUnits = 0
    for (option in options) {
        val units = estimateDisplayUnits(option)
        if (units > 8) return true
        totalUnits += units
    }
    return totalUnits > 24
}

/**
 * iOS-style capsule segmented control with smooth animated selection highlight.
 * Uses adaptive wrapping when options exceed 3 items or contain longer labels so text never truncates.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun FlowBoxSegmentedControl(
    options: List<String>,
    selectedIndex: Int,
    onSelectedIndexChange: (Int) -> Unit,
    modifier: Modifier = Modifier,
    accentSelection: Boolean = false,
) {
    val colors = LocalFlowBoxColors.current
    val useAdaptive = shouldUseAdaptiveSegments(options)
    val trackShape = RoundedCornerShape(if (useAdaptive) 18.dp else 99.dp)

    Box(
        modifier = modifier
            .fillMaxWidth()
            .clip(trackShape)
            .background(colors.trackBackground)
            .border(0.5.dp, colors.glassBorder, trackShape)
            .padding(4.dp),
    ) {
        if (useAdaptive) {
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                options.forEachIndexed { index, label ->
                    SegmentedOptionPill(
                        label = label,
                        selected = index == selectedIndex,
                        accentSelection = accentSelection,
                        onClick = { onSelectedIndexChange(index) },
                        horizontalPadding = 12.dp,
                    )
                }
            }
        } else {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                options.forEachIndexed { index, label ->
                    SegmentedOptionPill(
                        label = label,
                        selected = index == selectedIndex,
                        accentSelection = accentSelection,
                        onClick = { onSelectedIndexChange(index) },
                        modifier = Modifier.weight(1f),
                        horizontalPadding = 8.dp,
                    )
                }
            }
        }
    }
}

@Composable
private fun SegmentedOptionPill(
    label: String,
    selected: Boolean,
    accentSelection: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    horizontalPadding: androidx.compose.ui.unit.Dp = 10.dp,
) {
    val colors = LocalFlowBoxColors.current
    val targetBg = when {
        !selected -> Color.Transparent
        accentSelection -> colors.primary
        else -> colors.surfaceElevated
    }
    val targetFg = when {
        !selected -> colors.onSurfaceMuted
        accentSelection -> if (colors.isDark) Color(0xFF07111A) else Color.White
        else -> colors.onBackground
    }
    val bg by animateColorAsState(
        targetValue = targetBg,
        animationSpec = tween(durationMillis = 180),
        label = "segment_bg",
    )
    val fg by animateColorAsState(
        targetValue = targetFg,
        animationSpec = tween(durationMillis = 180),
        label = "segment_fg",
    )

    Box(
        modifier = modifier
            .clip(RoundedCornerShape(99.dp))
            .background(bg)
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onClick,
            )
            .padding(vertical = 8.dp, horizontal = horizontalPadding),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = label,
            color = fg,
            fontSize = 12.sp,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
            maxLines = 1,
            softWrap = false,
        )
    }
}

/**
 * Pill-shaped iOS glass or primary CTA button.
 */
@Composable
fun FlowBoxGlassPillButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    isPrimary: Boolean = false,
    enabled: Boolean = true,
    contentPadding: PaddingValues = PaddingValues(horizontal = 16.dp, vertical = 9.dp),
) {
    val colors = LocalFlowBoxColors.current
    val shape = RoundedCornerShape(99.dp)
    val contentAlpha = if (enabled) 1f else 0.48f

    val bgModifier = if (isPrimary) {
        Modifier.background(
            brush = Brush.horizontalGradient(
                colors = listOf(
                    colors.primary.copy(alpha = contentAlpha),
                    colors.secondary.copy(alpha = contentAlpha),
                ),
            ),
            shape = shape,
        )
    } else {
        Modifier
            .background(colors.glassSurface.copy(alpha = colors.glassSurface.alpha * contentAlpha), shape)
            .border(0.5.dp, colors.glassBorder, shape)
    }

    val fgColor = if (isPrimary) {
        if (colors.isDark) Color(0xFF07111A) else Color.White
    } else {
        colors.onBackground.copy(alpha = contentAlpha)
    }

    Row(
        modifier = modifier
            .clip(shape)
            .then(bgModifier)
            .clickable(enabled = enabled, onClick = onClick)
            .padding(contentPadding),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center,
    ) {
        if (icon != null) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = fgColor,
                modifier = Modifier.size(16.dp),
            )
            Spacer(modifier = Modifier.width(6.dp))
        }
        Text(
            text = text,
            color = fgColor,
            fontSize = 13.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/**
 * Circular frosted-glass icon button matching iOS top-bar controls (settings gear, back, add).
 */
@Composable
fun FlowBoxCircleIconButton(
    icon: ImageVector,
    contentDescription: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    tint: Color? = null,
) {
    val colors = LocalFlowBoxColors.current
    Box(
        modifier = modifier
            .size(38.dp)
            .clip(CircleShape)
            .background(colors.glassSurface)
            .border(0.5.dp, colors.glassBorder, CircleShape)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = contentDescription,
            tint = tint ?: colors.onBackground,
            modifier = Modifier.size(19.dp),
        )
    }
}

/**
 * iOS-style top header bar with large/medium title, optional subtitle, and trailing glass actions.
 */
@Composable
fun FlowBoxHeaderBar(
    title: String,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    leadingContent: (@Composable () -> Unit)? = null,
    trailingContent: (@Composable RowScope.() -> Unit)? = null,
) {
    val colors = LocalFlowBoxColors.current
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Row(
            modifier = Modifier.weight(1f),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            if (leadingContent != null) {
                leadingContent()
            }
            Column {
                Text(
                    text = title,
                    color = colors.onBackground,
                    fontSize = 24.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (!subtitle.isNullOrBlank()) {
                    Spacer(modifier = Modifier.height(2.dp))
                    Text(
                        text = subtitle,
                        color = colors.onSurfaceMuted,
                        fontSize = 12.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }

        if (trailingContent != null) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                content = trailingContent,
            )
        }
    }
}

@Composable
fun FlowBoxSectionHeader(
    title: String,
    modifier: Modifier = Modifier,
    trailingLabel: String? = null,
) {
    val colors = LocalFlowBoxColors.current
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 4.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = title,
            color = colors.onSurfaceMuted,
            fontSize = 13.sp,
            fontWeight = FontWeight.SemiBold,
        )
        if (!trailingLabel.isNullOrBlank()) {
            Text(
                text = trailingLabel,
                color = colors.primary,
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold,
            )
        }
    }
}
