package com.example.model

data class VideoItem(
    val uri: String,
    val title: String,
    val fileName: String = title,
    val durationMs: Long = 0L,
    val sizeBytes: Long = 0L,
    val dateAddedMs: Long = 0L,
    val folderName: String = "Internal Storage",
    val folderKey: String = folderName,
    val folderUri: String? = null,
    val relativePath: String = "",
    val volumeName: String = "",
    val mimeType: String? = null,
    val lastPositionMs: Long = 0L,
    val lastPlayedAt: Long = 0L,
    val isFavorite: Boolean = false,
    val width: Int = 0,
    val height: Int = 0,
    val chapterCount: Int = 0,
    val externalSubtitleUri: String? = null,
    val mediaStoreId: Long? = null,
    val isFromMediaStore: Boolean = false,
    val chaptersProbed: Boolean = false,
    val isNew: Boolean = false
)

data class WatchedFolder(
    val uri: String,
    val displayName: String,
    val addedAt: Long,
    val videoCount: Int = 0
)

data class VideoFolder(
    val folderKey: String,
    val displayName: String,
    val pathLabel: String,
    val videoCount: Int,
    val totalSizeBytes: Long,
    val isSafFolder: Boolean = false,
    val isSdCard: Boolean = false,
    val parentFolderKey: String? = null,
    val depth: Int = 0,
    val subfolderCount: Int = 0,
    val directVideoCount: Int = videoCount,
    val newVideoCount: Int = 0,
    val presentationCount: Int = 0,
    val newPresentationCount: Int = 0,
    val thumbnailUri: String? = null,
    val thumbnailMediaStoreId: Long? = null
)

data class ExcludedFolder(
    val folderKey: String,
    val displayName: String,
    val excludedAt: Long
)
