package com.example.data.repository

import android.content.Context
import android.content.Intent
import android.database.ContentObserver
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import android.provider.OpenableColumns
import androidx.documentfile.provider.DocumentFile
import com.example.chapter.ChapterExtractor
import com.example.data.local.ExcludedFolderDao
import com.example.data.local.ExcludedFolderEntity
import com.example.data.local.VideoRecordDao
import com.example.data.local.VideoRecordEntity
import com.example.data.local.WatchedFolderDao
import com.example.data.local.WatchedFolderEntity
import com.example.data.media.MediaStoreVideoScanner
import com.example.data.media.ScannedMediaVideo
import com.example.model.ExcludedFolder
import com.example.model.VideoItem
import com.example.model.WatchedFolder
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

class VideoRepository(
    private val context: Context,
    private val videoRecordDao: VideoRecordDao,
    private val watchedFolderDao: WatchedFolderDao,
    private val excludedFolderDao: ExcludedFolderDao,
    private val chapterExtractor: ChapterExtractor,
    private val mediaStoreScanner: MediaStoreVideoScanner = MediaStoreVideoScanner(context)
) {
    private val repoScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val scanMutex = Mutex()
    private var backgroundProbeJob: Job? = null
    private var observerDebounceJob: Job? = null
    private var mediaObserver: ContentObserver? = null

    private val _isScanning = MutableStateFlow(false)
    val isScanning: StateFlow<Boolean> = _isScanning.asStateFlow()

    fun observeAllVideos(): Flow<List<VideoItem>> =
        videoRecordDao.observeAllVideos().map { list -> list.map { it.toDomain() } }

    fun observeRecentVideos(): Flow<List<VideoItem>> =
        videoRecordDao.observeRecentVideos().map { list -> list.map { it.toDomain() } }

    fun observeFavoriteVideos(): Flow<List<VideoItem>> =
        videoRecordDao.observeFavoriteVideos().map { list -> list.map { it.toDomain() } }

    fun observeFolders(): Flow<List<WatchedFolder>> =
        watchedFolderDao.observeFolders().map { list ->
            list.map {
                WatchedFolder(
                    uri = it.uri,
                    displayName = it.displayName,
                    addedAt = it.addedAt,
                    videoCount = it.videoCount
                )
            }
        }

    fun observeExcludedFolders(): Flow<List<ExcludedFolder>> =
        excludedFolderDao.observeExcludedFolders().map { list ->
            list.map {
                ExcludedFolder(
                    folderKey = it.folderKey,
                    displayName = it.displayName,
                    excludedAt = it.excludedAt
                )
            }
        }

    fun hasReadVideoPermission(): Boolean = mediaStoreScanner.hasReadVideoPermission()

    fun startMediaStoreObserver() {
        if (mediaObserver != null || !hasReadVideoPermission()) return
        val observer = object : ContentObserver(Handler(Looper.getMainLooper())) {
            override fun onChange(selfChange: Boolean) {
                onChange(selfChange, null)
            }

            override fun onChange(selfChange: Boolean, uri: Uri?) {
                observerDebounceJob?.cancel()
                observerDebounceJob = repoScope.launch {
                    delay(450L)
                    scanMediaStoreVideos()
                }
            }
        }
        try {
            context.contentResolver.registerContentObserver(
                MediaStore.Video.Media.EXTERNAL_CONTENT_URI,
                true,
                observer
            )
            mediaObserver = observer
        } catch (_: Exception) {
            // Ignore registration failures in restricted environments
        }
    }

    fun stopMediaStoreObserver() {
        observerDebounceJob?.cancel()
        observerDebounceJob = null
        mediaObserver?.let { observer ->
            runCatching { context.contentResolver.unregisterContentObserver(observer) }
        }
        mediaObserver = null
    }

    suspend fun scanMediaStoreVideos(forceChapterProbe: Boolean = false): Int = withContext(Dispatchers.IO) {
        if (!hasReadVideoPermission()) return@withContext 0
        scanMutex.withLock {
            _isScanning.value = true
            try {
                val excluded = excludedFolderDao.getExcludedFolderKeys().toSet()
                val scanned = mediaStoreScanner.scanAllVideos(excluded)
                val syncedCount = syncScannedVideos(scanned)
                launchBackgroundChapterProbing(forceReprobe = forceChapterProbe)
                syncedCount
            } finally {
                _isScanning.value = false
            }
        }
    }

    /**
     * Synchronizes a MediaStore scan snapshot into Room without duplicating records,
     * preserving playback history/favorites/subtitles, and removing deleted entries.
     */
    suspend fun syncScannedVideos(scanned: List<ScannedMediaVideo>): Int = withContext(Dispatchers.IO) {
        val existingAll = videoRecordDao.getAllVideosSnapshot()
        val existingByUri = existingAll.associateBy { it.uri }
        val existingByMediaId = existingAll.mapNotNull { rec ->
            rec.mediaStoreId?.let { it to rec }
        }.toMap()
        val existingSafBySignature = existingAll
            .filter { !it.isFromMediaStore && it.sizeBytes > 0L }
            .associateBy { "${it.fileName.lowercase()}|${it.sizeBytes}" }

        val scannedUris = HashSet<String>(scanned.size)
        val entitiesToUpsert = ArrayList<VideoRecordEntity>(scanned.size)

        for (item in scanned) {
            scannedUris.add(item.uri)
            val safMatch = existingSafBySignature["${item.fileName.lowercase()}|${item.sizeBytes}"]
            val existing = existingByUri[item.uri]
                ?: existingByMediaId[item.mediaStoreId]
                ?: safMatch

            // If an identical SAF record existed under a different URI, migrate its user state and avoid duplicates
            if (safMatch != null && safMatch.uri != item.uri) {
                videoRecordDao.deleteVideoByUri(safMatch.uri)
            }

            val isNewVideo = when {
                existing == null -> true
                existing.folderKey != item.folderKey -> true
                else -> existing.isNew
            }

            entitiesToUpsert.add(
                VideoRecordEntity(
                    uri = item.uri,
                    title = item.title.ifBlank { existing?.title ?: item.fileName },
                    fileName = item.fileName,
                    durationMs = if (item.durationMs > 0L) item.durationMs else (existing?.durationMs ?: 0L),
                    sizeBytes = if (item.sizeBytes > 0L) item.sizeBytes else (existing?.sizeBytes ?: 0L),
                    dateAddedMs = if (item.dateAddedMs > 0L) item.dateAddedMs else (existing?.dateAddedMs ?: 0L),
                    folderName = item.folderName,
                    folderKey = item.folderKey,
                    folderUri = existing?.folderUri,
                    relativePath = item.relativePath,
                    volumeName = item.volumeName,
                    mimeType = item.mimeType ?: existing?.mimeType,
                    lastPositionMs = existing?.lastPositionMs ?: 0L,
                    lastPlayedAt = existing?.lastPlayedAt ?: 0L,
                    isFavorite = existing?.isFavorite ?: false,
                    width = if (item.width > 0) item.width else (existing?.width ?: 0),
                    height = if (item.height > 0) item.height else (existing?.height ?: 0),
                    chapterCount = existing?.chapterCount ?: 0,
                    externalSubtitleUri = existing?.externalSubtitleUri,
                    mediaStoreId = item.mediaStoreId,
                    isFromMediaStore = true,
                    chaptersProbed = existing?.chaptersProbed ?: false,
                    isNew = isNewVideo
                )
            )
        }

        // Upsert in responsive batches so UI displays videos immediately during large scans
        for (chunk in entitiesToUpsert.chunked(25)) {
            videoRecordDao.upsertVideos(chunk)
        }

        // Remove stale MediaStore records that no longer exist on storage
        val staleUris = existingAll
            .filter { it.isFromMediaStore && it.uri !in scannedUris }
            .map { it.uri }
        for (chunk in staleUris.chunked(400)) {
            videoRecordDao.deleteVideosByUris(chunk)
        }

        entitiesToUpsert.size
    }

    private fun launchBackgroundChapterProbing(forceReprobe: Boolean = false) {
        if (forceReprobe) {
            backgroundProbeJob?.cancel()
        } else if (backgroundProbeJob?.isActive == true) {
            return
        }
        backgroundProbeJob = repoScope.launch {
            while (isActive) {
                val pending = videoRecordDao.getVideosNeedingChapterProbe(limit = 20)
                if (pending.isEmpty()) break
                for (record in pending) {
                    if (!isActive) break
                    val uri = Uri.parse(record.uri)
                    val shouldProbeSpecs = record.durationMs <= 0L || record.width <= 0 || record.height <= 0
                    val (dur, w, h) = if (shouldProbeSpecs) {
                        probeVideoDimensionsAndDuration(uri)
                    } else {
                        Triple(record.durationMs, record.width, record.height)
                    }
                    val chapterResult = runCatching {
                        chapterExtractor.extractChapters(record.uri, dur)
                    }.getOrNull()
                    val count = maxOf(chapterResult?.chapters?.size ?: 0, record.chapterCount)
                    videoRecordDao.updateProbedMetadata(
                        uri = record.uri,
                        chapterCount = count,
                        width = w,
                        height = h,
                        durationMs = dur
                    )
                }
            }
        }
    }

    suspend fun getVideoByUri(uri: String): VideoItem? =
        videoRecordDao.getVideoByUri(uri)?.toDomain()

    suspend fun importPickedVideo(uri: Uri): VideoItem = withContext(Dispatchers.IO) {
        tryPersistReadPermission(uri)
        val uriString = uri.toString()
        val existing = videoRecordDao.getVideoByUri(uriString)
        val (displayName, sizeBytes) = queryDisplayNameAndSize(uri)
        val mimeType = context.contentResolver.getType(uri)
        val (durationMs, width, height) = probeVideoDimensionsAndDuration(uri)
        val chapterResult = chapterExtractor.extractChapters(uriString, durationMs)
        val resolvedName = displayName.ifBlank { existing?.title ?: "Video" }
        val resolvedFolderName = existing?.folderName ?: "Picked Files"
        val resolvedFolderKey = existing?.folderKey ?: (existing?.folderUri ?: resolvedFolderName)

        val record = VideoRecordEntity(
            uri = uriString,
            title = resolvedName.substringBeforeLast('.').ifBlank { resolvedName },
            fileName = resolvedName,
            durationMs = if (durationMs > 0L) durationMs else (existing?.durationMs ?: 0L),
            sizeBytes = if (sizeBytes > 0L) sizeBytes else (existing?.sizeBytes ?: 0L),
            dateAddedMs = existing?.dateAddedMs?.takeIf { it > 0L } ?: System.currentTimeMillis(),
            folderName = resolvedFolderName,
            folderKey = resolvedFolderKey,
            folderUri = existing?.folderUri,
            relativePath = existing?.relativePath ?: "",
            volumeName = existing?.volumeName ?: "",
            mimeType = mimeType ?: existing?.mimeType,
            lastPositionMs = existing?.lastPositionMs ?: 0L,
            lastPlayedAt = existing?.lastPlayedAt ?: 0L,
            isFavorite = existing?.isFavorite ?: false,
            width = if (width > 0) width else (existing?.width ?: 0),
            height = if (height > 0) height else (existing?.height ?: 0),
            chapterCount = maxOf(chapterResult.chapters.size, existing?.chapterCount ?: 0),
            externalSubtitleUri = existing?.externalSubtitleUri,
            mediaStoreId = existing?.mediaStoreId,
            isFromMediaStore = existing?.isFromMediaStore ?: false,
            chaptersProbed = true,
            isNew = false
        )
        videoRecordDao.upsertVideo(record)
        record.toDomain()
    }

    suspend fun importFolderTree(treeUri: Uri): Int = withContext(Dispatchers.IO) {
        tryPersistReadPermission(treeUri)
        val rootDoc = DocumentFile.fromTreeUri(context, treeUri) ?: return@withContext 0
        val rootFolderName = rootDoc.name ?: "Selected Folder"
        val folderUriStr = treeUri.toString()

        val discovered = mutableListOf<ScannedSafDocument>()
        collectVideoDocuments(
            dir = rootDoc,
            currentSubPath = "",
            currentDirName = rootFolderName,
            out = discovered,
            depth = 0,
            maxDepth = 4
        )

        val discoveredUris = discovered.map { it.doc.uri.toString() }.toSet()
        val existingInFolder = videoRecordDao.getAllVideosSnapshot()
            .filter { it.folderUri == folderUriStr }
        val staleSafUris = existingInFolder.filter { it.uri !in discoveredUris }.map { it.uri }
        if (staleSafUris.isNotEmpty()) {
            videoRecordDao.deleteVideosByUris(staleSafUris)
        }

        val entities = discovered.mapNotNull { entry ->
            val doc = entry.doc
            val uriStr = doc.uri.toString()
            val existing = videoRecordDao.getVideoByUri(uriStr)
            val name = doc.name ?: return@mapNotNull null
            val (durationMs, width, height) = probeVideoDimensionsAndDuration(doc.uri)
            val chapters = chapterExtractor.extractChapters(uriStr, durationMs)
            val resolvedFolderKey = if (entry.subPath.isBlank()) {
                folderUriStr
            } else {
                "$folderUriStr/${entry.subPath}"
            }
            val resolvedRelativePath = if (entry.subPath.isBlank()) {
                rootFolderName
            } else {
                "$rootFolderName/${entry.subPath}"
            }
            VideoRecordEntity(
                uri = uriStr,
                title = name.substringBeforeLast('.').ifBlank { name },
                fileName = name,
                durationMs = if (durationMs > 0L) durationMs else (existing?.durationMs ?: 0L),
                sizeBytes = doc.length(),
                dateAddedMs = existing?.dateAddedMs?.takeIf { it > 0L }
                    ?: doc.lastModified().takeIf { it > 0L }
                    ?: System.currentTimeMillis(),
                folderName = entry.dirName,
                folderKey = resolvedFolderKey,
                folderUri = folderUriStr,
                relativePath = resolvedRelativePath,
                mimeType = doc.type ?: existing?.mimeType,
                lastPositionMs = existing?.lastPositionMs ?: 0L,
                lastPlayedAt = existing?.lastPlayedAt ?: 0L,
                isFavorite = existing?.isFavorite ?: false,
                width = if (width > 0) width else (existing?.width ?: 0),
                height = if (height > 0) height else (existing?.height ?: 0),
                chapterCount = chapters.chapters.size,
                externalSubtitleUri = existing?.externalSubtitleUri,
                mediaStoreId = null,
                isFromMediaStore = false,
                chaptersProbed = true,
                isNew = existing?.isNew ?: true
            )
        }

        for (chunk in entities.chunked(25)) {
            videoRecordDao.upsertVideos(chunk)
        }

        watchedFolderDao.upsertFolder(
            WatchedFolderEntity(
                uri = folderUriStr,
                displayName = rootFolderName,
                addedAt = System.currentTimeMillis(),
                videoCount = entities.size
            )
        )
        entities.size
    }

    suspend fun refreshAllLibrary(): Int = withContext(Dispatchers.IO) {
        val msCount = scanMediaStoreVideos(forceChapterProbe = false)
        val folders = watchedFolderDao.getAllFolders()
        for (folder in folders) {
            runCatching { importFolderTree(Uri.parse(folder.uri)) }
        }
        msCount
    }

    suspend fun refreshAllFolders() {
        refreshAllLibrary()
    }

    suspend fun excludeFolder(folderKey: String, displayName: String) {
        excludedFolderDao.excludeFolder(
            ExcludedFolderEntity(
                folderKey = folderKey,
                displayName = displayName,
                excludedAt = System.currentTimeMillis()
            )
        )
    }

    suspend fun restoreExcludedFolder(folderKey: String) {
        excludedFolderDao.restoreFolder(folderKey)
        if (hasReadVideoPermission()) {
            scanMediaStoreVideos()
        }
    }

    suspend fun removeFolder(folderUri: String) {
        videoRecordDao.deleteVideosForFolder(folderUri)
        watchedFolderDao.deleteFolder(folderUri)
    }

    suspend fun removeVideo(uri: String) {
        videoRecordDao.deleteVideoByUri(uri)
    }

    suspend fun toggleFavorite(uri: String) {
        val existing = videoRecordDao.getVideoByUri(uri) ?: return
        videoRecordDao.updateFavorite(uri, !existing.isFavorite)
    }

    suspend fun updatePlaybackProgress(uri: String, positionMs: Long, durationMs: Long) {
        videoRecordDao.updatePlaybackProgress(
            uri = uri,
            positionMs = positionMs.coerceAtLeast(0L),
            playedAt = System.currentTimeMillis(),
            durationMs = durationMs
        )
    }

    suspend fun updateVideoSpecs(uri: String, width: Int, height: Int, durationMs: Long) {
        videoRecordDao.updateVideoSpecs(uri, width, height, durationMs)
    }

    suspend fun setExternalSubtitle(uri: String, subtitleUri: String?) {
        videoRecordDao.updateExternalSubtitle(uri, subtitleUri)
    }

    suspend fun markFolderSeen(folderKey: String) {
        videoRecordDao.markFolderSeen(folderKey)
    }

    suspend fun markVideoSeen(uri: String) {
        videoRecordDao.markVideoSeen(uri)
    }

    suspend fun clearPlaybackHistory() {
        videoRecordDao.clearPlaybackHistory()
    }

    private fun tryPersistReadPermission(uri: Uri) {
        try {
            context.contentResolver.takePersistableUriPermission(
                uri,
                Intent.FLAG_GRANT_READ_URI_PERMISSION
            )
        } catch (_: SecurityException) {
            // Some SAF providers do not grant persistable permissions; immediate playback still works.
        } catch (_: UnsupportedOperationException) {
            // Ignore
        }
    }

    private data class ScannedSafDocument(
        val doc: DocumentFile,
        val subPath: String,
        val dirName: String
    )

    private fun collectVideoDocuments(
        dir: DocumentFile,
        currentSubPath: String,
        currentDirName: String,
        out: MutableList<ScannedSafDocument>,
        depth: Int,
        maxDepth: Int
    ) {
        if (depth > maxDepth || out.size >= 500) return
        val children = dir.listFiles()
        var hasNoMedia = false
        for (child in children) {
            if (child.isFile && child.name.equals(".nomedia", ignoreCase = true)) {
                hasNoMedia = true
                break
            }
        }
        if (hasNoMedia) return

        for (child in children) {
            if (child.isDirectory) {
                val name = child.name.orEmpty()
                if (name.isNotBlank() && !name.startsWith(".")) {
                    val nextSubPath = if (currentSubPath.isBlank()) name else "$currentSubPath/$name"
                    collectVideoDocuments(
                        dir = child,
                        currentSubPath = nextSubPath,
                        currentDirName = name,
                        out = out,
                        depth = depth + 1,
                        maxDepth = maxDepth
                    )
                }
            } else if (child.isFile && isSupportedVideoFile(child)) {
                out.add(
                    ScannedSafDocument(
                        doc = child,
                        subPath = currentSubPath,
                        dirName = currentDirName
                    )
                )
            }
        }
    }

    private fun isSupportedVideoFile(file: DocumentFile): Boolean {
        val mime = file.type?.lowercase().orEmpty()
        if (mime.startsWith("image/") || mime.startsWith("audio/")) return false
        if (mime.startsWith("video/")) return true
        val ext = file.name?.substringAfterLast('.', "")?.lowercase().orEmpty()
        return ext in SUPPORTED_VIDEO_EXTENSIONS
    }

    private fun queryDisplayNameAndSize(uri: Uri): Pair<String, Long> {
        var name = uri.lastPathSegment?.substringAfterLast('/') ?: "Video"
        var size = 0L
        try {
            context.contentResolver.query(uri, null, null, null, null)?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val nameIdx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    if (nameIdx >= 0) {
                        cursor.getString(nameIdx)?.let { name = it }
                    }
                    val sizeIdx = cursor.getColumnIndex(OpenableColumns.SIZE)
                    if (sizeIdx >= 0 && !cursor.isNull(sizeIdx)) {
                        size = cursor.getLong(sizeIdx)
                    }
                }
            }
        } catch (_: Exception) {
            // Fallback to URI segment
        }
        return name to size
    }

    private fun probeVideoDimensionsAndDuration(uri: Uri): Triple<Long, Int, Int> {
        val retriever = MediaMetadataRetriever()
        return try {
            retriever.setDataSource(context, uri)
            val duration = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)
                ?.toLongOrNull() ?: 0L
            val width = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)
                ?.toIntOrNull() ?: 0
            val height = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)
                ?.toIntOrNull() ?: 0
            Triple(duration, width, height)
        } catch (_: Exception) {
            Triple(0L, 0, 0)
        } finally {
            runCatching { retriever.release() }
        }
    }

    private fun VideoRecordEntity.toDomain(): VideoItem = VideoItem(
        uri = uri,
        title = title,
        fileName = fileName.ifBlank { title },
        durationMs = durationMs,
        sizeBytes = sizeBytes,
        dateAddedMs = dateAddedMs,
        folderName = folderName,
        folderKey = folderKey.ifBlank { folderUri ?: folderName },
        folderUri = folderUri,
        relativePath = relativePath,
        volumeName = volumeName,
        mimeType = mimeType,
        lastPositionMs = lastPositionMs,
        lastPlayedAt = lastPlayedAt,
        isFavorite = isFavorite,
        width = width,
        height = height,
        chapterCount = chapterCount,
        externalSubtitleUri = externalSubtitleUri,
        mediaStoreId = mediaStoreId,
        isFromMediaStore = isFromMediaStore,
        chaptersProbed = chaptersProbed,
        isNew = isNew
    )

    companion object {
        private val SUPPORTED_VIDEO_EXTENSIONS = setOf(
            "mp4", "m4v", "mkv", "webm", "mov", "avi", "ts", "m2ts", "3gp", "flv", "wmv", "mpg", "mpeg"
        )
    }
}
