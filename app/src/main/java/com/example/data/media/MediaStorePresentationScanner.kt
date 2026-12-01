package com.example.data.media

import android.content.ContentUris
import android.content.Context
import android.database.Cursor
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import com.example.model.PresentationFormat

data class ScannedMediaPresentation(
    val mediaStoreId: Long,
    val uri: String,
    val title: String,
    val fileName: String,
    val format: PresentationFormat,
    val sizeBytes: Long,
    val mimeType: String?,
    val lastModifiedMs: Long,
    val folderName: String,
    val folderKey: String,
    val relativePath: String,
    val volumeName: String
)

/**
 * Queries Android's MediaStore.Files index for PowerPoint and OpenDocument presentations
 * (`.pptx`, `.ppt`, `.ppsx`, `.pps`, `.odp`) across accessible internal storage, Downloads,
 * Documents, and SD card volumes exposed by Android without requesting unrestricted storage access.
 */
class MediaStorePresentationScanner(private val context: Context) {

    fun scanAllPresentations(
        excludedFolderKeys: Set<String> = emptySet()
    ): List<ScannedMediaPresentation> {
        val collectionUri: Uri = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            MediaStore.Files.getContentUri(MediaStore.VOLUME_EXTERNAL)
        } else {
            MediaStore.Files.getContentUri("external")
        }

        val projection = buildProjection()
        val sortOrder = "${MediaStore.Files.FileColumns.DATE_MODIFIED} DESC"
        val results = mutableListOf<ScannedMediaPresentation>()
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
            // Scoped storage restriction on older/restricted devices; SAF folders still work.
            return results
        } catch (_: Exception) {
            return results
        }

        return results
    }

    private fun buildProjection(): Array<String> {
        val cols = mutableListOf(
            MediaStore.Files.FileColumns._ID,
            MediaStore.Files.FileColumns.DISPLAY_NAME,
            MediaStore.Files.FileColumns.TITLE,
            MediaStore.Files.FileColumns.SIZE,
            MediaStore.Files.FileColumns.MIME_TYPE,
            MediaStore.Files.FileColumns.DATE_MODIFIED,
            MediaStore.Files.FileColumns.DATE_ADDED
        )
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            cols.add(MediaStore.MediaColumns.RELATIVE_PATH)
            cols.add(MediaStore.MediaColumns.BUCKET_ID)
            cols.add(MediaStore.MediaColumns.BUCKET_DISPLAY_NAME)
            cols.add(MediaStore.MediaColumns.VOLUME_NAME)
        } else {
            @Suppress("DEPRECATION")
            cols.add(MediaStore.MediaColumns.DATA)
        }
        return cols.toTypedArray()
    }

    private fun readCursorRow(
        cursor: Cursor,
        idx: ColumnIndices,
        collectionUri: Uri
    ): ScannedMediaPresentation? {
        if (idx.id < 0) return null
        val id = cursor.getLong(idx.id)
        if (id <= 0L) return null

        val mimeType = idx.mimeType.takeIf { it >= 0 }?.let { cursor.getString(it) }
        val displayName = idx.displayName.takeIf { it >= 0 }?.let { cursor.getString(it) }.orEmpty()
        val rawTitle = idx.title.takeIf { it >= 0 }?.let { cursor.getString(it) }.orEmpty()
        val relativePathRaw = idx.relativePath.takeIf { it >= 0 }?.let { cursor.getString(it) }.orEmpty()
        val legacyDataPath = idx.data.takeIf { it >= 0 }?.let { cursor.getString(it) }.orEmpty()

        val nameCandidate = displayName.ifBlank {
            legacyDataPath.substringAfterLast('/', "").ifBlank { rawTitle }
        }
        val format = resolveSupportedPresentationFormat(nameCandidate, mimeType) ?: return null

        if (MediaStoreVideoScanner.isHiddenStoragePath(relativePathRaw) ||
            MediaStoreVideoScanner.isHiddenStoragePath(legacyDataPath) ||
            nameCandidate.startsWith(".")
        ) {
            return null
        }

        val volumeName = idx.volumeName.takeIf { it >= 0 }?.let { cursor.getString(it) }.orEmpty()
        val bucketId = idx.bucketId.takeIf { it >= 0 }?.let { cursor.getString(it) }.orEmpty()
        val bucketDisplayName = idx.bucketDisplayName.takeIf { it >= 0 }?.let { cursor.getString(it) }.orEmpty()

        val sizeBytes = idx.size.takeIf { it >= 0 && !cursor.isNull(it) }
            ?.let { cursor.getLong(it) }?.coerceAtLeast(0L) ?: 0L
        val dateModifiedRaw = idx.dateModified.takeIf { it >= 0 && !cursor.isNull(it) }
            ?.let { cursor.getLong(it) }?.coerceAtLeast(0L) ?: 0L
        val dateAddedRaw = idx.dateAdded.takeIf { it >= 0 && !cursor.isNull(it) }
            ?.let { cursor.getLong(it) }?.coerceAtLeast(0L) ?: 0L
        val lastModifiedMs = MediaStoreVideoScanner.normalizeEpochMillis(
            if (dateModifiedRaw > 0L) dateModifiedRaw else dateAddedRaw
        )

        val folderInfo = MediaStoreVideoScanner.resolveFolderInfo(
            relativePath = relativePathRaw,
            legacyDataPath = legacyDataPath,
            bucketId = bucketId,
            bucketDisplayName = bucketDisplayName,
            volumeName = volumeName
        )

        val fileName = nameCandidate.ifBlank { "Presentation_$id.${format.label.lowercase()}" }
        val cleanTitle = rawTitle.ifBlank {
            fileName.substringBeforeLast('.').ifBlank { fileName }
        }

        val baseUri = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && volumeName.isNotBlank()) {
            MediaStore.Files.getContentUri(volumeName)
        } else {
            collectionUri
        }
        val contentUri = ContentUris.withAppendedId(baseUri, id).toString()

        return ScannedMediaPresentation(
            mediaStoreId = id,
            uri = contentUri,
            title = cleanTitle,
            fileName = fileName,
            format = format,
            sizeBytes = sizeBytes,
            mimeType = mimeType,
            lastModifiedMs = lastModifiedMs,
            folderName = folderInfo.displayName,
            folderKey = folderInfo.folderKey,
            relativePath = folderInfo.cleanPath,
            volumeName = volumeName
        )
    }

    private class ColumnIndices(cursor: Cursor) {
        val id = cursor.getColumnIndex(MediaStore.Files.FileColumns._ID)
        val displayName = cursor.getColumnIndex(MediaStore.Files.FileColumns.DISPLAY_NAME)
        val title = cursor.getColumnIndex(MediaStore.Files.FileColumns.TITLE)
        val size = cursor.getColumnIndex(MediaStore.Files.FileColumns.SIZE)
        val mimeType = cursor.getColumnIndex(MediaStore.Files.FileColumns.MIME_TYPE)
        val dateModified = cursor.getColumnIndex(MediaStore.Files.FileColumns.DATE_MODIFIED)
        val dateAdded = cursor.getColumnIndex(MediaStore.Files.FileColumns.DATE_ADDED)
        val relativePath = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            cursor.getColumnIndex(MediaStore.MediaColumns.RELATIVE_PATH)
        } else -1
        val bucketId = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            cursor.getColumnIndex(MediaStore.MediaColumns.BUCKET_ID)
        } else -1
        val bucketDisplayName = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            cursor.getColumnIndex(MediaStore.MediaColumns.BUCKET_DISPLAY_NAME)
        } else -1
        val volumeName = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            cursor.getColumnIndex(MediaStore.MediaColumns.VOLUME_NAME)
        } else -1
        @Suppress("DEPRECATION")
        val data = if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
            cursor.getColumnIndex(MediaStore.MediaColumns.DATA)
        } else -1
    }

    companion object {
        fun resolveSupportedPresentationFormat(
            fileName: String?,
            mimeType: String?
        ): PresentationFormat? {
            val resolved = PresentationFormat.fromFileNameAndMime(fileName, mimeType)
            return if (resolved != PresentationFormat.UNKNOWN) resolved else null
        }

        fun isSupportedPresentationEntry(fileName: String?, mimeType: String?): Boolean {
            return resolveSupportedPresentationFormat(fileName, mimeType) != null
        }
    }
}
