package com.musictracker.app.data.artwork

import android.graphics.Bitmap
import android.graphics.Color
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.File

@RunWith(RobolectricTestRunner::class)
class ArtworkPillarboxTrimTest {

    private fun newCacheManager(): ArtworkCacheManager =
        ArtworkCacheManager(cacheRootDir = File("build/tmp/artwork_pillarbox_test"))

    @Test
    fun `crops 16x9 bitmap with black sidebars to inner square`() {
        val width = 160
        val height = 90
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        bitmap.eraseColor(Color.BLACK)

        // Fill inner 90x90 square (x = 35..124) with bright artwork pixels
        val leftBar = (width - height) / 2 // 35
        for (y in 0 until height) {
            for (x in leftBar until leftBar + height) {
                bitmap.setPixel(x, y, Color.rgb(200, 120, 60))
            }
        }

        val trimmed = newCacheManager().trimBlackPillarbox(bitmap)

        assertEquals(height, trimmed.width)
        assertEquals(height, trimmed.height)
    }

    @Test
    fun `leaves dark 1x1 bitmap untouched`() {
        val size = 100
        val bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        bitmap.eraseColor(Color.rgb(5, 5, 5))

        val trimmed = newCacheManager().trimBlackPillarbox(bitmap)

        assertSame(bitmap, trimmed)
        assertEquals(size, trimmed.width)
        assertEquals(size, trimmed.height)
    }
}
