package com.example.data.media

import android.content.Context
import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import android.util.LruCache
import android.util.Size
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext

/**
 * Loads lightweight video thumbnails via Android's MediaStore thumbnail cache without
 * reading whole video files into memory, backed by an in-memory LRU cache.
 */
object VideoThumbnailLoader {

    private const val CACHE_BYTES = 12 * 1024 * 1024 // 12 MiB
    private val loadSemaphore = Semaphore(3)

    private val bitmapCache = object : LruCache<String, Bitmap>(CACHE_BYTES) {
        override fun sizeOf(key: String, value: Bitmap): Int = value.byteCount
    }

    suspend fun loadThumbnail(
        context: Context,
        uriString: String,
        mediaStoreId: Long? = null
    ): ImageBitmap? {
        bitmapCache.get(uriString)?.let { cached ->
            return cached.asImageBitmap()
        }

        val decoded = withContext(Dispatchers.IO) {
            loadSemaphore.withPermit {
                bitmapCache.get(uriString)?.let { return@withPermit it }
                val uri = Uri.parse(uriString)
                val bitmap = loadViaSystemCache(context, uri, mediaStoreId)
                    ?: loadKeyframeFallback(context, uri)
                if (bitmap != null) {
                    bitmapCache.put(uriString, bitmap)
                }
                bitmap
            }
        }
        return decoded?.asImageBitmap()
    }

    private fun loadViaSystemCache(
        context: Context,
        uri: Uri,
        mediaStoreId: Long?
    ): Bitmap? {
        return try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                context.contentResolver.loadThumbnail(uri, Size(320, 180), null)
            } else if (mediaStoreId != null && mediaStoreId > 0L) {
                @Suppress("DEPRECATION")
                MediaStore.Video.Thumbnails.getThumbnail(
                    context.contentResolver,
                    mediaStoreId,
                    MediaStore.Video.Thumbnails.MINI_KIND,
                    null
                )
            } else {
                null
            }
        } catch (_: Exception) {
            null
        }
    }

    private fun loadKeyframeFallback(context: Context, uri: Uri): Bitmap? {
        val retriever = MediaMetadataRetriever()
        return try {
            retriever.setDataSource(context, uri)
            val raw = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
                retriever.getScaledFrameAtTime(
                    1_000_000L,
                    MediaMetadataRetriever.OPTION_CLOSEST_SYNC,
                    320,
                    180
                )
            } else {
                retriever.getFrameAtTime(1_000_000L, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
            }
            raw
        } catch (_: Exception) {
            null
        } finally {
            runCatching { retriever.release() }
        }
    }

    fun clearCache() {
        bitmapCache.evictAll()
    }
}
