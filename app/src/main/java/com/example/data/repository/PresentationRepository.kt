package com.example.data.repository

import android.content.Context
import android.content.Intent
import android.database.ContentObserver
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import android.provider.OpenableColumns
import androidx.documentfile.provider.DocumentFile
import com.example.data.local.ExcludedFolderDao
import com.example.data.local.PresentationRecordDao
import com.example.data.local.PresentationRecordEntity
import com.example.data.local.WatchedFolderDao
import com.example.data.media.MediaStorePresentationScanner
import com.example.data.media.ScannedMediaPresentation
import com.example.model.PresentationFormat
import com.example.model.PresentationItem
import com.example.presentation.PresentationCacheManager
import com.example.presentation.PresentationOpenResult
import com.example.presentation.PresentationRenderer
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

/**
 * Manages PowerPoint / ODP presentation discovery, incremental Room sync without duplicate records,
 * background slide count + Slide 0 thumbnail caching, and SAF/Document picking.
 */
class PresentationRepository(
    private val context: Context,
    private val presentationRecordDao: PresentationRecordDao,
    private val watchedFolderDao: WatchedFolderDao,
    private val excludedFolderDao: ExcludedFolderDao,
    private val presentationRenderer: PresentationRenderer,
    private val cacheManager: PresentationCacheManager,
    private val scanner: MediaStorePresentationScanner = MediaStorePresentationScanner(context)
) {
    private val repoScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val scanMutex = Mutex()
    private var backgroundProbeJob: Job? = null
    private var observerDebounceJob: Job? = null
    private var filesObserver: ContentObserver? = null

    private val _isScanning = MutableStateFlow(false)
    val isScanning: StateFlow<Boolean> = _isScanning.asStateFlow()

    fun observeAllPresentations(): Flow<List<PresentationItem>> =
        presentationRecordDao.observeAllPresentations().map { list -> list.map { it.toDomain() } }

    fun observeRecentPresentations(): Flow<List<PresentationItem>> =
        presentationRecordDao.observeRecentPresentations().map { list -> list.map { it.toDomain() } }

    fun observeFavoritePresentations(): Flow<List<PresentationItem>> =
        presentationRecordDao.observeFavoritePresentations().map { list -> list.map { it.toDomain() } }

    fun startMediaStoreObserver() {
        if (filesObserver != null) return
        val observer = object : ContentObserver(Handler(Looper.getMainLooper())) {
            override fun onChange(selfChange: Boolean) {
                onChange(selfChange, null)
            }

            override fun onChange(selfChange: Boolean, uri: Uri?) {
                observerDebounceJob?.cancel()
                observerDebounceJob = repoScope.launch {
                    delay(600L)
                    scanAllPresentations()
                }
            }
        }
        try {
            val uri = if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.Q) {
                MediaStore.Files.getContentUri(MediaStore.VOLUME_EXTERNAL)
            } else {
                MediaStore.Files.getContentUri("external")
            }
            context.contentResolver.registerContentObserver(uri, true, observer)
            filesObserver = observer
        } catch (_: Exception) {
            // Ignore in restricted environments
        }
    }

    fun stopMediaStoreObserver() {
        observerDebounceJob?.cancel()
        observerDebounceJob = null
        filesObserver?.let { obs ->
            runCatching { context.contentResolver.unregisterContentObserver(obs) }
        }
        filesObserver = null
    }

    suspend fun scanAllPresentations(): Int = withContext(Dispatchers.IO) {
        scanMutex.withLock {
            _isScanning.value = true
            try {
                val excluded = excludedFolderDao.getExcludedFolderKeys().toSet()
                val scannedMediaStore = scanner.scanAllPresentations(excluded)
                val msCount = syncScannedPresentations(scannedMediaStore)

                val watchedFolders = watchedFolderDao.getAllFolders()
                var safCount = 0
                for (folder in watchedFolders) {
                    safCount += runCatching {
                        scanSafFolderForPresentations(Uri.parse(folder.uri))
                    }.getOrDefault(0)
                }

                launchBackgroundProbing()
                msCount + safCount
            } finally {
                _isScanning.value = false
            }
        }
    }

    /**
     * Synchronizes MediaStore presentation entries incrementally:
     * - Preserves lastViewedSlideIndex, lastOpenedAt, isFavorite, cached thumbnail, and isNew state.
     * - Never marks previously discovered presentations as new on subsequent scans.
     * - Removes deleted/moved MediaStore entries cleanly.
     */
    suspend fun syncScannedPresentations(scanned: List<ScannedMediaPresentation>): Int =
        withContext(Dispatchers.IO) {
            val existingAll = presentationRecordDao.getAllPresentationsSnapshot()
            val existingByUri = existingAll.associateBy { it.uri }
            val existingByMediaId = existingAll.mapNotNull { rec ->
                rec.mediaStoreId?.let { it to rec }
            }.toMap()
            val existingSafBySignature = existingAll
                .filter { !it.isFromMediaStore && it.sizeBytes > 0L }
                .associateBy { "${it.fileName.lowercase()}|${it.sizeBytes}" }

            val scannedUris = HashSet<String>(scanned.size)
            val entitiesToUpsert = ArrayList<PresentationRecordEntity>(scanned.size)

            for (item in scanned) {
                scannedUris.add(item.uri)
                val safMatch = existingSafBySignature["${item.fileName.lowercase()}|${item.sizeBytes}"]
                val existing = existingByUri[item.uri]
                    ?: existingByMediaId[item.mediaStoreId]
                    ?: safMatch

                if (safMatch != null && safMatch.uri != item.uri) {
                    presentationRecordDao.deletePresentationByUri(safMatch.uri)
                }

                val currentSignature = PresentationCacheManager.buildSignature(item.sizeBytes, item.lastModifiedMs)
                val signatureUnchanged = existing != null &&
                    existing.cachedSignature.isNotBlank() &&
                    existing.cachedSignature == currentSignature

                val isNewDeck = when {
                    existing == null -> true
                    existing.folderKey != item.folderKey -> true
                    else -> existing.isNew
                }

                entitiesToUpsert.add(
                    PresentationRecordEntity(
                        uri = item.uri,
                        title = item.title.ifBlank { existing?.title ?: item.fileName },
                        fileName = item.fileName,
                        format = item.format.name,
                        sizeBytes = if (item.sizeBytes > 0L) item.sizeBytes else (existing?.sizeBytes ?: 0L),
                        lastModifiedMs = if (item.lastModifiedMs > 0L) item.lastModifiedMs else (existing?.lastModifiedMs ?: 0L),
                        folderName = item.folderName,
                        folderKey = item.folderKey,
                        folderUri = existing?.folderUri,
                        relativePath = item.relativePath,
                        volumeName = item.volumeName,
                        mimeType = item.mimeType ?: existing?.mimeType,
                        slideCount = if (signatureUnchanged) existing!!.slideCount else 0,
                        lastViewedSlideIndex = existing?.lastViewedSlideIndex ?: 0,
                        lastOpenedAt = existing?.lastOpenedAt ?: 0L,
                        isFavorite = existing?.isFavorite ?: false,
                        thumbnailPath = if (signatureUnchanged) existing?.thumbnailPath else null,
                        cachedSignature = if (signatureUnchanged) currentSignature else "",
                        mediaStoreId = item.mediaStoreId,
                        isFromMediaStore = true,
                        isNew = isNewDeck,
                        isPasswordProtected = if (signatureUnchanged) existing?.isPasswordProtected ?: false else false,
                        renderWarning = if (signatureUnchanged) existing?.renderWarning else null
                    )
                )
            }

            for (chunk in entitiesToUpsert.chunked(25)) {
                presentationRecordDao.upsertPresentations(chunk)
            }

            val staleUris = existingAll
                .filter { it.isFromMediaStore && it.uri !in scannedUris }
                .map { it.uri }
            for (chunk in staleUris.chunked(400)) {
                presentationRecordDao.deletePresentationsByUris(chunk)
            }

            entitiesToUpsert.size
        }

    suspend fun scanSafFolderForPresentations(treeUri: Uri): Int = withContext(Dispatchers.IO) {
        tryPersistReadPermission(treeUri)
        val rootDoc = DocumentFile.fromTreeUri(context, treeUri) ?: return@withContext 0
        val rootFolderName = rootDoc.name ?: "Selected Folder"
        val folderUriStr = treeUri.toString()

        val discovered = mutableListOf<ScannedSafPresentation>()
        collectPresentationDocuments(
            dir = rootDoc,
            currentSubPath = "",
            currentDirName = rootFolderName,
            out = discovered,
            depth = 0,
            maxDepth = 4
        )

        val discoveredUris = discovered.map { it.doc.uri.toString() }.toSet()
        val existingInFolder = presentationRecordDao.getAllPresentationsSnapshot()
            .filter { it.folderUri == folderUriStr }
        val staleSafUris = existingInFolder.filter { it.uri !in discoveredUris }.map { it.uri }
        if (staleSafUris.isNotEmpty()) {
            presentationRecordDao.deletePresentationsByUris(staleSafUris)
        }

        val entities = discovered.mapNotNull { entry ->
            val doc = entry.doc
            val uriStr = doc.uri.toString()
            val name = doc.name ?: return@mapNotNull null
            val format = MediaStorePresentationScanner.resolveSupportedPresentationFormat(name, doc.type)
                ?: return@mapNotNull null

            val existing = presentationRecordDao.getPresentationByUri(uriStr)
            val size = doc.length().coerceAtLeast(0L)
            val modified = doc.lastModified().coerceAtLeast(0L).takeIf { it > 0L }
                ?: existing?.lastModifiedMs
                ?: System.currentTimeMillis()
            val currentSig = PresentationCacheManager.buildSignature(size, modified)
            val sigUnchanged = existing != null && existing.cachedSignature == currentSig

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

            PresentationRecordEntity(
                uri = uriStr,
                title = name.substringBeforeLast('.').ifBlank { name },
                fileName = name,
                format = format.name,
                sizeBytes = size,
                lastModifiedMs = modified,
                folderName = entry.dirName,
                folderKey = resolvedFolderKey,
                folderUri = folderUriStr,
                relativePath = resolvedRelativePath,
                mimeType = doc.type ?: existing?.mimeType,
                slideCount = if (sigUnchanged) existing!!.slideCount else 0,
                lastViewedSlideIndex = existing?.lastViewedSlideIndex ?: 0,
                lastOpenedAt = existing?.lastOpenedAt ?: 0L,
                isFavorite = existing?.isFavorite ?: false,
                thumbnailPath = if (sigUnchanged) existing?.thumbnailPath else null,
                cachedSignature = if (sigUnchanged) currentSig else "",
                mediaStoreId = null,
                isFromMediaStore = false,
                isNew = existing?.isNew ?: true,
                isPasswordProtected = if (sigUnchanged) existing?.isPasswordProtected ?: false else false,
                renderWarning = if (sigUnchanged) existing?.renderWarning else null
            )
        }

        for (chunk in entities.chunked(25)) {
            presentationRecordDao.upsertPresentations(chunk)
        }
        launchBackgroundProbing()
        entities.size
    }

    suspend fun importPickedPresentation(uri: Uri): PresentationItem = withContext(Dispatchers.IO) {
        tryPersistReadPermission(uri)
        val uriString = uri.toString()
        val existing = presentationRecordDao.getPresentationByUri(uriString)
        val (displayName, sizeBytes) = queryDisplayNameAndSize(uri)
        val mimeType = runCatching { context.contentResolver.getType(uri) }.getOrNull()
        val resolvedName = displayName.ifBlank { existing?.fileName ?: "Presentation.pptx" }
        val format = PresentationFormat.fromFileNameAndMime(resolvedName, mimeType)

        val lastMod = existing?.lastModifiedMs?.takeIf { it > 0L } ?: System.currentTimeMillis()
        val sig = PresentationCacheManager.buildSignature(sizeBytes, lastMod)
        var slideCount = existing?.slideCount ?: 0
        var thumbPath = existing?.thumbnailPath
        var isPwd = existing?.isPasswordProtected ?: false
        var warning = existing?.renderWarning

        if (slideCount <= 0 || thumbPath == null || existing?.cachedSignature != sig) {
            val probe = probeSinglePresentation(uri, resolvedName, sig)
            if (probe.slideCount > 0) slideCount = probe.slideCount
            if (probe.thumbnailPath != null) thumbPath = probe.thumbnailPath
            isPwd = probe.isPasswordProtected
            warning = probe.warning
        }

        val record = PresentationRecordEntity(
            uri = uriString,
            title = resolvedName.substringBeforeLast('.').ifBlank { resolvedName },
            fileName = resolvedName,
            format = format.name,
            sizeBytes = if (sizeBytes > 0L) sizeBytes else (existing?.sizeBytes ?: 0L),
            lastModifiedMs = lastMod,
            folderName = existing?.folderName ?: "Documents",
            folderKey = existing?.folderKey ?: (existing?.folderUri ?: "picked_presentations"),
            folderUri = existing?.folderUri,
            relativePath = existing?.relativePath ?: "",
            volumeName = existing?.volumeName ?: "",
            mimeType = mimeType ?: existing?.mimeType,
            slideCount = slideCount,
            lastViewedSlideIndex = existing?.lastViewedSlideIndex ?: 0,
            lastOpenedAt = existing?.lastOpenedAt ?: 0L,
            isFavorite = existing?.isFavorite ?: false,
            thumbnailPath = thumbPath,
            cachedSignature = sig,
            mediaStoreId = existing?.mediaStoreId,
            isFromMediaStore = existing?.isFromMediaStore ?: false,
            isNew = false,
            isPasswordProtected = isPwd,
            renderWarning = warning
        )
        presentationRecordDao.upsertPresentation(record)
        record.toDomain()
    }

    private fun launchBackgroundProbing() {
        if (backgroundProbeJob?.isActive == true) return
        backgroundProbeJob = repoScope.launch {
            while (isActive) {
                val pending = presentationRecordDao.getPresentationsNeedingProbe(limit = 10)
                if (pending.isEmpty()) break
                for (record in pending) {
                    if (!isActive) break
                    val uri = Uri.parse(record.uri)
                    val sig = PresentationCacheManager.buildSignature(record.sizeBytes, record.lastModifiedMs)
                    val probe = probeSinglePresentation(uri, record.fileName, sig)
                    presentationRecordDao.updateProbedMetadata(
                        uri = record.uri,
                        slideCount = if (probe.slideCount > 0) probe.slideCount else record.slideCount,
                        thumbnailPath = probe.thumbnailPath ?: record.thumbnailPath,
                        cachedSignature = sig,
                        isPasswordProtected = probe.isPasswordProtected,
                        renderWarning = probe.warning
                    )
                }
            }
        }
    }

    private data class ProbeResult(
        val slideCount: Int = 0,
        val thumbnailPath: String? = null,
        val isPasswordProtected: Boolean = false,
        val warning: String? = null
    )

    private suspend fun probeSinglePresentation(
        uri: Uri,
        fileName: String,
        signature: String
    ): ProbeResult {
        val existingThumb = cacheManager.getCachedThumbnailFile(uri.toString(), signature, 0)
        return when (val openResult = presentationRenderer.open(context, uri, fileNameHint = fileName)) {
            is PresentationOpenResult.Success -> {
                openResult.session.use { session ->
                    val info = session.documentInfo
                    var thumbPath = existingThumb?.absolutePath
                    if (thumbPath == null && info.slideCount > 0) {
                        val bmp = runCatching {
                            session.renderThumbnail(0, maxWidthPx = 360, maxHeightPx = 220)
                        }.getOrNull()
                        if (bmp != null) {
                            thumbPath = cacheManager.saveThumbnail(
                                uri = uri.toString(),
                                signature = signature,
                                slideIndex = 0,
                                bitmap = bmp
                            )?.absolutePath
                        }
                    }
                    val warning = buildString {
                        if (info.unsupportedNotes.isNotEmpty()) {
                            append(info.unsupportedNotes.first())
                        }
                    }.ifBlank { null }
                    ProbeResult(
                        slideCount = info.slideCount,
                        thumbnailPath = thumbPath,
                        isPasswordProtected = false,
                        warning = warning
                    )
                }
            }

            is PresentationOpenResult.PasswordRequired -> {
                ProbeResult(
                    slideCount = 0,
                    thumbnailPath = null,
                    isPasswordProtected = true,
                    warning = openResult.message
                )
            }

            is PresentationOpenResult.Error -> {
                ProbeResult(
                    slideCount = 0,
                    thumbnailPath = existingThumb?.absolutePath,
                    isPasswordProtected = false,
                    warning = openResult.message
                )
            }
        }
    }

    suspend fun getPresentationByUri(uri: String): PresentationItem? =
        presentationRecordDao.getPresentationByUri(uri)?.toDomain()

    suspend fun updateReadingProgress(uri: String, slideIndex: Int, slideCount: Int) {
        presentationRecordDao.updateReadingProgress(
            uri = uri,
            slideIndex = slideIndex.coerceAtLeast(0),
            openedAt = System.currentTimeMillis(),
            slideCount = slideCount
        )
    }

    suspend fun updateProbedAfterOpen(
        uri: String,
        slideCount: Int,
        thumbnailPath: String?,
        signature: String,
        isPasswordProtected: Boolean,
        warning: String?
    ) {
        presentationRecordDao.updateProbedMetadata(
            uri = uri,
            slideCount = slideCount,
            thumbnailPath = thumbnailPath,
            cachedSignature = signature,
            isPasswordProtected = isPasswordProtected,
            renderWarning = warning
        )
    }

    suspend fun toggleFavorite(uri: String) {
        val existing = presentationRecordDao.getPresentationByUri(uri) ?: return
        presentationRecordDao.updateFavorite(uri, !existing.isFavorite)
    }

    suspend fun markFolderPresentationsSeen(folderKey: String) {
        presentationRecordDao.markFolderPresentationsSeen(folderKey)
    }

    suspend fun markPresentationSeen(uri: String) {
        presentationRecordDao.markPresentationSeen(uri)
    }

    suspend fun removePresentationsForFolder(folderUri: String) {
        presentationRecordDao.deletePresentationsForFolder(folderUri)
    }

    suspend fun removePresentation(uri: String) {
        presentationRecordDao.deletePresentationByUri(uri)
        cacheManager.clearDeckMemory(uri)
    }

    suspend fun clearPresentationHistory() {
        presentationRecordDao.clearPresentationHistory()
    }

    private fun tryPersistReadPermission(uri: Uri) {
        try {
            context.contentResolver.takePersistableUriPermission(
                uri,
                Intent.FLAG_GRANT_READ_URI_PERMISSION
            )
        } catch (_: SecurityException) {
            // Ignore when URI isn't persistable
        } catch (_: UnsupportedOperationException) {
            // Ignore
        }
    }

    private data class ScannedSafPresentation(
        val doc: DocumentFile,
        val subPath: String,
        val dirName: String
    )

    private fun collectPresentationDocuments(
        dir: DocumentFile,
        currentSubPath: String,
        currentDirName: String,
        out: MutableList<ScannedSafPresentation>,
        depth: Int,
        maxDepth: Int
    ) {
        if (depth > maxDepth || out.size >= 400) return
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
                    collectPresentationDocuments(
                        dir = child,
                        currentSubPath = nextSubPath,
                        currentDirName = name,
                        out = out,
                        depth = depth + 1,
                        maxDepth = maxDepth
                    )
                }
            } else if (child.isFile && MediaStorePresentationScanner.isSupportedPresentationEntry(child.name, child.type)) {
                out.add(
                    ScannedSafPresentation(
                        doc = child,
                        subPath = currentSubPath,
                        dirName = currentDirName
                    )
                )
            }
        }
    }

    private fun queryDisplayNameAndSize(uri: Uri): Pair<String, Long> {
        var name = uri.lastPathSegment?.substringAfterLast('/') ?: "Presentation.pptx"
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
            // Fallback
        }
        return name to size
    }

    private fun PresentationRecordEntity.toDomain(): PresentationItem = PresentationItem(
        uri = uri,
        title = title,
        fileName = fileName.ifBlank { title },
        format = runCatching { PresentationFormat.valueOf(format) }
            .getOrDefault(PresentationFormat.fromFileNameAndMime(fileName, mimeType)),
        sizeBytes = sizeBytes,
        lastModifiedMs = lastModifiedMs,
        folderName = folderName,
        folderKey = folderKey.ifBlank { folderUri ?: folderName },
        folderUri = folderUri,
        relativePath = relativePath,
        volumeName = volumeName,
        mimeType = mimeType,
        slideCount = slideCount,
        lastViewedSlideIndex = lastViewedSlideIndex,
        lastOpenedAt = lastOpenedAt,
        isFavorite = isFavorite,
        thumbnailPath = thumbnailPath,
        cachedSignature = cachedSignature,
        mediaStoreId = mediaStoreId,
        isFromMediaStore = isFromMediaStore,
        isNew = isNew,
        isPasswordProtected = isPasswordProtected,
        renderWarning = renderWarning
    )
}
