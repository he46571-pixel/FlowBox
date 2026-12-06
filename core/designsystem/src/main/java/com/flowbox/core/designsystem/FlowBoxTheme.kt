package com.flowbox.core.designsystem

import android.os.Build
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.flowbox.core.model.AppThemePreset
import com.flowbox.core.model.ProgressBarStyle
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.HazeStyle
import dev.chrisbanes.haze.HazeTint
import dev.chrisbanes.haze.haze
import dev.chrisbanes.haze.hazeChild

@Immutable
data class FlowBoxColors(
    val preset: AppThemePreset,
    val isDark: Boolean,
    val background: Color,
    val glassSurface: Color,
    val glassBorder: Color,
    val primary: Color,
    val secondary: Color,
    val onBackground: Color,
    val onSurfaceMuted: Color,
    val specularHighlight: Color = glassBorder,
    val surfaceElevated: Color = glassSurface,
    val trackBackground: Color = glassBorder,
    val success: Color = Color(0xFF34D399),
    val warning: Color = Color(0xFFFBBF24),
    val error: Color = Color(0xFFF87171),
)

object FlowBoxPalettes {
    val Obsidian = FlowBoxColors(
        preset = AppThemePreset.OBSIDIAN,
        isDark = true,
        background = Color(0xFF0B0D12),
        glassSurface = Color(0xAD1C202A),
        glassBorder = Color(0x2EFFFFFF),
        primary = Color(0xFF38BDF8),
        secondary = Color(0xFF818CF8),
        onBackground = Color(0xFFF8FAFC),
        onSurfaceMuted = Color(0xFF94A3B8),
        specularHighlight = Color(0x52FFFFFF),
        surfaceElevated = Color(0xCC161A24),
        trackBackground = Color(0x26FFFFFF),
        success = Color(0xFF34D399),
        warning = Color(0xFFFBBF24),
        error = Color(0xFFF87171),
    )

    val Porcelain = FlowBoxColors(
        preset = AppThemePreset.PORCELAIN,
        isDark = false,
        background = Color(0xFFF2F4F8),
        glassSurface = Color(0xBDFFFFFF),
        glassBorder = Color(0x99FFFFFF),
        primary = Color(0xFF007AFF),
        secondary = Color(0xFF34C7F9),
        onBackground = Color(0xFF0F172A),
        onSurfaceMuted = Color(0xFF64748B),
        specularHighlight = Color(0xEBFFFFFF),
        surfaceElevated = Color(0xE6FFFFFF),
        trackBackground = Color(0x1A0F172A),
        success = Color(0xFF34C759),
        warning = Color(0xFFFF9500),
        error = Color(0xFFFF3B30),
    )

    val MilkTea = FlowBoxColors(
        preset = AppThemePreset.MILK_TEA,
        isDark = false,
        background = Color(0xFFF5EFE6),
        glassSurface = Color(0xC2FFFAF2),
        glassBorder = Color(0x88E3B792),
        primary = Color(0xFFB67B52),
        secondary = Color(0xFFE3B792),
        onBackground = Color(0xFF3B281E),
        onSurfaceMuted = Color(0xFF7D6252),
        specularHighlight = Color(0xE6FFFDF9),
        surfaceElevated = Color(0xEBFFFAF2),
        trackBackground = Color(0x22B67B52),
        success = Color(0xFF5A9A6E),
        warning = Color(0xFFD9933B),
        error = Color(0xFFC95B4B),
    )

    val Matcha = FlowBoxColors(
        preset = AppThemePreset.MATCHA,
        isDark = false,
        background = Color(0xFFEFF4EE),
        glassSurface = Color(0xBDF8FCF7),
        glassBorder = Color(0x8895C09A),
        primary = Color(0xFF5E8B64),
        secondary = Color(0xFF95C09A),
        onBackground = Color(0xFF1F3323),
        onSurfaceMuted = Color(0xFF5A725E),
        specularHighlight = Color(0xEBFFFFFF),
        surfaceElevated = Color(0xEBF8FCF7),
        trackBackground = Color(0x225E8B64),
        success = Color(0xFF478A57),
        warning = Color(0xFFC89138),
        error = Color(0xFFC85A53),
    )

    fun forPreset(preset: AppThemePreset): FlowBoxColors = when (preset) {
        AppThemePreset.OBSIDIAN -> Obsidian
        AppThemePreset.PORCELAIN -> Porcelain
        AppThemePreset.MILK_TEA -> MilkTea
        AppThemePreset.MATCHA -> Matcha
    }

    fun displayNameFor(preset: AppThemePreset): String = when (preset) {
        AppThemePreset.OBSIDIAN -> "深色 Obsidian"
        AppThemePreset.PORCELAIN -> "淺色 Porcelain"
        AppThemePreset.MILK_TEA -> "奶茶色 Milk Tea"
        AppThemePreset.MATCHA -> "抹茶色 Matcha"
    }

    fun recommendedProgressStyleFor(preset: AppThemePreset): ProgressBarStyle = when (preset) {
        AppThemePreset.OBSIDIAN -> ProgressBarStyle.SHIMMER_FLOW
        AppThemePreset.PORCELAIN -> ProgressBarStyle.LIQUID_WAVE
        AppThemePreset.MILK_TEA -> ProgressBarStyle.SOFT_PULSE
        AppThemePreset.MATCHA -> ProgressBarStyle.LIQUID_WAVE
    }
}

val LocalFlowBoxColors = staticCompositionLocalOf { FlowBoxPalettes.Obsidian }
val LocalHazeState = compositionLocalOf<HazeState?> { null }
val LocalGlassBlurIntensity = staticCompositionLocalOf { 0.78f }

@Composable
fun FlowBoxTheme(
    preset: AppThemePreset = AppThemePreset.OBSIDIAN,
    glassBlurIntensity: Float = 0.78f,
    hazeState: HazeState? = null,
    content: @Composable () -> Unit,
) {
    val palette = FlowBoxPalettes.forPreset(preset)
    val colorScheme = if (palette.isDark) {
        darkColorScheme(
            primary = palette.primary,
            secondary = palette.secondary,
            background = palette.background,
            surface = palette.surfaceElevated,
            onPrimary = Color.White,
            onSecondary = Color.White,
            onBackground = palette.onBackground,
            onSurface = palette.onBackground,
            onSurfaceVariant = palette.onSurfaceMuted,
            outline = palette.glassBorder,
            error = palette.error,
        )
    } else {
        lightColorScheme(
            primary = palette.primary,
            secondary = palette.secondary,
            background = palette.background,
            surface = palette.surfaceElevated,
            onPrimary = Color.White,
            onSecondary = palette.onBackground,
            onBackground = palette.onBackground,
            onSurface = palette.onBackground,
            onSurfaceVariant = palette.onSurfaceMuted,
            outline = palette.glassBorder,
            error = palette.error,
        )
    }

    CompositionLocalProvider(
        LocalFlowBoxColors provides palette,
        LocalGlassBlurIntensity provides glassBlurIntensity.coerceIn(0f, 1f),
        LocalHazeState provides hazeState,
    ) {
        MaterialTheme(
            colorScheme = colorScheme,
            content = content,
        )
    }
}

/**
 * Ambient gradient backdrop that provides rich specular depth behind frosted glass cards
 * and registers as a Haze source when [hazeState] is provided.
 */
@Composable
fun FlowBoxAmbientBackground(
    modifier: Modifier = Modifier,
    hazeState: HazeState? = LocalHazeState.current,
    content: @Composable BoxScope.() -> Unit,
) {
    val colors = LocalFlowBoxColors.current
    val sourceModifier = if (hazeState != null) {
        Modifier.haze(state = hazeState)
    } else {
        Modifier
    }

    Box(modifier = modifier.background(colors.background)) {
        Canvas(
            modifier = Modifier
                .fillMaxSize()
                .then(sourceModifier),
        ) {
            drawRect(color = colors.background)
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(
                        colors.primary.copy(alpha = if (colors.isDark) 0.14f else 0.12f),
                        Color.Transparent,
                    ),
                    center = Offset(size.width * 0.18f, size.height * 0.14f),
                    radius = size.maxDimension * 0.55f,
                ),
                radius = size.maxDimension * 0.55f,
                center = Offset(size.width * 0.18f, size.height * 0.14f),
            )
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(
                        colors.secondary.copy(alpha = if (colors.isDark) 0.12f else 0.10f),
                        Color.Transparent,
                    ),
                    center = Offset(size.width * 0.85f, size.height * 0.42f),
                    radius = size.maxDimension * 0.5f,
                ),
                radius = size.maxDimension * 0.5f,
                center = Offset(size.width * 0.85f, size.height * 0.42f),
            )
        }
        content()
    }
}

@Composable
fun FlowBoxGlassCard(
    modifier: Modifier = Modifier,
    cornerRadius: Dp = 22.dp,
    blurIntensity: Float? = null,
    tintColor: Color? = null,
    borderColor: Color? = null,
    useHazeBackdrop: Boolean = true,
    content: @Composable BoxScope.() -> Unit,
) {
    val colors = LocalFlowBoxColors.current
    val hazeState = LocalHazeState.current
    val intensity = (blurIntensity ?: LocalGlassBlurIntensity.current).coerceIn(0f, 1f)
    val shape = RoundedCornerShape(cornerRadius)
    val effectiveTint = tintColor ?: colors.glassSurface
    val effectiveBorder = borderColor ?: colors.glassBorder
    val canBlurWithHaze = useHazeBackdrop &&
        hazeState != null &&
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
        intensity > 0.02f

    val specularBorderBrush = Brush.verticalGradient(
        colors = listOf(
            colors.specularHighlight,
            effectiveBorder,
            effectiveBorder.copy(alpha = effectiveBorder.alpha * 0.55f),
        ),
    )

    val glassModifier = if (canBlurWithHaze) {
        val blurRadius = (6f + intensity * 22f).dp
        val style = HazeStyle(
            backgroundColor = colors.background,
            tint = HazeTint(color = effectiveTint.copy(alpha = (effectiveTint.alpha * 0.88f).coerceIn(0.35f, 0.92f))),
            blurRadius = blurRadius,
            noiseFactor = 0.06f,
            fallbackTint = HazeTint(color = effectiveTint),
        )
        Modifier
            .clip(shape)
            .hazeChild(state = checkNotNull(hazeState), style = style) {
                blurEnabled = true
            }
    } else {
        Modifier
            .clip(shape)
            .background(
                brush = Brush.verticalGradient(
                    colors = listOf(
                        effectiveTint,
                        colors.surfaceElevated.copy(alpha = effectiveTint.alpha),
                    ),
                ),
            )
    }

    Box(
        modifier = modifier
            .then(glassModifier)
            .border(width = 0.5.dp, brush = specularBorderBrush, shape = shape),
        content = content,
    )
}
