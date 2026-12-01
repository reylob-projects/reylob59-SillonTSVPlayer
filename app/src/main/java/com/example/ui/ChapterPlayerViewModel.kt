package com.example.ui

import android.net.Uri
import android.provider.MediaStore
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.AppContainer
import com.example.cast.ChapterCastOptionsProvider
import com.example.model.AspectRatioMode
import com.example.model.Chapter
import com.example.model.ExcludedFolder
import com.example.model.MediaPermissionStatus
import com.example.model.PlaybackState
import com.example.model.PlayerSettings
import com.example.model.PresentationEnginePreference
import com.example.model.PresentationItem
import com.example.model.PresentationReaderState
import com.example.model.SlideFitMode
import com.example.model.SortDirection
import com.example.model.TrackOption
import com.example.model.VideoFolder
import com.example.model.VideoItem
import com.example.model.VideoSortOption
import com.example.model.WatchedFolder

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class ChapterPlayerViewModel(
    private val appContext: android.content.Context,
    private val container: AppContainer
) : ViewModel() {

    val playbackManager = container.playbackManager
    val presentationPlayerManager = container.presentationPlayerManager

    val playbackState: StateFlow<PlaybackState> = playbackManager.playbackState
    val playerFlow = playbackManager.playerFlow
    val subtitleCues = playbackManager.subtitleCues
    val isCastSdkAvailable = container.castManager.isCastSdkAvailable
    val castPresentationError = container.castManager.castPresentationError

    val presentationReaderState: StateFlow<PresentationReaderState> =
        presentationPlayerManager.readerState
    val activeSlideBitmap = presentationPlayerManager.activeSlideBitmap

    val allVideos: StateFlow<List<VideoItem>> = container.videoRepository.observeAllVideos()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val recentVideos: StateFlow<List<VideoItem>> = container.videoRepository.observeRecentVideos()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val favoriteVideos: StateFlow<List<VideoItem>> = container.videoRepository.observeFavoriteVideos()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val allPresentations: StateFlow<List<PresentationItem>> =
        container.presentationRepository.observeAllPresentations()
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val recentPresentations: StateFlow<List<PresentationItem>> =
        container.presentationRepository.observeRecentPresentations()
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val favoritePresentations: StateFlow<List<PresentationItem>> =
        container.presentationRepository.observeFavoritePresentations()
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val watchedFolders: StateFlow<List<WatchedFolder>> = container.videoRepository.observeFolders()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val excludedFolders: StateFlow<List<ExcludedFolder>> = container.videoRepository.observeExcludedFolders()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val discoveredFolders: StateFlow<List<VideoFolder>> = combine(
        allVideos,
        allPresentations,
        watchedFolders,
        excludedFolders
    ) { videos, presentations, safFolders, excluded ->
        buildDiscoveredFolders(
            videos = videos,
            safFolders = safFolders,
            excluded = excluded,
            presentations = presentations
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val settings: StateFlow<PlayerSettings> = container.settingsDataStore.settingsFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), PlayerSettings())

    val isScanning: StateFlow<Boolean> = combine(
        container.videoRepository.isScanning,
        container.presentationRepository.isScanning
    ) { videoScan, presScan ->
        videoScan || presScan
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), false)

    private val _permissionStatus = MutableStateFlow(
        if (container.videoRepository.hasReadVideoPermission()) {
            MediaPermissionStatus.GRANTED
        } else {
            MediaPermissionStatus.UNKNOWN
        }
    )
    val permissionStatus: StateFlow<MediaPermissionStatus> = _permissionStatus.asStateFlow()

    private val _isImporting = MutableStateFlow(false)
    val isImporting: StateFlow<Boolean> = _isImporting.asStateFlow()

    private val _libraryNotice = MutableStateFlow<String?>(null)
    val libraryNotice: StateFlow<String?> = _libraryNotice.asStateFlow()

    private var hasAutoPromptedPermission = false

    fun shouldAutoRequestMediaPermission(): Boolean {
        if (container.videoRepository.hasReadVideoPermission()) {
            _permissionStatus.value = MediaPermissionStatus.GRANTED
            return false
        }
        if (hasAutoPromptedPermission) return false
        hasAutoPromptedPermission = true
        return true
    }

    fun onForegroundStart() {
        if (container.videoRepository.hasReadVideoPermission()) {
            _permissionStatus.value = MediaPermissionStatus.GRANTED
            container.videoRepository.startMediaStoreObserver()
            viewModelScope.launch {
                container.videoRepository.scanMediaStoreVideos()
            }
        } else if (_permissionStatus.value == MediaPermissionStatus.GRANTED) {
            _permissionStatus.value = MediaPermissionStatus.DENIED
        }

        // Presentation discovery uses MediaStore.Files + persisted SAF folders without blocking on video permission
        container.presentationRepository.startMediaStoreObserver()
        viewModelScope.launch {
            container.presentationRepository.scanAllPresentations()
        }
    }

    fun onForegroundStop() {
        container.videoRepository.stopMediaStoreObserver()
        container.presentationRepository.stopMediaStoreObserver()
    }

    fun onMediaPermissionResult(granted: Boolean, shouldShowRationale: Boolean) {
        if (granted || container.videoRepository.hasReadVideoPermission()) {
            _permissionStatus.value = MediaPermissionStatus.GRANTED
            container.videoRepository.startMediaStoreObserver()
            viewModelScope.launch {
                container.videoRepository.scanMediaStoreVideos()
                container.presentationRepository.scanAllPresentations()
            }
        } else {
            _permissionStatus.value = if (shouldShowRationale) {
                MediaPermissionStatus.DENIED
            } else {
                MediaPermissionStatus.PERMANENTLY_DENIED
            }
        }
    }

    fun importAndPlayVideo(uri: Uri, onVideoReady: (VideoItem) -> Unit = {}) {
        viewModelScope.launch {
            _isImporting.value = true
            try {
                presentationPlayerManager.closePresentation()
                val item = container.videoRepository.importPickedVideo(uri)
                val currentList = allVideos.value
                val playlist = if (currentList.any { it.uri == item.uri }) currentList else listOf(item) + currentList
                playbackManager.openVideo(item, playlist)
                onVideoReady(item)
            } catch (e: Exception) {
                _libraryNotice.value = "Could not open video: ${e.localizedMessage ?: "Unknown error"}"
            } finally {
                _isImporting.value = false
            }
        }
    }

    fun importAndOpenPresentation(uri: Uri, onPresentationReady: (PresentationItem) -> Unit = {}) {
        viewModelScope.launch {
            _isImporting.value = true
            try {
                val item = container.presentationRepository.importPickedPresentation(uri)
                val currentList = allPresentations.value
                val playlist = if (currentList.any { it.uri == item.uri }) currentList else listOf(item) + currentList
                presentationPlayerManager.openPresentation(item, playlist)
                onPresentationReady(item)
            } catch (e: Exception) {
                _libraryNotice.value = "Could not open presentation: ${e.localizedMessage ?: "Unknown error"}"
            } finally {
                _isImporting.value = false
            }
        }
    }

    fun importFolder(treeUri: Uri) {
        viewModelScope.launch {
            _isImporting.value = true
            try {
                val videoCount = container.videoRepository.importFolderTree(treeUri)
                val presCount = container.presentationRepository.scanSafFolderForPresentations(treeUri)
                _libraryNotice.value = when {
                    videoCount > 0 && presCount > 0 ->
                        "Added folder: $videoCount video${if (videoCount == 1) "" else "s"}, $presCount presentation${if (presCount == 1) "" else "s"}"
                    videoCount > 0 ->
                        "Added folder with $videoCount video${if (videoCount == 1) "" else "s"}"
                    presCount > 0 ->
                        "Added folder with $presCount presentation${if (presCount == 1) "" else "s"}"
                    else ->
                        "No supported videos or presentations found in selected folder."
                }
            } catch (e: Exception) {
                _libraryNotice.value = "Folder access failed: ${e.localizedMessage ?: "Unknown error"}"
            } finally {
                _isImporting.value = false
            }
        }
    }

    fun refreshLibrary() {
        viewModelScope.launch {
            _isImporting.value = true
            try {
                val msVideos = container.videoRepository.refreshAllLibrary()
                val presCount = container.presentationRepository.scanAllPresentations()
                _libraryNotice.value = if (container.videoRepository.hasReadVideoPermission()) {
                    "Library refreshed • $msVideos videos, $presCount presentations synced"
                } else {
                    "Synced $presCount presentations & added folders."
                }
            } finally {
                _isImporting.value = false
            }
        }
    }

    fun excludeFolder(folderKey: String, displayName: String) {
        viewModelScope.launch {
            container.videoRepository.excludeFolder(folderKey, displayName)
            _libraryNotice.value = "Excluded \"$displayName\" from library"
        }
    }

    fun restoreExcludedFolder(folderKey: String) {
        viewModelScope.launch {
            container.videoRepository.restoreExcludedFolder(folderKey)
            container.presentationRepository.scanAllPresentations()
            _libraryNotice.value = "Folder restored to library"
        }
    }

    fun removeFolder(folderUri: String) {
        viewModelScope.launch {
            container.videoRepository.removeFolder(folderUri)
            container.presentationRepository.removePresentationsForFolder(folderUri)
        }
    }

    fun removeVideo(uri: String) {
        viewModelScope.launch {
            container.videoRepository.removeVideo(uri)
        }
    }

    fun markFolderSeen(folderKey: String) {
        viewModelScope.launch {
            container.videoRepository.markFolderSeen(folderKey)
            container.presentationRepository.markFolderPresentationsSeen(folderKey)
        }
    }

    fun playVideo(video: VideoItem, playlist: List<VideoItem> = allVideos.value) {
        presentationPlayerManager.closePresentation()
        if (video.isNew) {
            viewModelScope.launch {
                container.videoRepository.markVideoSeen(video.uri)
            }
        }
        playbackManager.openVideo(video, playlist)
    }

    fun openPresentation(
        presentation: PresentationItem,
        playlist: List<PresentationItem> = allPresentations.value
    ) {
        if (presentation.isNew) {
            viewModelScope.launch {
                container.presentationRepository.markPresentationSeen(presentation.uri)
            }
        }
        presentationPlayerManager.openPresentation(presentation, playlist)
    }

    fun toggleFavorite(uri: String) {
        viewModelScope.launch {
            container.videoRepository.toggleFavorite(uri)
            if (playbackState.value.currentVideo?.uri == uri) {
                val updated = container.videoRepository.getVideoByUri(uri)
                if (updated != null) {
                    playbackManager.stateManager.updateFavorite(updated.isFavorite)
                }
            }
        }
    }

    fun togglePresentationFavorite(uri: String) {
        viewModelScope.launch {
            container.presentationRepository.toggleFavorite(uri)
            if (presentationReaderState.value.currentPresentation?.uri == uri) {
                val updated = container.presentationRepository.getPresentationByUri(uri)
                if (updated != null) {
                    presentationPlayerManager.updateFavoriteState(updated.isFavorite)
                }
            }
        }
    }

    fun setSortOption(option: VideoSortOption) {
        viewModelScope.launch {
            val current = settings.value
            val direction = if (current.sortOption == option) {
                if (current.sortDirection == SortDirection.ASCENDING) {
                    SortDirection.DESCENDING
                } else {
                    SortDirection.ASCENDING
                }
            } else {
                when (option) {
                    VideoSortOption.NAME -> SortDirection.ASCENDING
                    VideoSortOption.DATE_ADDED,
                    VideoSortOption.DURATION,
                    VideoSortOption.SIZE -> SortDirection.DESCENDING
                }
            }
            container.settingsDataStore.setSortPreference(option, direction)
        }
    }

    fun toggleSortDirection() {
        viewModelScope.launch {
            val current = settings.value
            val next = if (current.sortDirection == SortDirection.ASCENDING) {
                SortDirection.DESCENDING
            } else {
                SortDirection.ASCENDING
            }
            container.settingsDataStore.setSortPreference(current.sortOption, next)
        }
    }

    fun setPresentationSortOption(option: VideoSortOption) {
        viewModelScope.launch {
            val current = settings.value
            val safeOption = if (option == VideoSortOption.DURATION) VideoSortOption.NAME else option
            val direction = if (current.presentationSortOption == safeOption) {
                if (current.presentationSortDirection == SortDirection.ASCENDING) {
                    SortDirection.DESCENDING
                } else {
                    SortDirection.ASCENDING
                }
            } else {
                when (safeOption) {
                    VideoSortOption.NAME -> SortDirection.ASCENDING
                    VideoSortOption.DATE_ADDED,
                    VideoSortOption.DURATION,
                    VideoSortOption.SIZE -> SortDirection.DESCENDING
                }
            }
            container.settingsDataStore.setPresentationSortPreference(safeOption, direction)
        }
    }

    fun togglePresentationSortDirection() {
        viewModelScope.launch {
            val current = settings.value
            val next = if (current.presentationSortDirection == SortDirection.ASCENDING) {
                SortDirection.DESCENDING
            } else {
                SortDirection.ASCENDING
            }
            container.settingsDataStore.setPresentationSortPreference(current.presentationSortOption, next)
        }
    }

    // Video player controls
    fun selectChapter(chapter: Chapter) = playbackManager.selectChapter(chapter)
    fun addManualChapter(title: String, timestampMs: Long) = playbackManager.addManualChapter(title, timestampMs)
    fun deleteManualChapter(chapterId: String) = playbackManager.deleteManualChapter(chapterId)
    fun togglePlayPause() = playbackManager.togglePlayPause()
    fun seekTo(positionMs: Long) = playbackManager.seekTo(positionMs)
    fun seekBy(deltaMs: Long) = playbackManager.seekBy(deltaMs)
    fun nextChapter() = playbackManager.nextChapter()
    fun previousChapter() = playbackManager.previousChapter()
    fun nextVideo() = playbackManager.nextVideo()
    fun previousVideo() = playbackManager.previousVideo()
    fun setPlaybackSpeed(speed: Float) = playbackManager.setPlaybackSpeed(speed)
    fun cycleAspectRatioMode() = playbackManager.cycleAspectRatioMode()
    fun setAspectRatioMode(mode: AspectRatioMode) = playbackManager.setAspectRatioMode(mode)
    fun setZoomScale(scale: Float) = playbackManager.setZoomScale(scale)
    fun toggleControlsLocked() = playbackManager.toggleControlsLocked()
    fun setFullscreen(fullscreen: Boolean) = playbackManager.setFullscreen(fullscreen)
    fun selectTrack(option: TrackOption) = playbackManager.selectTrack(option)
    fun disableSubtitles() = playbackManager.disableSubtitles()
    fun loadExternalSubtitle(uri: Uri) = playbackManager.loadExternalSubtitle(uri)
    fun disconnectCast() = container.castManager.disconnectSession()

    // Presentation reader controls
    fun selectSlide(index: Int) = presentationPlayerManager.selectSlide(index)
    fun nextSlide() = presentationPlayerManager.nextSlide()
    fun previousSlide() = presentationPlayerManager.previousSlide()
    fun toggleSlideshow() = presentationPlayerManager.toggleSlideshow()
    fun stopSlideshow() = presentationPlayerManager.stopSlideshow()
    fun setSlideFitMode(mode: SlideFitMode) = presentationPlayerManager.setFitMode(mode)
    fun setSlideZoomScale(scale: Float) = presentationPlayerManager.setZoomScale(scale)
    fun toggleSpeakerNotes() = presentationPlayerManager.toggleSpeakerNotes()
    fun togglePresentationControlsLocked() = presentationPlayerManager.toggleControlsLocked()
    fun setPresentationFullscreen(fullscreen: Boolean) = presentationPlayerManager.setFullscreen(fullscreen)
    fun submitPresentationPassword(password: String) = presentationPlayerManager.submitPassword(password)
    fun closePresentation() = presentationPlayerManager.closePresentation()
    suspend fun loadPresentationThumbnail(slideIndex: Int) =
        presentationPlayerManager.getOrRenderThumbnail(slideIndex)

    // Settings
    fun setShowChapterSidebar(show: Boolean) {
        viewModelScope.launch { container.settingsDataStore.setShowChapterSidebar(show) }
    }

    fun setRememberPlaybackPosition(remember: Boolean) {
        viewModelScope.launch { container.settingsDataStore.setRememberPlaybackPosition(remember) }
    }

    fun setDefaultPlaybackSpeed(speed: Float) {
        viewModelScope.launch { container.settingsDataStore.setDefaultPlaybackSpeed(speed) }
    }

    fun setAutoPlayNext(autoPlay: Boolean) {
        viewModelScope.launch { container.settingsDataStore.setAutoPlayNext(autoPlay) }
    }

    fun setDoubleTapSeekSeconds(seconds: Int) {
        viewModelScope.launch { container.settingsDataStore.setDoubleTapSeekSeconds(seconds) }
    }

    fun setGestureControlsEnabled(enabled: Boolean) {
        viewModelScope.launch { container.settingsDataStore.setGestureControlsEnabled(enabled) }
    }

    fun setCastReceiverAppId(appId: String) {
        viewModelScope.launch {
            ChapterCastOptionsProvider.persistReceiverAppId(appContext, appId)
            container.settingsDataStore.setCastReceiverAppId(appId)
        }
    }

    fun setAutoUseExternalDisplay(enabled: Boolean) {
        viewModelScope.launch { container.settingsDataStore.setAutoUseExternalDisplay(enabled) }
    }

    fun setChapterSidebarWidthRatio(ratio: Float) {
        viewModelScope.launch { container.settingsDataStore.setChapterSidebarWidthRatio(ratio) }
    }

    fun setChapterPanelHeightRatio(ratio: Float) {
        viewModelScope.launch { container.settingsDataStore.setChapterPanelHeightRatio(ratio) }
    }

    fun setShowPresentationSidebar(show: Boolean) {
        viewModelScope.launch { container.settingsDataStore.setShowPresentationSidebar(show) }
    }

    fun setPresentationSidebarWidthRatio(ratio: Float) {
        viewModelScope.launch { container.settingsDataStore.setPresentationSidebarWidthRatio(ratio) }
    }

    fun setPresentationPanelHeightRatio(ratio: Float) {
        viewModelScope.launch { container.settingsDataStore.setPresentationPanelHeightRatio(ratio) }
    }

    fun setSlideshowIntervalSeconds(seconds: Int) {
        viewModelScope.launch { container.settingsDataStore.setSlideshowIntervalSeconds(seconds) }
    }

    fun setPresentationEnginePreference(preference: PresentationEnginePreference) {
        viewModelScope.launch { container.settingsDataStore.setPresentationEnginePreference(preference) }
    }



    fun clearPlaybackHistory() {
        viewModelScope.launch {
            container.videoRepository.clearPlaybackHistory()
            container.presentationRepository.clearPresentationHistory()
            _libraryNotice.value = "Playback and presentation history cleared."
        }
    }

    fun dismissLibraryNotice() {
        _libraryNotice.value = null
    }

    class Factory(
        private val appContext: android.content.Context,
        private val container: AppContainer
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return ChapterPlayerViewModel(appContext, container) as T
        }
    }
}

internal fun buildDiscoveredFolders(
    videos: List<VideoItem>,
    safFolders: List<WatchedFolder>,
    excluded: List<ExcludedFolder>,
    presentations: List<PresentationItem> = emptyList()
): List<VideoFolder> {
    val excludedKeys = excluded.map { it.folderKey }.toSet()
    val safByUri = safFolders.associateBy { it.uri }

    fun isKeyOrAncestorExcluded(key: String): Boolean {
        return excludedKeys.any { ex -> key == ex || key.startsWith("$ex/") }
    }

    val groupedVideos = linkedMapOf<String, MutableList<VideoItem>>()
    for (video in videos) {
        val key = video.folderKey.ifBlank { video.folderUri ?: video.folderName }
        if (isKeyOrAncestorExcluded(key)) continue
        groupedVideos.getOrPut(key) { mutableListOf() }.add(video)
    }

    val groupedPresentations = linkedMapOf<String, MutableList<PresentationItem>>()
    for (pres in presentations) {
        val key = pres.folderKey.ifBlank { pres.folderUri ?: pres.folderName }
        if (isKeyOrAncestorExcluded(key)) continue
        groupedPresentations.getOrPut(key) { mutableListOf() }.add(pres)
    }

    val allKeys = (groupedVideos.keys + groupedPresentations.keys).toSet()

    return allKeys.mapNotNull { key ->
        val folderVideos = groupedVideos[key].orEmpty()
        val folderPres = groupedPresentations[key].orEmpty()
        if (folderVideos.isEmpty() && folderPres.isEmpty()) return@mapNotNull null

        val sampleVideo = folderVideos.firstOrNull()
        val samplePres = folderPres.firstOrNull()
        val isSafRoot = key in safByUri
        val sampleVolume = sampleVideo?.volumeName ?: samplePres?.volumeName.orEmpty()
        val isSdCard = sampleVolume.isNotBlank() &&
            sampleVolume != MediaStore.VOLUME_EXTERNAL_PRIMARY
        val sampleFolderName = sampleVideo?.folderName ?: samplePres?.folderName.orEmpty()
        val sampleRelPath = sampleVideo?.relativePath ?: samplePres?.relativePath.orEmpty()
        val sampleFolderUri = sampleVideo?.folderUri ?: samplePres?.folderUri

        val displayName = when {
            isSafRoot -> safByUri[key]?.displayName?.ifBlank { null }
            else -> null
        } ?: sampleFolderName.ifBlank {
            sampleRelPath.substringAfterLast('/').ifBlank { "Internal Storage" }
        }

        val cleanRelPath = sampleRelPath.trim().trim('/')
        val pathLabel = when {
            isSdCard && cleanRelPath.isNotBlank() && cleanRelPath != displayName -> "SD Card • $cleanRelPath"
            isSdCard -> "SD Card"
            sampleFolderUri != null && cleanRelPath.isNotBlank() && cleanRelPath != displayName -> cleanRelPath
            sampleFolderUri != null -> "Added Folder"
            cleanRelPath.isNotBlank() -> cleanRelPath
            else -> displayName
        }

        val totalSize = folderVideos.sumOf { it.sizeBytes.coerceAtLeast(0L) } +
            folderPres.sumOf { it.sizeBytes.coerceAtLeast(0L) }

        VideoFolder(
            folderKey = key,
            displayName = displayName,
            pathLabel = pathLabel,
            videoCount = folderVideos.size,
            presentationCount = folderPres.size,
            totalSizeBytes = totalSize,
            isSafFolder = isSafRoot,
            isSdCard = isSdCard,
            parentFolderKey = null,
            depth = 0,
            subfolderCount = 0,
            directVideoCount = folderVideos.size,
            newVideoCount = folderVideos.count { it.isNew },
            newPresentationCount = folderPres.count { it.isNew },
            thumbnailUri = null,
            thumbnailMediaStoreId = null
        )
    }.sortedWith(
        compareBy<VideoFolder> { it.displayName.lowercase() }
            .thenBy { it.pathLabel.lowercase() }
            .thenBy { it.folderKey }
    )
}
