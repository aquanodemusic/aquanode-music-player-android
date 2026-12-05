package com.aquanode.music.library

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import android.util.LruCache
import java.io.ByteArrayOutputStream
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.withContext

/**
 * The cover a song carries inside it (ID3 / FLAC picture), if it has one.
 * Small copies for the list are cached in memory and in the app's cache folder.
 */
object Covers {
    private const val LIST_PX = 168
    private val memory = object : LruCache<String, Bitmap>(24 * 1024 * 1024) {
        override fun sizeOf(key: String, value: Bitmap) = value.byteCount
    }
    private val none = HashSet<String>()

    @OptIn(ExperimentalCoroutinesApi::class)
    private val io = Dispatchers.IO.limitedParallelism(2)

    private fun key(t: Track) = "${t.id}_${t.dateModified}"

    fun cached(t: Track): Bitmap? = memory.get(key(t))
    fun knownMissing(t: Track): Boolean = synchronized(none) { key(t) in none }

    suspend fun listCover(context: Context, t: Track): Bitmap? = try { listCoverInner(context, t) } catch (e: Throwable) {
        if (e is kotlinx.coroutines.CancellationException) throw e
        com.aquanode.music.CrashReport.nonFatal(e, "cover of ${t.name}")
        null
    }

    private suspend fun listCoverInner(context: Context, t: Track): Bitmap? {
        val k = key(t)
        memory.get(k)?.let { return it }
        if (knownMissing(t)) return null
        return withContext(io) {
            val dir = File(context.cacheDir, "covers").apply { mkdirs() }
            val file = File(dir, "$k.jpg")
            val marker = File(dir, "$k.none")
            val bmp: Bitmap? = when {
                file.exists() -> BitmapFactory.decodeFile(file.path)
                marker.exists() -> null
                else -> {
                    val bytes = embedded(context, t)
                    val b = bytes?.let { decodeScaled(it, LIST_PX) }
                    if (b != null) file.outputStream().use { b.compress(Bitmap.CompressFormat.JPEG, 88, it) }
                    else marker.createNewFile()
                    b
                }
            }
            if (bmp != null) memory.put(k, bmp) else synchronized(none) { none += k }
            bmp
        }
    }

    /** a larger copy for the lock screen and the notification, as JPEG bytes */
    suspend fun artworkBytes(context: Context, t: Track): ByteArray? = try { artworkInner(context, t) } catch (e: Throwable) {
        if (e is kotlinx.coroutines.CancellationException) throw e
        com.aquanode.music.CrashReport.nonFatal(e, "artwork of ${t.name}")
        null
    }

    private suspend fun artworkInner(context: Context, t: Track): ByteArray? = withContext(io) {
        val bytes = embedded(context, t) ?: return@withContext null
        val b = decodeScaled(bytes, 512) ?: return@withContext null
        ByteArrayOutputStream().use { out ->
            b.compress(Bitmap.CompressFormat.JPEG, 90, out)
            out.toByteArray()
        }
    }

    private fun embedded(context: Context, t: Track): ByteArray? {
        val r = try { MediaMetadataRetriever() } catch (_: Throwable) { return null }
        return try {
            try { r.setDataSource(t.path) } catch (_: Exception) { r.setDataSource(context, t.uri) }
            r.embeddedPicture
        } catch (_: Throwable) {
            null
        } finally {
            try { r.release() } catch (_: Throwable) {}
        }
    }

    /** (previews) a cover already at hand */
    fun prime(t: Track, b: Bitmap) { memory.put(key(t), b) }

    private fun decodeScaled(bytes: ByteArray, target: Int): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
        var sample = 1
        while (bounds.outWidth / (sample * 2) >= target && bounds.outHeight / (sample * 2) >= target) sample *= 2
        val src = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply { inSampleSize = sample })
            ?: return null
        // centre-crop to a square of the target size
        val side = minOf(src.width, src.height)
        val sq = Bitmap.createBitmap(src, (src.width - side) / 2, (src.height - side) / 2, side, side)
        return if (side > target) Bitmap.createScaledBitmap(sq, target, target, true) else sq
    }
}
