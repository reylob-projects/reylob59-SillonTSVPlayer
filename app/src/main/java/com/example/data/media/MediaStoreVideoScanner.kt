package com.example.data.media

import android.Manifest
import android.content.ContentUris
import android.content.Context
import android.content.pm.PackageManager
import android.database.Cursor
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import androidx.core.content.ContextCompat

data class ScannedMediaVideo(
    val mediaStoreId: Long,
    val uri: String,
    val title: String,
    val fileName: String,
    val durationMs: Long,
    val sizeBytes: Long,
    val width: Int,
    val height: Int,
    val mimeType: String?,
    val dateAddedMs: Long,
    val folderName: String,
    val folderKey: String,
    val relativePath: String,
    val volumeName: String
)

/**
 * Queries Android's MediaStore for all accessible shared-storage videos (internal storage
 * and SD cards exposed via MediaStore) without loading video file bytes into memory.
 */
class MediaStoreVideoScanner(private val context: Context) {

    fun hasReadVideoPermission(): Boolean {
        return ContextCompat.checkSelfPermission(
            context,
            requiredMediaPermission()
        ) == PackageManager.PERMISSION_GRANTED
    }

    fun scanAllVideos(excludedFolderKeys: Set<String> = emptySet()): List<ScannedMediaVideo> {
        if (!hasReadVideoPermission()) return emptyList()

        val collectionUri: Uri = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL)
        } else {
            MediaStore.Video.Media.EXTERNAL_CONTENT_URI
        }

        val projection = buildProjection()
        val sortOrder = "${MediaStore.Video.Media.DATE_ADDED} DESC"
        val results = mutableListOf<ScannedMediaVideo>()
        val seenUris = HashSet<String>()

        try {
            context.contentResolver.query(
                collectionUri,
                projection,
                null,
                null,
                sortOrder
            )?.use { cursor ->
                val indices = ColumnIndices(cursor)
                while (cursor.moveToNext()) {
                    val scanned = readCursorRow(cursor, indices, collectionUri) ?: continue
                    val isExcluded = excludedFolderKeys.any { ex ->
                        scanned.folderKey == ex || scanned.folderKey.startsWith("$ex/")
                    }
                    if (isExcluded) continue
                    if (seenUris.add(scanned.uri)) {
                        results.add(scanned)
                    }
                }
            }
        } catch (_: SecurityException) {
            return emptyList()
        } catch (_: Exception) {
            return emptyList()
        }

        return results
    }

    private fun buildProjection(): Array<String> {
        val cols = mutableListOf(
            MediaStore.Video.Media._ID,
            MediaStore.Video.Media.DISPLAY_NAME,
            MediaStore.Video.Media.TITLE,
            MediaStore.Video.Media.DURATION,
            MediaStore.Video.Media.SIZE,
            MediaStore.Video.Media.WIDTH,
            MediaStore.Video.Media.HEIGHT,
            MediaStore.Video.Media.RESOLUTION,
            MediaStore.Video.Media.MIME_TYPE,
            MediaStore.Video.Media.DATE_ADDED
        )
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            cols.add(MediaStore.Video.Media.RELATIVE_PATH)
            cols.add(MediaStore.Video.Media.BUCKET_ID)
            cols.add(MediaStore.Video.Media.BUCKET_DISPLAY_NAME)
            cols.add(MediaStore.Video.Media.VOLUME_NAME)
        } else {
            @Suppress("DEPRECATION")
            cols.add(MediaStore.Video.Media.DATA)
            cols.add(MediaStore.Video.Media.BUCKET_ID)
            cols.add(MediaStore.Video.Media.BUCKET_DISPLAY_NAME)
        }
        return cols.toTypedArray()
    }

    private fun readCursorRow(
        cursor: Cursor,
        idx: ColumnIndices,
        collectionUri: Uri
    ): ScannedMediaVideo? {
        if (idx.id < 0) return null
        val id = cursor.getLong(idx.id)
        if (id <= 0L) return null

        val mimeType = idx.mimeType.takeIf { it >= 0 }?.let { cursor.getString(it) }
        val displayName = idx.displayName.takeIf { it >= 0 }?.let { cursor.getString(it) }.orEmpty()
        val rawTitle = idx.title.takeIf { it >= 0 }?.let { cursor.getString(it) }.orEmpty()

        if (!isValidVideoEntry(mimeType, displayName)) return null

        val relativePathRaw = idx.relativePath.takeIf { it >= 0 }?.let { cursor.getString(it) }.orEmpty()
        val legacyDataPath = idx.data.takeIf { it >= 0 }?.let { cursor.getString(it) }.orEmpty()
        val volumeName = idx.volumeName.takeIf { it >= 0 }?.let { cursor.getString(it) }.orEmpty()
        val bucketId = idx.bucketId.takeIf { it >= 0 }?.let { cursor.getString(it) }.orEmpty()
        val bucketDisplayName = idx.bucketDisplayName.takeIf { it >= 0 }?.let { cursor.getString(it) }.orEmpty()

        if (isHiddenStoragePath(relativePathRaw) || isHiddenStoragePath(legacyDataPath) || displayName.startsWith(".")) {
            return null
        }

        val durationMs = idx.duration.takeIf { it >= 0 && !cursor.isNull(it) }?.let { cursor.getLong(it) }?.coerceAtLeast(0L) ?: 0L
        val sizeBytes = idx.size.takeIf { it >= 0 && !cursor.isNull(it) }?.let { cursor.getLong(it) }?.coerceAtLeast(0L) ?: 0L

        var width = idx.width.takeIf { it >= 0 && !cursor.isNull(it) }?.let { cursor.getInt(it) }?.coerceAtLeast(0) ?: 0
        var height = idx.height.takeIf { it >= 0 && !cursor.isNull(it) }?.let { cursor.getInt(it) }?.coerceAtLeast(0) ?: 0
        if (width == 0 || height == 0) {
            val resString = idx.resolution.takeIf { it >= 0 }?.let { cursor.getString(it) }
            val parsed = parseResolution(resString)
            if (parsed != null) {
                width = parsed.first
                height = parsed.second
            }
        }

        val dateAddedRaw = idx.dateAdded.takeIf { it >= 0 && !cursor.isNull(it) }?.let { cursor.getLong(it) }?.coerceAtLeast(0L) ?: 0L
        val dateAddedMs = normalizeEpochMillis(dateAddedRaw)

        val folderInfo = resolveFolderInfo(
            relativePath = relativePathRaw,
            legacyDataPath = legacyDataPath,
            bucketId = bucketId,
            bucketDisplayName = bucketDisplayName,
            volumeName = volumeName
        )

        val fileName = displayName.ifBlank {
            rawTitle.ifBlank { "Video_$id" }
        }
        val cleanTitle = rawTitle.ifBlank {
            fileName.substringBeforeLast('.').ifBlank { fileName }
        }

        val baseUri = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && volumeName.isNotBlank()) {
            MediaStore.Video.Media.getContentUri(volumeName)
        } else {
            collectionUri
        }
        val contentUri = ContentUris.withAppendedId(baseUri, id).toString()

        return ScannedMediaVideo(
            mediaStoreId = id,
            uri = contentUri,
            title = cleanTitle,
            fileName = fileName,
            durationMs = durationMs,
            sizeBytes = sizeBytes,
            width = width,
            height = height,
            mimeType = mimeType,
            dateAddedMs = dateAddedMs,
            folderName = folderInfo.displayName,
            folderKey = folderInfo.folderKey,
            relativePath = folderInfo.cleanPath,
            volumeName = volumeName
        )
    }

    private class ColumnIndices(cursor: Cursor) {
        val id = cursor.getColumnIndex(MediaStore.Video.Media._ID)
        val displayName = cursor.getColumnIndex(MediaStore.Video.Media.DISPLAY_NAME)
        val title = cursor.getColumnIndex(MediaStore.Video.Media.TITLE)
        val duration = cursor.getColumnIndex(MediaStore.Video.Media.DURATION)
        val size = cursor.getColumnIndex(MediaStore.Video.Media.SIZE)
        val width = cursor.getColumnIndex(MediaStore.Video.Media.WIDTH)
        val height = cursor.getColumnIndex(MediaStore.Video.Media.HEIGHT)
        val resolution = cursor.getColumnIndex(MediaStore.Video.Media.RESOLUTION)
        val mimeType = cursor.getColumnIndex(MediaStore.Video.Media.MIME_TYPE)
        val dateAdded = cursor.getColumnIndex(MediaStore.Video.Media.DATE_ADDED)
        val relativePath = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            cursor.getColumnIndex(MediaStore.Video.Media.RELATIVE_PATH)
        } else -1
        val bucketId = cursor.getColumnIndex(MediaStore.Video.Media.BUCKET_ID)
        val bucketDisplayName = cursor.getColumnIndex(MediaStore.Video.Media.BUCKET_DISPLAY_NAME)
        val volumeName = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            cursor.getColumnIndex(MediaStore.Video.Media.VOLUME_NAME)
        } else -1
        @Suppress("DEPRECATION")
        val data = if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
            cursor.getColumnIndex(MediaStore.Video.Media.DATA)
        } else -1
    }

    data class FolderInfo(
        val folderKey: String,
        val displayName: String,
        val cleanPath: String
    )

    companion object {
        private val VIDEO_EXTENSIONS = setOf(
            "mp4", "m4v", "mkv", "webm", "mov", "avi", "ts", "m2ts", "3gp", "flv", "wmv", "mpg", "mpeg"
        )

        fun requiredMediaPermission(): String {
            return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                Manifest.permission.READ_MEDIA_VIDEO
            } else {
                Manifest.permission.READ_EXTERNAL_STORAGE
            }
        }

        fun isValidVideoEntry(mimeType: String?, displayName: String?): Boolean {
            val mime = mimeType?.lowercase().orEmpty()
            if (mime.startsWith("image/") || mime.startsWith("audio/")) return false
            if (mime.startsWith("video/")) return true
            val ext = displayName?.substringAfterLast('.', "")?.lowercase().orEmpty()
            return ext in VIDEO_EXTENSIONS
        }

        fun isHiddenStoragePath(path: String?): Boolean {
            if (path.isNullOrBlank()) return false
            return path.split('/', '\\').any { segment ->
                segment.startsWith(".") && segment != "." && segment != ".."
            }
        }

        fun parseResolution(raw: String?): Pair<Int, Int>? {
            if (raw.isNullOrBlank()) return null
            val parts = raw.lowercase().split('x', '×', '*')
            if (parts.size != 2) return null
            val w = parts[0].trim().toIntOrNull() ?: return null
            val h = parts[1].trim().toIntOrNull() ?: return null
            return if (w > 0 && h > 0) w to h else null
        }

        fun normalizeEpochMillis(rawEpoch: Long): Long {
            if (rawEpoch <= 0L) return 0L
            // MediaStore DATE_ADDED is in seconds (~1.7e9); guard against ms already passed
            return if (rawEpoch < 10_000_000_000L) rawEpoch * 1000L else rawEpoch
        }

        fun resolveFolderInfo(
            relativePath: String,
            legacyDataPath: String,
            bucketId: String,
            bucketDisplayName: String,
            volumeName: String
        ): FolderInfo {
            val trimmedRel = relativePath.trim().trim('/')
            val parentFromLegacy = if (trimmedRel.isBlank() && legacyDataPath.isNotBlank()) {
                legacyDataPath.substringBeforeLast('/', "").trim('/')
            } else {
                ""
            }
            val effectivePath = when {
                trimmedRel.isNotBlank() -> trimmedRel
                parentFromLegacy.isNotBlank() -> parentFromLegacy
                else -> bucketDisplayName.ifBlank { "Internal Storage" }
            }
            val displayName = when {
                bucketDisplayName.isNotBlank() -> bucketDisplayName
                trimmedRel.isNotBlank() -> trimmedRel.substringAfterLast('/')
                parentFromLegacy.isNotBlank() -> parentFromLegacy.substringAfterLast('/')
                else -> "Internal Storage"
            }.ifBlank { "Internal Storage" }

            val volPrefix = volumeName.ifBlank { "primary" }
            val keySegment = when {
                trimmedRel.isNotBlank() -> trimmedRel
                parentFromLegacy.isNotBlank() -> parentFromLegacy
                bucketId.isNotBlank() -> "bucket_$bucketId"
                else -> displayName
            }
            val folderKey = "ms:$volPrefix:$keySegment"
            return FolderInfo(
                folderKey = folderKey,
                displayName = displayName,
                cleanPath = effectivePath
            )
        }
    }
}
