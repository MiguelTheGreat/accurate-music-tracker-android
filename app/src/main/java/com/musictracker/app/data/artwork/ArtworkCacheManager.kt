package com.musictracker.app.data.artwork

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.os.Build
import android.util.LruCache
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Deferred
import java.io.File
import java.io.FileOutputStream
import java.security.MessageDigest
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.min
import kotlin.math.roundToInt

class ArtworkCacheManager(
    cacheRootDir: File,
    private val maxDimensionPx: Int = DEFAULT_MAX_DIMENSION_PX,
    private val webpQuality: Int = DEFAULT_WEBP_QUALITY,
    private val negativeCacheTtlMs: Long = DEFAULT_NEGATIVE_CACHE_TTL_MS,
    private val nowMsProvider: () -> Long = { System.currentTimeMillis() },
    memoryCacheKb: Int = DEFAULT_MEMORY_CACHE_KB
) {
    constructor(
        context: Context,
        maxDimensionPx: Int = DEFAULT_MAX_DIMENSION_PX,
        webpQuality: Int = DEFAULT_WEBP_QUALITY,
        negativeCacheTtlMs: Long = DEFAULT_NEGATIVE_CACHE_TTL_MS,
        nowMsProvider: () -> Long = { System.currentTimeMillis() },
        memoryCacheKb: Int = DEFAULT_MEMORY_CACHE_KB
    ) : this(
        cacheRootDir = File(context.filesDir, ARTWORK_DIR_NAME),
        maxDimensionPx = maxDimensionPx,
        webpQuality = webpQuality,
        negativeCacheTtlMs = negativeCacheTtlMs,
        nowMsProvider = nowMsProvider,
        memoryCacheKb = memoryCacheKb
    )

    private val tracksDir = File(cacheRootDir, TRACKS_SUBDIR)
    private val artistsDir = File(cacheRootDir, ARTISTS_SUBDIR)

    private val memoryCache = object : LruCache<String, Bitmap>(memoryCacheKb.coerceAtLeast(1)) {
        override fun sizeOf(key: String, value: Bitmap): Int {
            val kb = value.allocationByteCount / 1024
            return kb.coerceAtLeast(1)
        }
    }

    private val inFlightFetches = ConcurrentHashMap<String, Deferred<File?>>()
    private val negativeMissTimestamps = ConcurrentHashMap<String, Long>()

    fun getTrackFile(dedupKey: String): File? {
        if (dedupKey.isBlank()) return null
        val file = trackTargetFile(dedupKey)
        return if (file.isFile && file.length() > 0L) file else null
    }

    fun getArtistFile(artistKey: String): File? {
        if (artistKey.isBlank()) return null
        val file = artistTargetFile(artistKey)
        return if (file.isFile && file.length() > 0L) file else null
    }

    fun getCachedTrackBitmap(dedupKey: String): Bitmap? {
        if (dedupKey.isBlank()) return null
        return getOrLoadBitmap(trackCacheKey(dedupKey), getTrackFile(dedupKey))
    }

    fun getCachedArtistBitmap(artistKey: String): Bitmap? {
        if (artistKey.isBlank()) return null
        return getOrLoadBitmap(artistCacheKey(artistKey), getArtistFile(artistKey))
    }

    fun saveTrackBitmap(
        dedupKey: String,
        bitmap: Bitmap,
        putInMemoryCache: Boolean = true
    ): File? {
        if (dedupKey.isBlank() || bitmap.isRecycled) return null
        val target = trackTargetFile(dedupKey)
        val cacheKey = trackCacheKey(dedupKey)
        return saveBitmapInternal(cacheKey, target, bitmap, putInMemoryCache = putInMemoryCache)
    }

    fun saveArtistBitmap(artistKey: String, bitmap: Bitmap): File? {
        if (artistKey.isBlank() || bitmap.isRecycled) return null
        val target = artistTargetFile(artistKey)
        val cacheKey = artistCacheKey(artistKey)
        return saveBitmapInternal(cacheKey, target, bitmap)
    }

    fun saveTrackBytes(dedupKey: String, bytes: ByteArray): File? {
        if (dedupKey.isBlank() || bytes.isEmpty()) return null
        val decoded = decodeSampledBitmap(bytes) ?: return null
        return saveTrackBitmap(dedupKey, decoded)
    }

    fun saveArtistBytes(artistKey: String, bytes: ByteArray): File? {
        if (artistKey.isBlank() || bytes.isEmpty()) return null
        val decoded = decodeSampledBitmap(bytes) ?: return null
        return saveArtistBitmap(artistKey, decoded)
    }

    fun isNegativelyCached(cacheKey: String): Boolean {
        val recordedAt = negativeMissTimestamps[cacheKey] ?: return false
        val age = nowMsProvider() - recordedAt
        if (age < 0L || age >= negativeCacheTtlMs) {
            negativeMissTimestamps.remove(cacheKey, recordedAt)
            return false
        }
        return true
    }

    fun recordNegativeMiss(cacheKey: String) {
        negativeMissTimestamps[cacheKey] = nowMsProvider()
    }

    fun clearNegativeMiss(cacheKey: String) {
        negativeMissTimestamps.remove(cacheKey)
    }

    suspend fun getOrFetch(
        cacheKey: String,
        fetcher: suspend () -> File?
    ): File? {
        val newDeferred = CompletableDeferred<File?>()
        val existing = inFlightFetches.putIfAbsent(cacheKey, newDeferred)
        if (existing != null) {
            return existing.await()
        }
        return try {
            val result = fetcher()
            newDeferred.complete(result)
            result
        } catch (cancelled: CancellationException) {
            newDeferred.complete(null)
            throw cancelled
        } catch (_: Throwable) {
            newDeferred.complete(null)
            null
        } finally {
            inFlightFetches.remove(cacheKey, newDeferred)
        }
    }

    fun clearMemoryCache() {
        memoryCache.evictAll()
    }

    /**
     * Clears all cached track and artist artwork files on disk, evicts the in-memory LRU cache,
     * and resets negative miss timestamps so broken/stale covers can be cleanly re-fetched.
     */
    fun clearAllCachedArtwork(): Int {
        memoryCache.evictAll()
        negativeMissTimestamps.clear()
        var deleted = 0
        for (dir in listOf(tracksDir, artistsDir)) {
            if (!dir.exists() || !dir.isDirectory) continue
            dir.listFiles()?.forEach { file ->
                if (file.isFile && runCatching { file.delete() }.getOrDefault(false)) {
                    deleted++
                }
            }
        }
        return deleted
    }

    /**
     * Computes a lightweight deterministic visual fingerprint over a 9x9 grid of sampled pixels.
     * Used off the main thread to detect identical stale bitmaps during Spotify DJ / track transitions.
     */
    fun computeVisualFingerprint(bitmap: Bitmap): Long? {
        if (bitmap.isRecycled || bitmap.width <= 0 || bitmap.height <= 0) return null
        val readable = ensureSoftwareReadableBitmap(bitmap) ?: return null
        val isTempCopy = readable !== bitmap
        return try {
            val w = readable.width
            val h = readable.height
            var hash = -3750763034362895579L // FNV-1a 64-bit offset basis
            hash = (hash xor w.toLong()) * 1099511628211L
            hash = (hash xor h.toLong()) * 1099511628211L
            val grid = 9
            for (gy in 0 until grid) {
                val y = ((gy + 0.5f) * h / grid).toInt().coerceIn(0, h - 1)
                for (gx in 0 until grid) {
                    val x = ((gx + 0.5f) * w / grid).toInt().coerceIn(0, w - 1)
                    val pixel = readable.getPixel(x, y)
                    // Quantize slightly to tolerate minor scaling/encoding differences while remaining distinct per cover
                    val qr = (Color.red(pixel) ushr 3) and 0x1F
                    val qg = (Color.green(pixel) ushr 3) and 0x1F
                    val qb = (Color.blue(pixel) ushr 3) and 0x1F
                    val packed = ((qr shl 10) or (qg shl 5) or qb).toLong()
                    hash = (hash xor packed) * 1099511628211L
                }
            }
            hash
        } catch (_: Throwable) {
            null
        } finally {
            if (isTempCopy) {
                runCatching { readable.recycle() }
            }
        }
    }

    private fun ensureSoftwareReadableBitmap(source: Bitmap): Bitmap? {
        if (source.isRecycled) return null
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && source.config == Bitmap.Config.HARDWARE) {
            return runCatching { source.copy(Bitmap.Config.ARGB_8888, false) }.getOrNull()
        }
        return source
    }

    private fun getOrLoadBitmap(cacheKey: String, file: File?): Bitmap? {
        val inMemory = memoryCache.get(cacheKey)
        if (inMemory != null && !inMemory.isRecycled) {
            return inMemory
        }
        if (file == null || !file.isFile) return null
        val decoded = runCatching { BitmapFactory.decodeFile(file.absolutePath) }.getOrNull()
            ?: return null
        memoryCache.put(cacheKey, decoded)
        return decoded
    }

    internal fun trimBlackPillarbox(bitmap: Bitmap): Bitmap {
        val width = bitmap.width
        val height = bitmap.height
        if (height < 32 || width <= (height * 1.15f).toInt()) {
            return bitmap
        }

        val sampleYs = intArrayOf(
            (height * 0.15f).toInt(),
            (height * 0.32f).toInt(),
            (height * 0.50f).toInt(),
            (height * 0.68f).toInt(),
            (height * 0.85f).toInt()
        )

        fun isBlackColumn(x: Int): Boolean {
            var blackCount = 0
            for (y in sampleYs) {
                val pixel = bitmap.getPixel(x, y)
                if (Color.red(pixel) <= 20 && Color.green(pixel) <= 20 && Color.blue(pixel) <= 20) {
                    blackCount++
                }
            }
            return blackCount >= 4
        }

        var leftCrop = 0
        while (leftCrop < width && isBlackColumn(leftCrop)) {
            leftCrop++
        }

        var rightCrop = 0
        while (rightCrop < width - leftCrop && isBlackColumn(width - 1 - rightCrop)) {
            rightCrop++
        }

        val croppedWidth = width - leftCrop - rightCrop
        if (leftCrop > 0 && rightCrop > 0 && croppedWidth >= (height * 0.5f).toInt() && croppedWidth < width) {
            return Bitmap.createBitmap(bitmap, leftCrop, 0, croppedWidth, height)
        }
        return bitmap
    }

    private fun saveBitmapInternal(
        cacheKey: String,
        target: File,
        source: Bitmap,
        putInMemoryCache: Boolean = true
    ): File? {
        val readable = ensureSoftwareReadableBitmap(source) ?: return null
        val copiedHardware = readable !== source
        val trimmed = try {
            trimBlackPillarbox(readable)
        } catch (_: Throwable) {
            readable
        }
        val scaled = downscaleIfNeeded(trimmed, maxDimensionPx)
        val parentDir = target.parentFile ?: run {
            if (trimmed !== readable && trimmed !== scaled) runCatching { trimmed.recycle() }
            if (copiedHardware && scaled !== readable) runCatching { readable.recycle() }
            return null
        }
        if (!parentDir.exists() && !parentDir.mkdirs()) {
            if (trimmed !== readable && trimmed !== scaled) runCatching { trimmed.recycle() }
            if (copiedHardware && scaled !== readable) runCatching { readable.recycle() }
            return null
        }

        val tmpFile = File(parentDir, "${target.name}.${Thread.currentThread().id}.tmp")
        return try {
            val format = resolveWebpFormat()
            val compressed = FileOutputStream(tmpFile).use { output ->
                scaled.compress(format, webpQuality, output)
            }
            if (!compressed || !tmpFile.exists() || tmpFile.length() == 0L) {
                tmpFile.delete()
                return null
            }

            if (!tmpFile.renameTo(target)) {
                if (target.exists()) {
                    target.delete()
                }
                if (!tmpFile.renameTo(target)) {
                    tmpFile.delete()
                    return null
                }
            }

            if (putInMemoryCache) {
                memoryCache.put(cacheKey, scaled)
            } else {
                // Evict any previously cached in-memory bitmap for this key so overwrites take effect immediately
                memoryCache.remove(cacheKey)
            }
            negativeMissTimestamps.remove(cacheKey)
            target
        } catch (_: Throwable) {
            runCatching { tmpFile.delete() }
            null
        } finally {
            if (trimmed !== readable && trimmed !== scaled) {
                runCatching { trimmed.recycle() }
            }
            if (copiedHardware && (!putInMemoryCache || scaled !== readable)) {
                runCatching { readable.recycle() }
            }
        }
    }

    private fun decodeSampledBitmap(bytes: ByteArray): Bitmap? {
        return runCatching {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
            val sampleSize = calculateInSampleSize(
                width = bounds.outWidth,
                height = bounds.outHeight,
                maxDim = maxDimensionPx
            )
            val decodeOptions = BitmapFactory.Options().apply {
                inSampleSize = sampleSize
            }
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, decodeOptions)
        }.getOrNull()
    }

    private fun calculateInSampleSize(width: Int, height: Int, maxDim: Int): Int {
        if (width <= 0 || height <= 0) return 1
        var sampleSize = 1
        while ((width / (sampleSize * 2)) >= maxDim && (height / (sampleSize * 2)) >= maxDim) {
            sampleSize *= 2
        }
        return sampleSize
    }

    private fun downscaleIfNeeded(source: Bitmap, maxDim: Int): Bitmap {
        val w = source.width
        val h = source.height
        if (w <= maxDim && h <= maxDim) {
            return source
        }
        val scale = min(maxDim.toFloat() / w.toFloat(), maxDim.toFloat() / h.toFloat())
        val targetW = (w * scale).roundToInt().coerceAtLeast(1)
        val targetH = (h * scale).roundToInt().coerceAtLeast(1)
        return Bitmap.createScaledBitmap(source, targetW, targetH, true)
    }

    private fun resolveWebpFormat(): Bitmap.CompressFormat {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            Bitmap.CompressFormat.WEBP_LOSSY
        } else {
            @Suppress("DEPRECATION")
            Bitmap.CompressFormat.WEBP
        }
    }

    private fun trackTargetFile(dedupKey: String): File =
        File(tracksDir, "${sha256Hex(dedupKey)}.webp")

    private fun artistTargetFile(artistKey: String): File =
        File(artistsDir, "${sha256Hex(artistKey)}.webp")

    companion object {
        const val ARTWORK_DIR_NAME = "artwork"
        const val TRACKS_SUBDIR = "tracks"
        const val ARTISTS_SUBDIR = "artists"
        const val DEFAULT_MAX_DIMENSION_PX = 600
        const val DEFAULT_WEBP_QUALITY = 82
        const val DEFAULT_NEGATIVE_CACHE_TTL_MS = 10L * 60L * 1000L
        const val DEFAULT_MEMORY_CACHE_KB = 16 * 1024

        fun trackCacheKey(dedupKey: String): String = "track:$dedupKey"
        fun artistCacheKey(artistKey: String): String = "artist:$artistKey"

        fun sha256Hex(input: String): String {
            val digest = MessageDigest.getInstance("SHA-256")
            val hashBytes = digest.digest(input.toByteArray(Charsets.UTF_8))
            val sb = StringBuilder(hashBytes.size * 2)
            for (b in hashBytes) {
                val value = b.toInt() and 0xFF
                sb.append(HEX_CHARS[value ushr 4])
                sb.append(HEX_CHARS[value and 0x0F])
            }
            return sb.toString()
        }

        private val HEX_CHARS = "0123456789abcdef".toCharArray()
    }
}
