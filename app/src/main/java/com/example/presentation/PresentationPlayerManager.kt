package com.example.presentation

import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import com.example.cast.CastManager
import com.example.data.local.SettingsDataStore
import com.example.data.repository.PresentationRepository
import com.example.display.ExternalDisplayManager
import com.example.model.PresentationItem
import com.example.model.PresentationReaderState
import com.example.model.SlideFitMode
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * Coordinates PowerPoint/ODP [PresentationSession] lifecycle, lazy single-slide and thumbnail
 * rendering off the main thread, reading progress restoration, configurable manual-first slideshow
 * timer, Google Cast TV slide projection, and wired HDMI/DisplayPort external slide projection.
 *
 * Strictly decoupled from the video playback pipeline (`PlaybackManager` / ExoPlayer).
 */
class PresentationPlayerManager(
    private val context: Context,
    private val presentationRepository: PresentationRepository,
    private val renderer: CompositePresentationRenderer,
    private val cacheManager: PresentationCacheManager,
    private val settingsDataStore: SettingsDataStore,
    val castManager: CastManager,
    val externalDisplayManager: ExternalDisplayManager
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private val _readerState = MutableStateFlow(PresentationReaderState())
    val readerState: StateFlow<PresentationReaderState> = _readerState.asStateFlow()

    private val _activeSlideBitmap = MutableStateFlow<Bitmap?>(null)
    val activeSlideBitmap: StateFlow<Bitmap?> = _activeSlideBitmap.asStateFlow()

    private var activeSession: PresentationSession? = null
    private var openJob: Job? = null
    private var slideRenderJob: Job? = null
    private var slideshowJob: Job? = null
    private var currentSettings = com.example.model.PlayerSettings()
    private var activeDeckSignature: String = ""

    var onPauseVideoPlaybackIfActive: (() -> Unit)? = null

    init {
        scope.launch {
            settingsDataStore.settingsFlow.collectLatest { settings ->
                currentSettings = settings
                _readerState.update {
                    it.copy(slideshowIntervalSeconds = settings.slideshowIntervalSeconds)
                }
            }
        }
        scope.launch {
            castManager.castState.collectLatest { castState ->
                _readerState.update { it.copy(castState = castState) }
                val bmp = _activeSlideBitmap.value
                val state = _readerState.value
                if (state.currentPresentation != null && bmp != null &&
                    castState is com.example.model.CastConnectionState.Connected
                ) {
                    pushSlideToCast(state.currentPresentation, state.currentSlideIndex, state.totalSlides, bmp)
                }
            }
        }
        scope.launch {
            externalDisplayManager.displayState.collectLatest { extState ->
                _readerState.update { it.copy(externalDisplayState = extState) }
                val bmp = _activeSlideBitmap.value
                if (extState.isConnected && _readerState.value.currentPresentation != null && bmp != null) {
                    externalDisplayManager.showPresentationSlide(bmp)
                }
            }
        }
    }

    fun openPresentation(
        item: PresentationItem,
        playlist: List<PresentationItem> = emptyList(),
        password: String? = null
    ) {
        onPauseVideoPlaybackIfActive?.invoke()
        stopSlideshow()
        openJob?.cancel()
        slideRenderJob?.cancel()

        val initialPlaylist = if (playlist.any { it.uri == item.uri }) {
            playlist
        } else {
            listOf(item) + playlist
        }

        _activeSlideBitmap.value = null
        externalDisplayManager.clearPresentationSlide()

        _readerState.update {
            it.copy(
                currentPresentation = item,
                playlist = initialPlaylist,
                documentInfo = null,
                slides = emptyList(),
                currentSlideIndex = item.lastViewedSlideIndex.coerceAtLeast(0),
                isLoadingDocument = true,
                isRenderingSlide = false,
                errorMessage = null,
                requiresPassword = false,
                isPasswordError = false,
                isSlideshowPlaying = false,
                slideshowIntervalSeconds = currentSettings.slideshowIntervalSeconds,
                fitMode = SlideFitMode.FIT,
                zoomScale = 1.0f
            )
        }

        openJob = scope.launch {
            closeActiveSessionInternal()
            val latestSettings = runCatching { settingsDataStore.settingsFlow.first() }.getOrDefault(currentSettings)
            currentSettings = latestSettings
            val parsedUri = Uri.parse(item.uri)

            when (
                val result = renderer.open(
                    context = context,
                    uri = parsedUri,
                    fileNameHint = item.fileName,
                    password = password,
                    preference = latestSettings.presentationEnginePreference
                )
            ) {
                is PresentationOpenResult.Success -> {
                    val session = result.session
                    activeSession = session
                    val docInfo = session.documentInfo
                    if (docInfo.slideCount <= 0) {
                        session.close()
                        activeSession = null
                        _readerState.update {
                            it.copy(
                                isLoadingDocument = false,
                                errorMessage = "This presentation contains 0 slides."
                            )
                        }
                        return@launch
                    }

                    activeDeckSignature = PresentationCacheManager.buildSignature(
                        item.sizeBytes,
                        item.lastModifiedMs
                    )
                    val restoredIndex = item.lastViewedSlideIndex.coerceIn(0, docInfo.slideCount - 1)

                    _readerState.update {
                        it.copy(
                            documentInfo = docInfo,
                            slides = docInfo.slides,
                            currentSlideIndex = restoredIndex,
                            isLoadingDocument = false,
                            errorMessage = null,
                            requiresPassword = false,
                            isPasswordError = false,
                            slideshowIntervalSeconds = latestSettings.slideshowIntervalSeconds
                        )
                    }

                    presentationRepository.markPresentationSeen(item.uri)
                    presentationRepository.updateReadingProgress(
                        uri = item.uri,
                        slideIndex = restoredIndex,
                        slideCount = docInfo.slideCount
                    )
                    renderAndBroadcastSlide(restoredIndex)

                    // Ensure Slide 0 thumbnail is cached for library card if missing
                    val cachedThumb0 = cacheManager.getCachedThumbnailFile(item.uri, activeDeckSignature, 0)
                    if (cachedThumb0 == null) {
                        val thumb0 = runCatching { session.renderThumbnail(0) }.getOrNull()
                        val saved = thumb0?.let {
                            cacheManager.saveThumbnail(item.uri, activeDeckSignature, 0, it)
                        }
                        presentationRepository.updateProbedAfterOpen(
                            uri = item.uri,
                            slideCount = docInfo.slideCount,
                            thumbnailPath = saved?.absolutePath ?: item.thumbnailPath,
                            signature = activeDeckSignature,
                            isPasswordProtected = !password.isNullOrEmpty(),
                            warning = buildWarningString(docInfo)
                        )
                    }
                }

                is PresentationOpenResult.PasswordRequired -> {
                    _readerState.update {
                        it.copy(
                            isLoadingDocument = false,
                            requiresPassword = true,
                            isPasswordError = !password.isNullOrEmpty() || result.wrongPassword,
                            errorMessage = result.message
                        )
                    }
                }

                is PresentationOpenResult.Error -> {
                    _readerState.update {
                        it.copy(
                            isLoadingDocument = false,
                            requiresPassword = false,
                            errorMessage = result.message
                        )
                    }
                }
            }
        }
    }

    fun submitPassword(password: String) {
        val current = _readerState.value.currentPresentation ?: return
        openPresentation(current, _readerState.value.playlist, password = password)
    }

    fun selectSlide(index: Int) {
        val state = _readerState.value
        val count = state.totalSlides
        if (count <= 0) return
        val target = index.coerceIn(0, count - 1)
        if (target == state.currentSlideIndex && _activeSlideBitmap.value != null) return

        _readerState.update { it.copy(currentSlideIndex = target) }
        val item = state.currentPresentation
        if (item != null) {
            scope.launch {
                presentationRepository.updateReadingProgress(item.uri, target, count)
            }
        }
        renderAndBroadcastSlide(target)
    }

    fun nextSlide() {
        val state = _readerState.value
        if (state.totalSlides <= 0) return
        if (state.currentSlideIndex < state.totalSlides - 1) {
            selectSlide(state.currentSlideIndex + 1)
        } else {
            stopSlideshow()
        }
    }

    fun previousSlide() {
        val state = _readerState.value
        if (state.totalSlides <= 0) return
        if (state.currentSlideIndex > 0) {
            selectSlide(state.currentSlideIndex - 1)
        }
    }

    fun toggleSlideshow() {
        if (_readerState.value.isSlideshowPlaying) {
            stopSlideshow()
        } else {
            startSlideshow()
        }
    }

    fun startSlideshow() {
        val state = _readerState.value
        if (state.totalSlides <= 1) return
        slideshowJob?.cancel()
        val intervalSec = currentSettings.slideshowIntervalSeconds.coerceIn(2, 60)
        _readerState.update {
            it.copy(
                isSlideshowPlaying = true,
                slideshowIntervalSeconds = intervalSec
            )
        }
        slideshowJob = scope.launch {
            while (isActive && _readerState.value.isSlideshowPlaying) {
                delay(intervalSec * 1000L)
                val latest = _readerState.value
                if (!latest.isSlideshowPlaying) break
                if (latest.currentSlideIndex < latest.totalSlides - 1) {
                    selectSlide(latest.currentSlideIndex + 1)
                } else {
                    stopSlideshow()
                    break
                }
            }
        }
    }

    fun stopSlideshow() {
        slideshowJob?.cancel()
        slideshowJob = null
        if (_readerState.value.isSlideshowPlaying) {
            _readerState.update { it.copy(isSlideshowPlaying = false) }
        }
    }

    fun setFitMode(mode: SlideFitMode) {
        _readerState.update {
            it.copy(
                fitMode = mode,
                zoomScale = if (mode == SlideFitMode.ZOOM) it.zoomScale.coerceAtLeast(1.25f) else 1.0f
            )
        }
    }

    fun setZoomScale(scale: Float) {
        val clamped = scale.coerceIn(1.0f, 3.0f)
        _readerState.update {
            it.copy(
                zoomScale = clamped,
                fitMode = if (clamped > 1.02f) SlideFitMode.ZOOM else SlideFitMode.FIT
            )
        }
    }

    fun toggleSpeakerNotes() {
        _readerState.update { it.copy(showSpeakerNotes = !it.showSpeakerNotes) }
    }

    fun toggleControlsLocked() {
        _readerState.update { it.copy(isControlsLocked = !it.isControlsLocked) }
    }

    fun setFullscreen(fullscreen: Boolean) {
        _readerState.update { it.copy(isFullscreen = fullscreen) }
    }

    fun updateFavoriteState(isFavorite: Boolean) {
        _readerState.update { state ->
            state.copy(
                currentPresentation = state.currentPresentation?.copy(isFavorite = isFavorite)
            )
        }
    }

    suspend fun getOrRenderThumbnail(slideIndex: Int): Bitmap? {
        val item = _readerState.value.currentPresentation ?: return null
        val sig = activeDeckSignature.ifBlank {
            PresentationCacheManager.buildSignature(item.sizeBytes, item.lastModifiedMs)
        }
        cacheManager.loadCachedThumbnailBitmap(item.uri, sig, slideIndex)?.let { return it }

        val session = activeSession ?: return null
        val rendered = runCatching {
            session.renderThumbnail(slideIndex, maxWidthPx = 320, maxHeightPx = 196)
        }.getOrNull() ?: return null

        cacheManager.saveThumbnail(item.uri, sig, slideIndex, rendered)
        return rendered
    }

    fun closePresentation() {
        stopSlideshow()
        openJob?.cancel()
        slideRenderJob?.cancel()
        _activeSlideBitmap.value = null
        externalDisplayManager.clearPresentationSlide()
        castManager.stopPresentationCast()
        scope.launch {
            closeActiveSessionInternal()
        }
        _readerState.update {
            PresentationReaderState(
                castState = it.castState,
                externalDisplayState = it.externalDisplayState,
                slideshowIntervalSeconds = currentSettings.slideshowIntervalSeconds
            )
        }
    }

    private fun renderAndBroadcastSlide(slideIndex: Int) {
        val session = activeSession ?: return
        val item = _readerState.value.currentPresentation ?: return
        val sig = activeDeckSignature
        val memKey = cacheManager.buildMemoryKey(item.uri, sig, slideIndex, isThumbnail = false)

        cacheManager.getMemoryBitmap(memKey)?.let { cached ->
            _activeSlideBitmap.value = cached
            _readerState.update {
                it.copy(isRenderingSlide = false, activeSlideRenderVersion = it.activeSlideRenderVersion + 1)
            }
            broadcastSlideToExternalOutputs(item, slideIndex, session.documentInfo.slideCount, cached)
            return
        }

        slideRenderJob?.cancel()
        _readerState.update { it.copy(isRenderingSlide = true) }

        slideRenderJob = scope.launch {
            val bitmap = runCatching {
                session.renderSlide(
                    slideIndex = slideIndex,
                    maxWidthPx = 1920,
                    maxHeightPx = 1080
                )
            }.getOrNull()

            if (bitmap != null) {
                cacheManager.putMemoryBitmap(memKey, bitmap)
                _activeSlideBitmap.value = bitmap
                _readerState.update {
                    it.copy(
                        isRenderingSlide = false,
                        activeSlideRenderVersion = it.activeSlideRenderVersion + 1
                    )
                }
                broadcastSlideToExternalOutputs(item, slideIndex, session.documentInfo.slideCount, bitmap)
            } else {
                _readerState.update {
                    it.copy(
                        isRenderingSlide = false,
                        errorMessage = "Unable to render slide ${slideIndex + 1}."
                    )
                }
            }
        }
    }

    private fun broadcastSlideToExternalOutputs(
        item: PresentationItem,
        slideIndex: Int,
        slideCount: Int,
        bitmap: Bitmap
    ) {
        if (externalDisplayManager.displayState.value.isConnected) {
            externalDisplayManager.showPresentationSlide(bitmap)
        }
        if (castManager.castState.value is com.example.model.CastConnectionState.Connected) {
            scope.launch {
                pushSlideToCast(item, slideIndex, slideCount, bitmap)
            }
        }
    }

    private suspend fun pushSlideToCast(
        item: PresentationItem,
        slideIndex: Int,
        slideCount: Int,
        bitmap: Bitmap
    ) {
        val castFile = cacheManager.exportCastSlideImage(item.uri, slideIndex, bitmap) ?: return
        castManager.castPresentationSlide(
            deckTitle = item.title,
            slideIndex = slideIndex,
            slideCount = slideCount,
            imageFile = castFile
        )
    }

    private fun closeActiveSessionInternal() {
        runCatching { activeSession?.close() }
        activeSession = null
    }

    private fun buildWarningString(docInfo: com.example.model.PresentationDocumentInfo): String? {
        return buildString {
            if (docInfo.unsupportedNotes.isNotEmpty()) {
                append(docInfo.unsupportedNotes.first())
            }
        }.ifBlank { null }
    }
}
