package com.musictracker.app.ui.share

import android.graphics.Bitmap
import android.graphics.Canvas
import com.musictracker.app.ui.share.templates.GalleryCardRenderer
import com.musictracker.app.ui.share.templates.ReceiptCardRenderer
import com.musictracker.app.ui.share.templates.RisographCardRenderer
import com.musictracker.app.ui.share.templates.TestPressingCardRenderer
import com.musictracker.app.ui.share.templates.VinylCardRenderer

/**
 * Deterministic high-resolution Android [Canvas] + [Bitmap] Share Card Studio dispatcher.
 *
 * Supports 4 (+1 secret unlockable) print/object aesthetics across 5 modes and 3 aspect ratios
 * (`9:16`, `4:5`, `1:1`) with strictly zero neon colors.
 */
object ShareCardRenderer {

    fun render(data: ShareCardData): Bitmap {
        val width = data.aspectRatio.widthPx
        val height = data.aspectRatio.heightPx
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        try {
            val canvas = Canvas(bitmap)
            val seed = when (data.mode) {
                ShareCardMode.TOP_ARTIST -> data.featuredArtist?.artist
                    ?: data.topArtists.firstOrNull()?.artist
                    ?: "Collecto Artist"
                ShareCardMode.TOP_MUSIC -> data.featuredTrack?.let { "${it.title}|${it.artist}" }
                    ?: data.topTracks.firstOrNull()?.let { "${it.title}|${it.artist}" }
                    ?: "Collecto Music"
                ShareCardMode.ALBUM_COLLAGE -> data.topAlbums.firstOrNull()?.album ?: "Collecto Collage"
                ShareCardMode.LISTENING_DNA -> data.dna?.personality?.title ?: "Collecto DNA"
                ShareCardMode.LISTENING_SUMMARY -> data.topArtists.firstOrNull()?.artist
                    ?: data.topTracks.firstOrNull()?.title
                    ?: "Collecto Summary"
            }

            when (data.template) {
                ShareCardTemplate.RISOGRAPH -> RisographCardRenderer.draw(canvas, width, height, data, seed)
                ShareCardTemplate.RECEIPT -> ReceiptCardRenderer.draw(canvas, width, height, data, seed)
                ShareCardTemplate.VINYL -> VinylCardRenderer.draw(canvas, width, height, data, seed)
                ShareCardTemplate.GALLERY -> GalleryCardRenderer.draw(canvas, width, height, data, seed)
                ShareCardTemplate.TEST_PRESSING -> TestPressingCardRenderer.draw(canvas, width, height, data, seed)
            }
            return bitmap
        } catch (t: Throwable) {
            bitmap.recycle()
            throw t
        }
    }
}
