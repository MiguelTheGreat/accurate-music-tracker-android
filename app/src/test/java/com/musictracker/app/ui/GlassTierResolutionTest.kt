package com.musictracker.app.ui

import com.musictracker.app.ui.components.glass.GlassRenderTier
import com.musictracker.app.ui.components.glass.LiquidGlassVariant
import com.musictracker.app.ui.components.glass.resolveGlassTier
import org.junit.Assert.assertEquals
import org.junit.Test

class GlassTierResolutionTest {

    @Test
    fun reduceTransparencyAlwaysReturnsFallback() {
        assertEquals(
            GlassRenderTier.Fallback,
            resolveGlassTier(
                sdkInt = 34,
                reduceTransparency = true,
                highContrast = false,
                isNested = false,
                hasBackdrop = true,
                hasMaterialBackdrop = true,
                variant = LiquidGlassVariant.Regular
            )
        )
    }

    @Test
    fun prominentWithHighContrastReturnsFallback() {
        assertEquals(
            GlassRenderTier.Fallback,
            resolveGlassTier(
                sdkInt = 34,
                reduceTransparency = false,
                highContrast = true,
                isNested = false,
                hasBackdrop = true,
                hasMaterialBackdrop = true,
                variant = LiquidGlassVariant.Prominent
            )
        )
    }

    @Test
    fun nestedRegularAndClearReturnNestedVibrant() {
        assertEquals(
            GlassRenderTier.NestedVibrant,
            resolveGlassTier(
                sdkInt = 34,
                reduceTransparency = false,
                highContrast = false,
                isNested = true,
                hasBackdrop = true,
                hasMaterialBackdrop = true,
                variant = LiquidGlassVariant.Regular
            )
        )
        assertEquals(
            GlassRenderTier.NestedVibrant,
            resolveGlassTier(
                sdkInt = 34,
                reduceTransparency = false,
                highContrast = false,
                isNested = true,
                hasBackdrop = true,
                hasMaterialBackdrop = true,
                variant = LiquidGlassVariant.Clear
            )
        )
    }

    @Test
    fun nestedProminentReturnsNestedProminent() {
        assertEquals(
            GlassRenderTier.NestedProminent,
            resolveGlassTier(
                sdkInt = 34,
                reduceTransparency = false,
                highContrast = false,
                isNested = true,
                hasBackdrop = true,
                hasMaterialBackdrop = true,
                variant = LiquidGlassVariant.Prominent
            )
        )
    }

    @Test
    fun backdropOnApi33PlusReturnsRefraction() {
        assertEquals(
            GlassRenderTier.Refraction,
            resolveGlassTier(
                sdkInt = 33,
                reduceTransparency = false,
                highContrast = false,
                isNested = false,
                hasBackdrop = true,
                hasMaterialBackdrop = false,
                variant = LiquidGlassVariant.Regular
            )
        )
        assertEquals(
            GlassRenderTier.Refraction,
            resolveGlassTier(
                sdkInt = 35,
                reduceTransparency = false,
                highContrast = false,
                isNested = false,
                hasBackdrop = true,
                hasMaterialBackdrop = true,
                variant = LiquidGlassVariant.Clear
            )
        )
    }

    @Test
    fun backdropOnApi31To32WithSafeLegacyBlurReturnsLegacyBlur() {
        assertEquals(
            GlassRenderTier.LegacyBlur,
            resolveGlassTier(
                sdkInt = 31,
                reduceTransparency = false,
                highContrast = false,
                isNested = false,
                hasBackdrop = true,
                hasMaterialBackdrop = true,
                variant = LiquidGlassVariant.Regular,
                hasSafeLegacyBlur = true
            )
        )
        assertEquals(
            GlassRenderTier.LegacyBlur,
            resolveGlassTier(
                sdkInt = 32,
                reduceTransparency = false,
                highContrast = false,
                isNested = false,
                hasBackdrop = true,
                hasMaterialBackdrop = false,
                variant = LiquidGlassVariant.Regular,
                hasSafeLegacyBlur = true
            )
        )
    }

    @Test
    fun backdropOnApi31To32WithoutSafeLegacyBlurFallsThroughToContentMaterial() {
        assertEquals(
            GlassRenderTier.ContentMaterial,
            resolveGlassTier(
                sdkInt = 31,
                reduceTransparency = false,
                highContrast = false,
                isNested = false,
                hasBackdrop = true,
                hasMaterialBackdrop = true,
                variant = LiquidGlassVariant.Regular,
                hasSafeLegacyBlur = false
            )
        )
        assertEquals(
            GlassRenderTier.ContentMaterial,
            resolveGlassTier(
                sdkInt = 32,
                reduceTransparency = false,
                highContrast = false,
                isNested = false,
                hasBackdrop = true,
                hasMaterialBackdrop = true,
                variant = LiquidGlassVariant.Regular,
                hasSafeLegacyBlur = false
            )
        )
    }

    @Test
    fun noBackdropWithMaterialBackdropOnApi31PlusReturnsContentMaterial() {
        assertEquals(
            GlassRenderTier.ContentMaterial,
            resolveGlassTier(
                sdkInt = 31,
                reduceTransparency = false,
                highContrast = false,
                isNested = false,
                hasBackdrop = false,
                hasMaterialBackdrop = true,
                variant = LiquidGlassVariant.Regular
            )
        )
        assertEquals(
            GlassRenderTier.ContentMaterial,
            resolveGlassTier(
                sdkInt = 34,
                reduceTransparency = false,
                highContrast = false,
                isNested = false,
                hasBackdrop = false,
                hasMaterialBackdrop = true,
                variant = LiquidGlassVariant.Regular
            )
        )
    }

    @Test
    fun apiBelow31ReturnsFallback() {
        assertEquals(
            GlassRenderTier.Fallback,
            resolveGlassTier(
                sdkInt = 30,
                reduceTransparency = false,
                highContrast = false,
                isNested = false,
                hasBackdrop = true,
                hasMaterialBackdrop = true,
                variant = LiquidGlassVariant.Regular
            )
        )
    }

    @Test
    fun noBackdropAndNoMaterialBackdropReturnsFallback() {
        assertEquals(
            GlassRenderTier.Fallback,
            resolveGlassTier(
                sdkInt = 34,
                reduceTransparency = false,
                highContrast = false,
                isNested = false,
                hasBackdrop = false,
                hasMaterialBackdrop = false,
                variant = LiquidGlassVariant.Regular
            )
        )
    }
}
