package com.example.presentation

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.LruCache
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.security.MessageDigest

/**
 * Manages bounded RAM LRU bitmaps and app-private disk thumbnail/slide caching.
 * Invalidates cached files cleanly whenever source presentation [signature] changes.
 */
class PresentationCacheManager(context: Context) {

    private val cacheRoot = File(context.applicationContext.cacheDir, "presentation_cache").apply {
        mkdirs()
    }
    private val castSlideDir = File(context.applicationContext.cacheDir, "cast_slides").apply {
        mkdirs()
    }

    // Bounded ~28 MB in-memory LRU bitmap pool so large decks never hold all slides in RAM
    private val memoryCache = object : LruCache<String, Bitmap>(28 * 1024 * 1024) {
        override fun sizeOf(key: String, value: Bitmap): Int {
            return value.allocationByteCount.coerceAtLeast(1)
        }
    }

    fun getMemoryBitmap(key: String): Bitmap? {
        val bmp = memoryCache.get(key) ?: return null
        return if (bmp.isRecycled) {
            memoryCache.remove(key)
            null
        } else {
            bmp
        }
    }

    fun putMemoryBitmap(key: String, bitmap: Bitmap) {
        if (!bitmap.isRecycled && bitmap.allocationByteCount <= 12 * 1024 * 1024) {
            memoryCache.put(key, bitmap)
        }
    }

    fun buildMemoryKey(uri: String, signature: String, slideIndex: Int, isThumbnail: Boolean): String {
        return "${hashKey(uri)}|$signature|$slideIndex|${if (isThumbnail) "thumb" else "full"}"
    }

    suspend fun getCachedThumbnailFile(uri: String, signature: String, slideIndex: Int): File? =
        withContext(Dispatchers.IO) {
            val deckDir = ensureValidDeckDir(uri, signature)
            val file = File(deckDir, "thumb_$slideIndex.png")
            if (file.exists() && file.length() > 0L) file else null
        }

    suspend fun loadCachedThumbnailBitmap(uri: String, signature: String, slideIndex: Int): Bitmap? =
        withContext(Dispatchers.IO) {
            val memKey = buildMemoryKey(uri, signature, slideIndex, isThumbnail = true)
            getMemoryBitmap(memKey)?.let { return@withContext it }

            val file = getCachedThumbnailFile(uri, signature, slideIndex) ?: return@withContext null
            val decoded = runCatching { BitmapFactory.decodeFile(file.absolutePath) }.getOrNull()
            if (decoded != null) {
                putMemoryBitmap(memKey, decoded)
            }
            decoded
        }

    suspend fun saveThumbnail(
        uri: String,
        signature: String,
        slideIndex: Int,
        bitmap: Bitmap
    ): File? = withContext(Dispatchers.IO) {
        val memKey = buildMemoryKey(uri, signature, slideIndex, isThumbnail = true)
        putMemoryBitmap(memKey, bitmap)

        val deckDir = ensureValidDeckDir(uri, signature)
        val outFile = File(deckDir, "thumb_$slideIndex.png")
        runCatching {
            FileOutputStream(outFile).use { fos ->
                bitmap.compress(Bitmap.CompressFormat.PNG, 90, fos)
            }
            outFile
        }.getOrNull()
    }

    suspend fun exportCastSlideImage(
        uri: String,
        slideIndex: Int,
        bitmap: Bitmap
    ): File? = withContext(Dispatchers.IO) {
        runCatching {
            // Keep only a small rolling window of cast slide files in cache
            castSlideDir.listFiles()
                ?.sortedByDescending { it.lastModified() }
                ?.drop(5)
                ?.forEach { it.delete() }

            val file = File(
                castSlideDir,
                "cast_${hashKey(uri)}_${slideIndex}_${System.currentTimeMillis()}.png"
            )
            FileOutputStream(file).use { fos ->
                bitmap.compress(Bitmap.CompressFormat.PNG, 95, fos)
            }
            file
        }.getOrNull()
    }

    fun clearDeckMemory(uri: String) {
        val prefix = "${hashKey(uri)}|"
        val snapshot = memoryCache.snapshot().keys.filter { it.startsWith(prefix) }
        snapshot.forEach { memoryCache.remove(it) }
    }

    fun clearAll() {
        memoryCache.evictAll()
        runCatching { cacheRoot.deleteRecursively() }
        runCatching { castSlideDir.deleteRecursively() }
        cacheRoot.mkdirs()
        castSlideDir.mkdirs()
    }

    private fun ensureValidDeckDir(uri: String, signature: String): File {
        val deckDir = File(cacheRoot, hashKey(uri)).apply { mkdirs() }
        val sigFile = File(deckDir, ".sig")
        val existingSig = runCatching { if (sigFile.exists()) sigFile.readText() else "" }.getOrDefault("")
        if (existingSig != signature) {
            deckDir.listFiles()?.forEach { child ->
                if (child.name != ".sig") {
                    child.deleteRecursively()
                }
            }
            runCatching { sigFile.writeText(signature) }
        }
        return deckDir
    }

    companion object {
        fun buildSignature(sizeBytes: Long, lastModifiedMs: Long): String {
            return "${sizeBytes}_${lastModifiedMs}"
        }

        private fun hashKey(input: String): String {
            val digest = MessageDigest.getInstance("SHA-256").digest(input.toByteArray())
            return digest.take(12).joinToString("") { "%02x".format(it) }
        }
    }
}
