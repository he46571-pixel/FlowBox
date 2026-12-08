package com.flowbox.core.designsystem

import androidx.compose.ui.graphics.Color
import com.flowbox.core.model.AppThemePreset
import com.flowbox.core.model.ProgressBarStyle
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FlowBoxDesignSystemTest {

    @Test
    fun `obsidian palette matches stitch design tokens`() {
        val palette = FlowBoxPalettes.forPreset(AppThemePreset.OBSIDIAN)
        assertTrue(palette.isDark)
        assertEquals(Color(0xFF0B0D12), palette.background)
        assertEquals(Color(0xFF38BDF8), palette.primary)
        assertEquals(Color(0xFF818CF8), palette.secondary)
        assertEquals(ProgressBarStyle.SHIMMER_FLOW, FlowBoxPalettes.recommendedProgressStyleFor(AppThemePreset.OBSIDIAN))
    }

    @Test
    fun `porcelain palette matches stitch design tokens`() {
        val palette = FlowBoxPalettes.forPreset(AppThemePreset.PORCELAIN)
        assertFalse(palette.isDark)
        assertEquals(Color(0xFFF2F4F8), palette.background)
        assertEquals(Color(0xFF007AFF), palette.primary)
        assertEquals(Color(0xFF34C7F9), palette.secondary)
        assertEquals(ProgressBarStyle.LIQUID_WAVE, FlowBoxPalettes.recommendedProgressStyleFor(AppThemePreset.PORCELAIN))
    }

    @Test
    fun `milk tea palette matches stitch design tokens`() {
        val palette = FlowBoxPalettes.forPreset(AppThemePreset.MILK_TEA)
        assertFalse(palette.isDark)
        assertEquals(Color(0xFFF5EFE6), palette.background)
        assertEquals(Color(0xFFB67B52), palette.primary)
        assertEquals(Color(0xFFE3B792), palette.secondary)
        assertEquals(ProgressBarStyle.SOFT_PULSE, FlowBoxPalettes.recommendedProgressStyleFor(AppThemePreset.MILK_TEA))
    }

    @Test
    fun `matcha palette matches stitch design tokens`() {
        val palette = FlowBoxPalettes.forPreset(AppThemePreset.MATCHA)
        assertFalse(palette.isDark)
        assertEquals(Color(0xFFEFF4EE), palette.background)
        assertEquals(Color(0xFF5E8B64), palette.primary)
        assertEquals(Color(0xFF95C09A), palette.secondary)
        assertEquals(ProgressBarStyle.LIQUID_WAVE, FlowBoxPalettes.recommendedProgressStyleFor(AppThemePreset.MATCHA))
    }

    @Test
    fun `all theme presets have distinct non-empty display names`() {
        val names = AppThemePreset.entries.map { FlowBoxPalettes.displayNameFor(it) }
        assertEquals(4, names.distinct().size)
        assertTrue(names.all { it.isNotBlank() })
    }

    @Test
    fun `clampProgress bounds out-of-range and NaN values safely`() {
        assertEquals(0f, clampProgress(-0.5f), 0.0001f)
        assertEquals(0f, clampProgress(Float.NEGATIVE_INFINITY), 0.0001f)
        assertEquals(0f, clampProgress(Float.NaN), 0.0001f)
        assertEquals(0f, clampProgress(0f), 0.0001f)
        assertEquals(0.42f, clampProgress(0.42f), 0.0001f)
        assertEquals(1f, clampProgress(1f), 0.0001f)
        assertEquals(1f, clampProgress(1.8f), 0.0001f)
        assertEquals(1f, clampProgress(Float.POSITIVE_INFINITY), 0.0001f)
    }

    @Test
    fun `all progress bar styles expose localized display labels`() {
        val labels = ProgressBarStyle.entries.map { it.displayLabel() }
        assertEquals(listOf("流光漸層條", "液態水波膠囊", "柔霧脈衝條"), labels)
    }

    @Test
    fun `segmented control uses adaptive layout for more than three options or long labels`() {
        assertFalse(shouldUseAdaptiveSegments(listOf("緊湊清單", "標準卡片", "雙欄網格")))
        assertTrue(shouldUseAdaptiveSegments(listOf("流光漸層條", "液態水波膠囊", "柔霧脈衝條")))
        assertTrue(shouldUseAdaptiveSegments(listOf("1x", "2x", "4x", "8x", "16x", "24x", "32x")))
        assertTrue(shouldUseAdaptiveSegments(listOf("SMB / NAS", "WebDAV", "Google Drive")))
        assertEquals(8, estimateDisplayUnits("緊湊清單"))
        assertEquals(9, estimateDisplayUnits("SMB / NAS"))
    }

    @Test
    fun `formatTransferSpeed and formatTransferSize format telemetry cleanly`() {
        assertEquals("0 B/s", formatTransferSpeed(0L))
        assertEquals("500 KB/s", formatTransferSpeed(500 * 1024L))
        assertEquals("1.2 MB/s", formatTransferSpeed((1.2 * 1024 * 1024).toLong()))
        assertEquals("452.0 MB", formatTransferSize(452L * 1024L * 1024L))
    }
}
