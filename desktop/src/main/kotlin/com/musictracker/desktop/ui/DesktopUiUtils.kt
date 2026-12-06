package com.musictracker.desktop.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.jetbrains.skia.Image as SkiaImage
import org.jetbrains.skia.Rect as SkiaRect
import org.jetbrains.skia.Surface as SkiaSurface
import java.io.File
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

fun formatDurationHuman(ms: Long): String {
    val totalSec = (ms / 1000L).coerceAtLeast(0L)
    val hours = totalSec / 3600L
    val minutes = (totalSec % 3600L) / 60L
    val seconds = totalSec % 60L
    return when {
        hours > 0L -> "${hours}h ${minutes}m"
        minutes > 0L -> "${minutes}m ${seconds}s"
        else -> "${seconds}s"
    }
}

fun formatClockMs(ms: Long): String {
    val totalSec = (ms / 1000L).coerceAtLeast(0L)
    val minutes = totalSec / 60L
    val seconds = totalSec % 60L
    return "%d:%02d".format(minutes, seconds)
}

private val TIME_FMT = DateTimeFormatter.ofPattern("HH:mm")
private val DATE_TIME_FMT = DateTimeFormatter.ofPattern("MMM d, HH:mm")

fun formatShortTimestamp(epochMs: Long): String {
    if (epochMs <= 0L) return "Never"
    val zdt = Instant.ofEpochMilli(epochMs).atZone(ZoneId.systemDefault())
    val today = Instant.now().atZone(ZoneId.systemDefault()).toLocalDate()
    return if (zdt.toLocalDate() == today) {
        zdt.format(TIME_FMT)
    } else {
        zdt.format(DATE_TIME_FMT)
    }
}

private const val MAX_ARTWORK_CACHE_ENTRIES = 40
private const val MAX_ARTWORK_DIMENSION_PX = 256

private object DesktopArtworkCache {
    private val lock = Any()
    private val lru = object : LinkedHashMap<String, ImageBitmap>(
        MAX_ARTWORK_CACHE_ENTRIES,
        0.75f,
        true
    ) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, ImageBitmap>?): Boolean {
            return size > MAX_ARTWORK_CACHE_ENTRIES
        }
    }

    fun getIfPresent(path: String?): ImageBitmap? {
        if (path.isNullOrBlank()) return null
        return synchronized(lock) { lru[path] }
    }

    fun put(path: String, bitmap: ImageBitmap) {
        synchronized(lock) { lru[path] = bitmap }
    }
}

fun loadLocalArtworkBitmap(path: String?): ImageBitmap? {
    if (path.isNullOrBlank()) return null
    DesktopArtworkCache.getIfPresent(path)?.let { return it }

    val file = File(path)
    if (!file.exists() || !file.isFile || file.length() <= 0L) return null

    val decoded = runCatching {
        val rawImage = SkiaImage.makeFromEncoded(file.readBytes())
        try {
            val width = rawImage.width
            val height = rawImage.height
            if (width <= 0 || height <= 0) return@runCatching null

            val maxDim = maxOf(width, height)
            if (maxDim > MAX_ARTWORK_DIMENSION_PX) {
                val scale = MAX_ARTWORK_DIMENSION_PX.toFloat() / maxDim.toFloat()
                val targetW = (width * scale).toInt().coerceAtLeast(1)
                val targetH = (height * scale).toInt().coerceAtLeast(1)
                val surface = SkiaSurface.makeRasterN32Premul(targetW, targetH)
                try {
                    surface.canvas.drawImageRect(
                        rawImage,
                        SkiaRect.makeWH(targetW.toFloat(), targetH.toFloat())
                    )
                    val scaledImage = surface.makeImageSnapshot()
                    try {
                        scaledImage.toComposeImageBitmap()
                    } finally {
                        scaledImage.close()
                    }
                } finally {
                    surface.close()
                }
            } else {
                rawImage.toComposeImageBitmap()
            }
        } finally {
            rawImage.close()
        }
    }.getOrNull()

    if (decoded != null) {
        DesktopArtworkCache.put(path, decoded)
    }
    return decoded
}

@Composable
fun ArtworkThumbnail(
    artworkPath: String?,
    size: Dp,
    cornerRadius: Dp = 12.dp,
    modifier: Modifier = Modifier
) {
    val colors = DesktopTheme.colors
    val bitmap by produceState<ImageBitmap?>(
        initialValue = DesktopArtworkCache.getIfPresent(artworkPath),
        key1 = artworkPath
    ) {
        if (artworkPath.isNullOrBlank()) {
            value = null
            return@produceState
        }
        val cached = DesktopArtworkCache.getIfPresent(artworkPath)
        if (cached != null) {
            value = cached
        } else {
            value = withContext(Dispatchers.IO) {
                loadLocalArtworkBitmap(artworkPath)
            }
        }
    }
    val shape = RoundedCornerShape(cornerRadius)

    Box(
        modifier = modifier
            .size(size)
            .clip(shape)
            .background(colors.standardCardElevatedFill, shape),
        contentAlignment = Alignment.Center
    ) {
        if (bitmap != null) {
            Image(
                bitmap = bitmap!!,
                contentDescription = "Album artwork",
                contentScale = ContentScale.Crop,
                modifier = Modifier.size(size)
            )
        } else {
            Icon(
                imageVector = Icons.Rounded.MusicNote,
                contentDescription = null,
                tint = colors.labelTertiary,
                modifier = Modifier.size(size * 0.45f)
            )
        }
    }
}
