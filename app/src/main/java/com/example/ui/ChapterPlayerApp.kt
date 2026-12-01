package com.example.ui

import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.platform.LocalContext
import androidx.core.app.ActivityCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import com.example.data.media.MediaStoreVideoScanner
import com.example.ui.screens.PresentationReaderScreen
import com.example.ui.screens.SettingsScreen
import com.example.ui.screens.VideoLibraryScreen
import com.example.ui.screens.VideoPlayerScreen

object Routes {
    const val LIBRARY = "library"
    const val PLAYER = "player"
    const val PRESENTATION = "presentation"
    const val SETTINGS = "settings"
}

@Composable
fun ChapterPlayerApp(
    viewModel: ChapterPlayerViewModel,
    openPlayerImmediately: Boolean,
    openPresentationImmediately: Boolean = false,
    onEnterPip: () -> Unit
) {
    val navController = rememberNavController()
    val context = LocalContext.current

    val allVideos by viewModel.allVideos.collectAsStateWithLifecycle()
    val recentVideos by viewModel.recentVideos.collectAsStateWithLifecycle()
    val favoriteVideos by viewModel.favoriteVideos.collectAsStateWithLifecycle()
    val allPresentations by viewModel.allPresentations.collectAsStateWithLifecycle()
    val recentPresentations by viewModel.recentPresentations.collectAsStateWithLifecycle()
    val favoritePresentations by viewModel.favoritePresentations.collectAsStateWithLifecycle()
    val discoveredFolders by viewModel.discoveredFolders.collectAsStateWithLifecycle()
    val excludedFolders by viewModel.excludedFolders.collectAsStateWithLifecycle()
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val playbackState by viewModel.playbackState.collectAsStateWithLifecycle()
    val player by viewModel.playerFlow.collectAsStateWithLifecycle()
    val subtitleCues by viewModel.subtitleCues.collectAsStateWithLifecycle()
    val presentationReaderState by viewModel.presentationReaderState.collectAsStateWithLifecycle()
    val activeSlideBitmap by viewModel.activeSlideBitmap.collectAsStateWithLifecycle()
    val castPresentationError by viewModel.castPresentationError.collectAsStateWithLifecycle()
    val isImporting by viewModel.isImporting.collectAsStateWithLifecycle()
    val isScanning by viewModel.isScanning.collectAsStateWithLifecycle()
    val permissionStatus by viewModel.permissionStatus.collectAsStateWithLifecycle()
    val libraryNotice by viewModel.libraryNotice.collectAsStateWithLifecycle()
    val isCastSdkAvailable by viewModel.isCastSdkAvailable.collectAsStateWithLifecycle()

    val mediaPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        val activity = context as? Activity
        val showRationale = activity != null && ActivityCompat.shouldShowRequestPermissionRationale(
            activity,
            MediaStoreVideoScanner.requiredMediaPermission()
        )
        viewModel.onMediaPermissionResult(granted = granted, shouldShowRationale = showRationale)
    }

    LaunchedEffect(Unit) {
        if (viewModel.shouldAutoRequestMediaPermission()) {
            mediaPermissionLauncher.launch(MediaStoreVideoScanner.requiredMediaPermission())
        }
    }

    val startDestination = when {
        openPresentationImmediately -> Routes.PRESENTATION
        openPlayerImmediately -> Routes.PLAYER
        else -> Routes.LIBRARY
    }

    NavHost(
        navController = navController,
        startDestination = startDestination
    ) {
        composable(Routes.LIBRARY) {
            VideoLibraryScreen(
                allVideos = allVideos,
                recentVideos = recentVideos,
                favoriteVideos = favoriteVideos,
                allPresentations = allPresentations,
                recentPresentations = recentPresentations,
                favoritePresentations = favoritePresentations,
                discoveredFolders = discoveredFolders,
                excludedFolders = excludedFolders,
                sortOption = settings.sortOption,
                sortDirection = settings.sortDirection,
                presentationSortOption = settings.presentationSortOption,
                presentationSortDirection = settings.presentationSortDirection,
                isScanning = isScanning || isImporting,
                permissionStatus = permissionStatus,
                libraryNotice = libraryNotice,
                isCastSdkAvailable = isCastSdkAvailable,
                isCasting = playbackState.isCasting || presentationReaderState.isCasting,
                onDismissNotice = viewModel::dismissLibraryNotice,
                onRequestMediaPermission = {
                    mediaPermissionLauncher.launch(MediaStoreVideoScanner.requiredMediaPermission())
                },
                onOpenAppSettings = {
                    val intent = Intent(
                        Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                        Uri.fromParts("package", context.packageName, null)
                    ).apply {
                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    }
                    runCatching { context.startActivity(intent) }
                },
                onPickVideoUri = { uri ->
                    viewModel.importAndPlayVideo(uri) {
                        navController.navigate(Routes.PLAYER) {
                            launchSingleTop = true
                        }
                    }
                },
                onPickPresentationUri = { uri ->
                    viewModel.importAndOpenPresentation(uri) {
                        navController.navigate(Routes.PRESENTATION) {
                            launchSingleTop = true
                        }
                    }
                },
                onPickFolderUri = viewModel::importFolder,
                onRefreshLibrary = viewModel::refreshLibrary,
                onExcludeFolder = viewModel::excludeFolder,
                onRestoreExcludedFolder = viewModel::restoreExcludedFolder,
                onRemoveSafFolder = viewModel::removeFolder,
                onSelectSortOption = viewModel::setSortOption,
                onToggleSortDirection = viewModel::toggleSortDirection,
                onSelectPresentationSortOption = viewModel::setPresentationSortOption,
                onTogglePresentationSortDirection = viewModel::togglePresentationSortDirection,
                onPlayVideo = { video, playlist ->
                    viewModel.playVideo(video, playlist)
                    navController.navigate(Routes.PLAYER) {
                        launchSingleTop = true
                    }
                },
                onOpenPresentation = { pres, playlist ->
                    viewModel.openPresentation(pres, playlist)
                    navController.navigate(Routes.PRESENTATION) {
                        launchSingleTop = true
                    }
                },
                onToggleFavorite = viewModel::toggleFavorite,
                onTogglePresentationFavorite = viewModel::togglePresentationFavorite,
                onOpenSettings = {
                    navController.navigate(Routes.SETTINGS) {
                        launchSingleTop = true
                    }
                },
                onMarkFolderSeen = viewModel::markFolderSeen
            )
        }

        composable(Routes.PLAYER) {
            VideoPlayerScreen(
                player = player,
                state = playbackState,
                subtitleCues = subtitleCues,
                settings = settings,
                isCastSdkAvailable = isCastSdkAvailable,
                onBack = {
                    if (!navController.popBackStack()) {
                        navController.navigate(Routes.LIBRARY) {
                            popUpTo(Routes.PLAYER) { inclusive = true }
                        }
                    }
                },
                onEnterPip = onEnterPip,
                onTogglePlayPause = viewModel::togglePlayPause,
                onSeekTo = viewModel::seekTo,
                onSeekBy = viewModel::seekBy,
                onSelectChapter = viewModel::selectChapter,
                onAddManualChapter = viewModel::addManualChapter,
                onDeleteManualChapter = viewModel::deleteManualChapter,
                onPreviousVideo = viewModel::previousVideo,
                onNextVideo = viewModel::nextVideo,
                onPreviousChapter = viewModel::previousChapter,
                onNextChapter = viewModel::nextChapter,
                onSelectSpeed = viewModel::setPlaybackSpeed,
                onSelectAspect = viewModel::setAspectRatioMode,
                onZoomChange = viewModel::setZoomScale,
                onSelectTrack = viewModel::selectTrack,
                onDisableSubtitles = viewModel::disableSubtitles,
                onLoadExternalSubtitle = viewModel::loadExternalSubtitle,
                onToggleFavorite = {
                    playbackState.currentVideo?.uri?.let { viewModel.toggleFavorite(it) }
                },
                onToggleLock = viewModel::toggleControlsLocked,
                onToggleFullscreen = viewModel::setFullscreen,
                onToggleSidebarPreference = viewModel::setShowChapterSidebar,
                onDisconnectCast = viewModel::disconnectCast,
                onUpdateSidebarWidthRatio = viewModel::setChapterSidebarWidthRatio,
                onUpdatePanelHeightRatio = viewModel::setChapterPanelHeightRatio
            )
        }

        composable(Routes.PRESENTATION) {
            PresentationReaderScreen(
                state = presentationReaderState,
                activeSlideBitmap = activeSlideBitmap,
                settings = settings,
                isCastSdkAvailable = isCastSdkAvailable,
                castErrorMessage = castPresentationError,
                loadThumbnail = viewModel::loadPresentationThumbnail,
                onBack = {
                    viewModel.closePresentation()
                    if (!navController.popBackStack()) {
                        navController.navigate(Routes.LIBRARY) {
                            popUpTo(Routes.PRESENTATION) { inclusive = true }
                        }
                    }
                },
                onSelectSlide = viewModel::selectSlide,
                onPreviousSlide = viewModel::previousSlide,
                onNextSlide = viewModel::nextSlide,
                onToggleSlideshow = viewModel::toggleSlideshow,
                onToggleSpeakerNotes = viewModel::toggleSpeakerNotes,
                onToggleFavorite = {
                    presentationReaderState.currentPresentation?.uri?.let {
                        viewModel.togglePresentationFavorite(it)
                    }
                },
                onToggleLock = viewModel::togglePresentationControlsLocked,
                onToggleFullscreen = viewModel::setPresentationFullscreen,
                onToggleSidebarPreference = viewModel::setShowPresentationSidebar,
                onSelectFitMode = viewModel::setSlideFitMode,
                onZoomChange = viewModel::setSlideZoomScale,
                onSubmitPassword = viewModel::submitPresentationPassword,
                onDisconnectCast = viewModel::disconnectCast,
                onUpdateSidebarWidthRatio = viewModel::setPresentationSidebarWidthRatio,
                onUpdatePanelHeightRatio = viewModel::setPresentationPanelHeightRatio
            )
        }

        composable(Routes.SETTINGS) {
            SettingsScreen(
                settings = settings,
                excludedFolders = excludedFolders,
                onBack = { navController.popBackStack() },
                onToggleShowSidebar = viewModel::setShowChapterSidebar,
                onToggleRememberPosition = viewModel::setRememberPlaybackPosition,
                onToggleAutoPlayNext = viewModel::setAutoPlayNext,
                onToggleGestureControls = viewModel::setGestureControlsEnabled,
                onToggleAutoExternalDisplay = viewModel::setAutoUseExternalDisplay,
                onSelectDoubleTapSeconds = viewModel::setDoubleTapSeekSeconds,
                onSelectDefaultSpeed = viewModel::setDefaultPlaybackSpeed,
                onSaveCastReceiverId = viewModel::setCastReceiverAppId,
                onRestoreExcludedFolder = viewModel::restoreExcludedFolder,
                onClearHistory = viewModel::clearPlaybackHistory,
                onToggleShowPresentationSidebar = viewModel::setShowPresentationSidebar,
                onSelectSlideshowIntervalSeconds = viewModel::setSlideshowIntervalSeconds,
                onSelectPresentationEngine = viewModel::setPresentationEnginePreference
            )
        }
    }
}
