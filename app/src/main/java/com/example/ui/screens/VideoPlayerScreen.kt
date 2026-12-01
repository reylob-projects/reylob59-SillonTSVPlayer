package com.example.ui.screens

import android.app.Activity
import android.content.Context
import android.content.pm.ActivityInfo
import android.content.res.Configuration
import android.media.AudioManager
import android.net.Uri
import android.view.WindowManager
import kotlin.jvm.JvmOverloads
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.OptIn
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ListAlt
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.Brightness6
import androidx.compose.material.icons.rounded.ConnectedTv
import androidx.compose.material.icons.rounded.FastForward
import androidx.compose.material.icons.rounded.FastRewind
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.media3.common.Player
import androidx.media3.common.text.Cue
import androidx.media3.common.util.UnstableApi
import androidx.media3.ui.compose.ContentFrame
import com.example.model.AspectRatioMode
import com.example.model.CastConnectionState
import com.example.model.Chapter
import com.example.model.PlaybackState
import com.example.model.PlayerSettings
import com.example.model.TimeFormatter
import com.example.model.TrackOption
import com.example.ui.components.ChapterSidebar
import com.example.ui.components.PlaybackSpeedAndAspectSheet
import com.example.ui.components.PlayerControlsOverlay
import com.example.ui.components.SubtitleCueOverlay
import com.example.ui.components.TrackSelectionSheet
import com.example.ui.components.VideoInfoDialog
import com.example.ui.theme.CinemaAmber
import com.example.ui.theme.CyanContainer
import com.example.ui.theme.ElectricCyan
import kotlinx.coroutines.delay
import kotlin.math.abs
import kotlin.math.roundToInt

private enum class GestureHudType { BRIGHTNESS, VOLUME, SEEK, DOUBLE_TAP }

private enum class PlayerOrientationMode {
    AUTO,
    LOCKED_LANDSCAPE,
    LOCKED_PORTRAIT
}

@OptIn(UnstableApi::class)
@Composable
@JvmOverloads
fun VideoPlayerScreen(
    player: Player?,
    state: PlaybackState,
    subtitleCues: List<Cue>,
    settings: PlayerSettings,
    isCastSdkAvailable: Boolean,
    onBack: () -> Unit,
    onEnterPip: () -> Unit,
    onTogglePlayPause: () -> Unit,
    onSeekTo: (Long) -> Unit,
    onSeekBy: (Long) -> Unit,
    onSelectChapter: (Chapter) -> Unit,
    onAddManualChapter: (String, Long) -> Unit,
    onDeleteManualChapter: (String) -> Unit,
    onPreviousVideo: () -> Unit,
    onNextVideo: () -> Unit,
    onPreviousChapter: () -> Unit,
    onNextChapter: () -> Unit,
    onSelectSpeed: (Float) -> Unit,
    onSelectAspect: (AspectRatioMode) -> Unit,
    onZoomChange: (Float) -> Unit,
    onSelectTrack: (TrackOption) -> Unit,
    onDisableSubtitles: () -> Unit,
    onLoadExternalSubtitle: (Uri) -> Unit,
    onToggleFavorite: () -> Unit,
    onToggleLock: () -> Unit,
    onToggleFullscreen: (Boolean) -> Unit,
    onToggleSidebarPreference: (Boolean) -> Unit,
    onDisconnectCast: () -> Unit,
    onUpdateSidebarWidthRatio: (Float) -> Unit = {},
    onUpdatePanelHeightRatio: (Float) -> Unit = {}
) {
    val context = LocalContext.current
    val view = LocalView.current

    var controlsVisible by rememberSaveable { mutableStateOf(true) }
    var showSpeedSheet by remember { mutableStateOf(false) }
    var showAspectSheet by remember { mutableStateOf(false) }
    var showAudioSheet by remember { mutableStateOf(false) }
    var showSubtitleSheet by remember { mutableStateOf(false) }
    var showVideoInfo by remember { mutableStateOf(false) }
    var showCastInfoDialog by remember { mutableStateOf(false) }
    var orientationMode by rememberSaveable { mutableStateOf(PlayerOrientationMode.AUTO) }

    var landscapeSidebarWidthRatio by remember(settings.chapterSidebarWidthRatio) {
        mutableFloatStateOf(settings.chapterSidebarWidthRatio.coerceIn(0.20f, 0.65f))
    }
    var portraitPanelHeightRatio by remember(settings.chapterPanelHeightRatio) {
        mutableFloatStateOf(settings.chapterPanelHeightRatio.coerceIn(0.25f, 0.65f))
    }

    val externalSubtitlePicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            onLoadExternalSubtitle(uri)
        }
    }

    val castDeviceName = when (val cs = state.castState) {
        is CastConnectionState.Connected -> cs.deviceName
        is CastConnectionState.Connecting -> cs.deviceName
        else -> null
    }

    BackHandler {
        if (state.isFullscreen) {
            orientationMode = PlayerOrientationMode.AUTO
            onToggleFullscreen(false)
        } else {
            onBack()
        }
    }

    val configuration = LocalConfiguration.current
    val showSidebar = settings.showChapterSidebar && !state.isFullscreen && !state.isInPictureInPicture

    val effectiveRequestedOrientation = when {
        state.isInPictureInPicture -> ActivityInfo.SCREEN_ORIENTATION_FULL_USER
        state.isFullscreen || orientationMode == PlayerOrientationMode.LOCKED_LANDSCAPE ->
            ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
        orientationMode == PlayerOrientationMode.LOCKED_PORTRAIT ->
            ActivityInfo.SCREEN_ORIENTATION_SENSOR_PORTRAIT
        else -> ActivityInfo.SCREEN_ORIENTATION_FULL_USER
    }

    LaunchedEffect(effectiveRequestedOrientation) {
        val activity = context as? Activity ?: return@LaunchedEffect
        if (activity.requestedOrientation != effectiveRequestedOrientation) {
            activity.requestedOrientation = effectiveRequestedOrientation
        }
    }

    // Restore system bars and orientation policy only when leaving the player screen
    DisposableEffect(Unit) {
        onDispose {
            val activity = context as? Activity
            val window = activity?.window
            val controller = window?.let { WindowCompat.getInsetsController(it, view) }
            controller?.show(WindowInsetsCompat.Type.systemBars())
            if (activity != null && activity.requestedOrientation != ActivityInfo.SCREEN_ORIENTATION_FULL_USER) {
                activity.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_FULL_USER
            }
        }
    }

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
            .testTag("video_player_root")
    ) {
        val density = LocalDensity.current
        val isLandscapeOrientation =
            maxWidth > maxHeight || configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
        val isLandscapeOrWide = isLandscapeOrientation || maxWidth >= 640.dp
        val isImmersiveMode = (isLandscapeOrientation || state.isFullscreen) && !state.isInPictureInPicture

        LaunchedEffect(isImmersiveMode) {
            val window = (context as? Activity)?.window ?: return@LaunchedEffect
            val controller = WindowCompat.getInsetsController(window, view)
            controller.systemBarsBehavior =
                WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            if (isImmersiveMode) {
                controller.hide(WindowInsetsCompat.Type.systemBars())
            } else {
                controller.show(WindowInsetsCompat.Type.systemBars())
            }
        }

        val insetsModifier = if (isImmersiveMode || state.isInPictureInPicture) {
            Modifier
        } else {
            Modifier.statusBarsPadding().navigationBarsPadding()
        }

        val dividerThickness = 28.dp
        val dividerThicknessPx = with(density) { dividerThickness.toPx() }

        if (isLandscapeOrWide) {
            // PHONE LANDSCAPE / TABLET: Immersive full-bleed video on left, permanent scrollable ChapterSidebar on right with draggable divider
            var landscapeContainerWidthPx by remember {
                mutableFloatStateOf(with(density) { maxWidth.toPx() })
            }
            var isDraggingSidebar by remember { mutableStateOf(false) }
            var landscapeDividerCoords by remember { mutableStateOf<LayoutCoordinates?>(null) }

            val availableLandscapePx = (landscapeContainerWidthPx - dividerThicknessPx).coerceAtLeast(100f)
            val currentAvailableLandscapePx by rememberUpdatedState(availableLandscapePx)
            val currentLandscapeRatio by rememberUpdatedState(landscapeSidebarWidthRatio)
            val currentOnUpdateSidebarWidth by rememberUpdatedState(onUpdateSidebarWidthRatio)

            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .then(insetsModifier)
                    .onSizeChanged { landscapeContainerWidthPx = it.width.toFloat() }
                    .testTag("landscape_player_row")
            ) {
                val sidebarWeight = if (showSidebar) landscapeSidebarWidthRatio.coerceIn(0.20f, 0.65f) else 0f
                val videoWeight = if (showSidebar) (1f - sidebarWeight).coerceIn(0.35f, 0.80f) else 1f

                VideoViewportContainer(
                    player = player,
                    state = state,
                    subtitleCues = subtitleCues,
                    settings = settings,
                    controlsVisible = controlsVisible,
                    isCastSdkAvailable = isCastSdkAvailable,
                    showSidebar = showSidebar,
                    onToggleControls = {
                        controlsVisible = !controlsVisible
                    },
                    onSeekTo = onSeekTo,
                    onSeekBy = onSeekBy,
                    onBack = {
                        if (state.isFullscreen) onToggleFullscreen(false) else onBack()
                    },
                    onToggleFavorite = onToggleFavorite,
                    onCastUnavailableClick = { showCastInfoDialog = true },
                    onEnterPip = onEnterPip,
                    onShowVideoInfo = { showVideoInfo = true },
                    onShowSidebar = { onToggleSidebarPreference(true) },
                    onToggleLock = onToggleLock,
                    onTogglePlayPause = onTogglePlayPause,
                    onPreviousVideo = onPreviousVideo,
                    onNextVideo = onNextVideo,
                    onPreviousChapter = onPreviousChapter,
                    onNextChapter = onNextChapter,
                    onOpenSpeedSheet = { showSpeedSheet = true },
                    onOpenAudioSheet = { showAudioSheet = true },
                    onOpenSubtitleSheet = { showSubtitleSheet = true },
                    onOpenAspectSheet = { showAspectSheet = true },
                    onToggleFullscreen = {
                        val nextFullscreen = !state.isFullscreen
                        if (!nextFullscreen) {
                            orientationMode = PlayerOrientationMode.AUTO
                        }
                        onToggleFullscreen(nextFullscreen)
                    },
                    isOrientationLockedLandscape =
                        state.isFullscreen || orientationMode == PlayerOrientationMode.LOCKED_LANDSCAPE,
                    onRotateScreen = {
                        if (isLandscapeOrientation || state.isFullscreen) {
                            if (state.isFullscreen) {
                                onToggleFullscreen(false)
                            }
                            orientationMode = PlayerOrientationMode.LOCKED_PORTRAIT
                        } else {
                            orientationMode = PlayerOrientationMode.LOCKED_LANDSCAPE
                        }
                    },
                    onDisconnectCast = onDisconnectCast,
                    modifier = Modifier
                        .weight(videoWeight)
                        .fillMaxHeight()
                )

                if (showSidebar) {
                    // Draggable vertical divider handle
                    Box(
                        modifier = Modifier
                            .width(dividerThickness)
                            .fillMaxHeight()
                            .background(MaterialTheme.colorScheme.surface)
                            .onGloballyPositioned { landscapeDividerCoords = it }
                            .pointerInput(Unit) {
                                var dragStartRootX = 0f
                                var dragStartRatio = 0.34f
                                detectHorizontalDragGestures(
                                    onDragStart = { startOffset ->
                                        isDraggingSidebar = true
                                        dragStartRatio = currentLandscapeRatio
                                        dragStartRootX =
                                            landscapeDividerCoords?.localToRoot(startOffset)?.x ?: startOffset.x
                                    },
                                    onHorizontalDrag = { change, _ ->
                                        change.consume()
                                        val currentRootX =
                                            landscapeDividerCoords?.localToRoot(change.position)?.x
                                                ?: change.position.x
                                        val totalDeltaX = currentRootX - dragStartRootX
                                        val deltaRatio = -totalDeltaX / currentAvailableLandscapePx
                                        landscapeSidebarWidthRatio =
                                            (dragStartRatio + deltaRatio).coerceIn(0.20f, 0.65f)
                                    },
                                    onDragEnd = {
                                        isDraggingSidebar = false
                                        currentOnUpdateSidebarWidth(landscapeSidebarWidthRatio)
                                    },
                                    onDragCancel = {
                                        isDraggingSidebar = false
                                        currentOnUpdateSidebarWidth(landscapeSidebarWidthRatio)
                                    }
                                )
                            }
                            .testTag("sidebar_resize_divider"),
                        contentAlignment = Alignment.Center
                    ) {
                        Box(
                            modifier = Modifier
                                .width(4.dp)
                                .height(48.dp)
                                .clip(RoundedCornerShape(50))
                                .background(
                                    if (isDraggingSidebar) {
                                        ElectricCyan
                                    } else {
                                        MaterialTheme.colorScheme.outline.copy(alpha = 0.85f)
                                    }
                                )
                        )
                    }

                    ChapterSidebar(
                        chapters = state.chapters,
                        activeChapterIndex = state.activeChapterIndex,
                        hasEmbeddedChapters = state.hasEmbeddedChapters,
                        currentPositionMs = state.currentPositionMs,
                        isPlaying = state.isPlaying,
                        isCasting = state.isCasting,
                        castDeviceName = castDeviceName,
                        isLandscapeLayout = true,
                        onSelectChapter = onSelectChapter,
                        onAddManualChapter = onAddManualChapter,
                        onDeleteManualChapter = onDeleteManualChapter,
                        onHideSidebar = { onToggleSidebarPreference(false) },
                        modifier = Modifier
                            .weight(sidebarWeight)
                            .fillMaxHeight()
                            .windowInsetsPadding(WindowInsets.displayCutout.only(WindowInsetsSides.End))
                    )
                }
            }
        } else {
            // PHONE PORTRAIT: Video player at top, permanent ChapterSidebar below with vertical draggable divider handle
            var portraitContainerHeightPx by remember {
                mutableFloatStateOf(with(density) { maxHeight.toPx() })
            }
            var isDraggingPanel by remember { mutableStateOf(false) }
            var portraitDividerCoords by remember { mutableStateOf<LayoutCoordinates?>(null) }

            val availablePortraitPx = (portraitContainerHeightPx - dividerThicknessPx).coerceAtLeast(100f)
            val currentAvailablePortraitPx by rememberUpdatedState(availablePortraitPx)
            val currentPortraitRatio by rememberUpdatedState(portraitPanelHeightRatio)
            val currentOnUpdatePanelHeight by rememberUpdatedState(onUpdatePanelHeightRatio)

            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .then(insetsModifier)
                    .onSizeChanged { portraitContainerHeightPx = it.height.toFloat() }
                    .testTag("portrait_player_column")
            ) {
                val sidebarWeight = if (showSidebar) portraitPanelHeightRatio.coerceIn(0.25f, 0.65f) else 0f
                val videoWeight = if (!showSidebar || state.isFullscreen || state.isInPictureInPicture) {
                    1f
                } else {
                    (1f - sidebarWeight).coerceIn(0.35f, 0.75f)
                }

                val videoModifier = if (!showSidebar || state.isFullscreen || state.isInPictureInPicture) {
                    Modifier
                        .fillMaxWidth()
                        .weight(1f)
                } else {
                    Modifier
                        .fillMaxWidth()
                        .weight(videoWeight)
                }

                VideoViewportContainer(
                    player = player,
                    state = state,
                    subtitleCues = subtitleCues,
                    settings = settings,
                    controlsVisible = controlsVisible,
                    isCastSdkAvailable = isCastSdkAvailable,
                    showSidebar = showSidebar,
                    onToggleControls = {
                        controlsVisible = !controlsVisible
                    },
                    onSeekTo = onSeekTo,
                    onSeekBy = onSeekBy,
                    onBack = {
                        if (state.isFullscreen) onToggleFullscreen(false) else onBack()
                    },
                    onToggleFavorite = onToggleFavorite,
                    onCastUnavailableClick = { showCastInfoDialog = true },
                    onEnterPip = onEnterPip,
                    onShowVideoInfo = { showVideoInfo = true },
                    onShowSidebar = { onToggleSidebarPreference(true) },
                    onToggleLock = onToggleLock,
                    onTogglePlayPause = onTogglePlayPause,
                    onPreviousVideo = onPreviousVideo,
                    onNextVideo = onNextVideo,
                    onPreviousChapter = onPreviousChapter,
                    onNextChapter = onNextChapter,
                    onOpenSpeedSheet = { showSpeedSheet = true },
                    onOpenAudioSheet = { showAudioSheet = true },
                    onOpenSubtitleSheet = { showSubtitleSheet = true },
                    onOpenAspectSheet = { showAspectSheet = true },
                    onToggleFullscreen = {
                        val nextFullscreen = !state.isFullscreen
                        if (!nextFullscreen) {
                            orientationMode = PlayerOrientationMode.AUTO
                        }
                        onToggleFullscreen(nextFullscreen)
                    },
                    isOrientationLockedLandscape =
                        state.isFullscreen || orientationMode == PlayerOrientationMode.LOCKED_LANDSCAPE,
                    onRotateScreen = {
                        if (isLandscapeOrientation || state.isFullscreen) {
                            if (state.isFullscreen) {
                                onToggleFullscreen(false)
                            }
                            orientationMode = PlayerOrientationMode.LOCKED_PORTRAIT
                        } else {
                            orientationMode = PlayerOrientationMode.LOCKED_LANDSCAPE
                        }
                    },
                    onDisconnectCast = onDisconnectCast,
                    modifier = videoModifier
                )

                if (showSidebar) {
                    // Draggable horizontal divider handle
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(dividerThickness)
                            .background(MaterialTheme.colorScheme.surface)
                            .onGloballyPositioned { portraitDividerCoords = it }
                            .pointerInput(Unit) {
                                var dragStartRootY = 0f
                                var dragStartRatio = 0.50f
                                detectVerticalDragGestures(
                                    onDragStart = { startOffset ->
                                        isDraggingPanel = true
                                        dragStartRatio = currentPortraitRatio
                                        dragStartRootY =
                                            portraitDividerCoords?.localToRoot(startOffset)?.y ?: startOffset.y
                                    },
                                    onVerticalDrag = { change, _ ->
                                        change.consume()
                                        val currentRootY =
                                            portraitDividerCoords?.localToRoot(change.position)?.y
                                                ?: change.position.y
                                        val totalDeltaY = currentRootY - dragStartRootY
                                        val deltaRatio = -totalDeltaY / currentAvailablePortraitPx
                                        portraitPanelHeightRatio =
                                            (dragStartRatio + deltaRatio).coerceIn(0.25f, 0.65f)
                                    },
                                    onDragEnd = {
                                        isDraggingPanel = false
                                        currentOnUpdatePanelHeight(portraitPanelHeightRatio)
                                    },
                                    onDragCancel = {
                                        isDraggingPanel = false
                                        currentOnUpdatePanelHeight(portraitPanelHeightRatio)
                                    }
                                )
                            }
                            .testTag("panel_resize_divider"),
                        contentAlignment = Alignment.Center
                    ) {
                        Box(
                            modifier = Modifier
                                .width(48.dp)
                                .height(4.dp)
                                .clip(RoundedCornerShape(50))
                                .background(
                                    if (isDraggingPanel) {
                                        ElectricCyan
                                    } else {
                                        MaterialTheme.colorScheme.outline.copy(alpha = 0.85f)
                                    }
                                )
                        )
                    }

                    ChapterSidebar(
                        chapters = state.chapters,
                        activeChapterIndex = state.activeChapterIndex,
                        hasEmbeddedChapters = state.hasEmbeddedChapters,
                        currentPositionMs = state.currentPositionMs,
                        isPlaying = state.isPlaying,
                        isCasting = state.isCasting,
                        castDeviceName = castDeviceName,
                        isLandscapeLayout = false,
                        onSelectChapter = onSelectChapter,
                        onAddManualChapter = onAddManualChapter,
                        onDeleteManualChapter = onDeleteManualChapter,
                        onHideSidebar = { onToggleSidebarPreference(false) },
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(sidebarWeight)
                    )
                }
            }
        }

        // Quick restore pill when sidebar is hidden by user preference (non-fullscreen)
        if (!settings.showChapterSidebar && !state.isFullscreen && !state.isInPictureInPicture) {
            Surface(
                color = CyanContainer.copy(alpha = 0.92f),
                shape = RoundedCornerShape(50),
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(16.dp)
                    .clip(RoundedCornerShape(50))
                    .clickable { onToggleSidebarPreference(true) }
                    .testTag("restore_sidebar_pill")
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.ListAlt,
                        contentDescription = null,
                        tint = ElectricCyan,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = "Chapters (${state.chapters.size})",
                        style = MaterialTheme.typography.titleSmall,
                        color = ElectricCyan
                    )
                }
            }
        }
    }

    if (showSpeedSheet) {
        PlaybackSpeedAndAspectSheet(
            isSpeedSheet = true,
            currentSpeed = state.playbackSpeed,
            currentAspectMode = state.aspectRatioMode,
            currentZoomScale = state.zoomScale,
            onSelectSpeed = onSelectSpeed,
            onSelectAspect = onSelectAspect,
            onZoomChange = onZoomChange,
            onDismiss = { showSpeedSheet = false }
        )
    }

    if (showAspectSheet) {
        PlaybackSpeedAndAspectSheet(
            isSpeedSheet = false,
            currentSpeed = state.playbackSpeed,
            currentAspectMode = state.aspectRatioMode,
            currentZoomScale = state.zoomScale,
            onSelectSpeed = onSelectSpeed,
            onSelectAspect = onSelectAspect,
            onZoomChange = onZoomChange,
            onDismiss = { showAspectSheet = false }
        )
    }

    if (showAudioSheet) {
        TrackSelectionSheet(
            title = "Audio Tracks",
            tracks = state.audioTracks,
            isSubtitleSheet = false,
            subtitlesEnabled = state.subtitlesEnabled,
            externalSubtitleName = state.externalSubtitleName,
            onSelectTrack = onSelectTrack,
            onDisableSubtitles = onDisableSubtitles,
            onPickExternalSubtitle = {},
            onDismiss = { showAudioSheet = false }
        )
    }

    if (showSubtitleSheet) {
        TrackSelectionSheet(
            title = "Subtitles",
            tracks = state.subtitleTracks,
            isSubtitleSheet = true,
            subtitlesEnabled = state.subtitlesEnabled,
            externalSubtitleName = state.externalSubtitleName,
            onSelectTrack = onSelectTrack,
            onDisableSubtitles = onDisableSubtitles,
            onPickExternalSubtitle = {
                externalSubtitlePicker.launch(arrayOf("*/*"))
            },
            onDismiss = { showSubtitleSheet = false }
        )
    }

    if (showVideoInfo) {
        VideoInfoDialog(
            info = state.videoInfo,
            chapterCount = state.chapters.size,
            hasEmbeddedChapters = state.hasEmbeddedChapters,
            onDismiss = { showVideoInfo = false }
        )
    }

    if (showCastInfoDialog) {
        AlertDialog(
            onDismissRequest = { showCastInfoDialog = false },
            title = { Text("Google Cast") },
            text = {
                Text(
                    "Google Cast discovery requires Google Play Services Cast support on this device. " +
                        "When Cast devices are present on your Wi-Fi network, the Cast button connects to your TV " +
                        "and renders only the TV video player while keeping the chapter sidebar on your phone."
                )
            },
            confirmButton = {
                TextButton(onClick = { showCastInfoDialog = false }) {
                    Text("OK")
                }
            },
            dismissButton = if (state.isCasting) {
                {
                    TextButton(
                        onClick = {
                            onDisconnectCast()
                            showCastInfoDialog = false
                        }
                    ) {
                        Text("Disconnect")
                    }
                }
            } else {
                null
            }
        )
    }
}

@OptIn(UnstableApi::class)
@Composable
private fun VideoViewportContainer(
    player: Player?,
    state: PlaybackState,
    subtitleCues: List<Cue>,
    settings: PlayerSettings,
    controlsVisible: Boolean,
    isCastSdkAvailable: Boolean,
    showSidebar: Boolean,
    onToggleControls: () -> Unit,
    onSeekTo: (Long) -> Unit,
    onSeekBy: (Long) -> Unit,
    onBack: () -> Unit,
    onToggleFavorite: () -> Unit,
    onCastUnavailableClick: () -> Unit,
    onEnterPip: () -> Unit,
    onShowVideoInfo: () -> Unit,
    onShowSidebar: () -> Unit,
    onToggleLock: () -> Unit,
    onTogglePlayPause: () -> Unit,
    onPreviousVideo: () -> Unit,
    onNextVideo: () -> Unit,
    onPreviousChapter: () -> Unit,
    onNextChapter: () -> Unit,
    onOpenSpeedSheet: () -> Unit,
    onOpenAudioSheet: () -> Unit,
    onOpenSubtitleSheet: () -> Unit,
    onOpenAspectSheet: () -> Unit,
    onToggleFullscreen: () -> Unit,
    isOrientationLockedLandscape: Boolean,
    onRotateScreen: () -> Unit,
    onDisconnectCast: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val activity = context as? Activity
    val audioManager = remember(context) {
        context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    }

    var gestureHudType by remember { mutableStateOf<GestureHudType?>(null) }
    var gestureHudLabel by remember { mutableStateOf("") }
    var doubleTapForward by remember { mutableStateOf(true) }

    // Clear double-tap HUD automatically
    LaunchedEffect(gestureHudType, gestureHudLabel) {
        if (gestureHudType == GestureHudType.DOUBLE_TAP) {
            delay(750L)
            gestureHudType = null
        }
    }

    val contentScale = when (state.aspectRatioMode) {
        AspectRatioMode.FIT -> ContentScale.Fit
        AspectRatioMode.FILL -> ContentScale.FillBounds
        AspectRatioMode.ZOOM -> ContentScale.Crop
        AspectRatioMode.RATIO_16_9, AspectRatioMode.RATIO_4_3, AspectRatioMode.RATIO_21_9 -> ContentScale.Fit
    }

    val forcedRatioModifier = when (state.aspectRatioMode) {
        AspectRatioMode.RATIO_16_9 -> Modifier.aspectRatio(16f / 9f)
        AspectRatioMode.RATIO_4_3 -> Modifier.aspectRatio(4f / 3f)
        AspectRatioMode.RATIO_21_9 -> Modifier.aspectRatio(21f / 9f)
        else -> Modifier.fillMaxSize()
    }

    val currentOnToggleControls by rememberUpdatedState(onToggleControls)
    val currentOnSeekBy by rememberUpdatedState(onSeekBy)
    val currentOnSeekTo by rememberUpdatedState(onSeekTo)
    val currentPositionMs by rememberUpdatedState(state.currentPositionMs)
    val currentDurationMs by rememberUpdatedState(state.durationMs)
    val currentIsLocked by rememberUpdatedState(state.isControlsLocked)
    val currentGesturesEnabled by rememberUpdatedState(settings.gestureControlsEnabled)
    val currentDoubleTapSec by rememberUpdatedState(settings.doubleTapSeekSeconds)

    Box(
        modifier = modifier
            .background(Color.Black)
            .clipToBounds()
            .testTag("video_viewport_container"),
        contentAlignment = Alignment.Center
    ) {
        // Layer 1: Video rendering surface + Subtitles.
        // Remains mounted during both local playback and Google Cast playback.
        if (state.isExternalDisplayActive && !state.isCasting) {
            ExternalDisplayRemoteViewport(
                displayName = state.externalDisplayState.displayName ?: "External Display",
                widthPx = state.externalDisplayState.widthPx,
                heightPx = state.externalDisplayState.heightPx,
                activeChapter = state.activeChapter
            )
        } else {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .testTag("video_preview_surface")
                    .graphicsLayer {
                        scaleX = state.zoomScale
                        scaleY = state.zoomScale
                    },
                contentAlignment = Alignment.Center
            ) {
                ContentFrame(
                    player = player,
                    modifier = forcedRatioModifier,
                    contentScale = contentScale
                )
            }

            SubtitleCueOverlay(
                cues = subtitleCues,
                enabled = state.subtitlesEnabled,
                modifier = Modifier.align(Alignment.BottomCenter)
            )
        }

        // Layer 2: Dedicated Video Interaction Layer (sibling below PlayerControlsOverlay).
        // Interactive buttons & seekbar inside PlayerControlsOverlay consume their own touches first;
        // taps on the video preview fall through here to toggle controls or double-tap/drag seek.
        Box(
            modifier = Modifier
                .fillMaxSize()
                .testTag("video_gesture_layer")
                .pointerInput(currentIsLocked, currentGesturesEnabled) {
                    val allowDoubleTap = !currentIsLocked && currentGesturesEnabled
                    detectTapGestures(
                        onTap = { currentOnToggleControls() },
                        onDoubleTap = if (allowDoubleTap) {
                            { offset ->
                                val isRightHalf = offset.x >= size.width / 2f
                                val deltaMs = (currentDoubleTapSec * 1000L) * if (isRightHalf) 1 else -1
                                currentOnSeekBy(deltaMs)
                                doubleTapForward = isRightHalf
                                gestureHudType = GestureHudType.DOUBLE_TAP
                                gestureHudLabel = if (isRightHalf) {
                                    "+${currentDoubleTapSec}s"
                                } else {
                                    "-${currentDoubleTapSec}s"
                                }
                            }
                        } else {
                            null
                        }
                    )
                }
                .pointerInput(currentIsLocked, currentGesturesEnabled) {
                    if (currentIsLocked || !currentGesturesEnabled) return@pointerInput
                    var dragMode: GestureHudType? = null
                    var startBrightness = 0.5f
                    var startVolume = 0
                    var maxVolume = 15
                    var dragBasePosMs = 0L
                    var dragSeekMs = 0L
                    var totalDx = 0f
                    var totalDy = 0f

                    detectDragGestures(
                        onDragStart = { startOffset ->
                            dragMode = null
                            totalDx = 0f
                            totalDy = 0f
                            val width = size.width.toFloat().coerceAtLeast(1f)
                            val lp = activity?.window?.attributes
                            startBrightness = lp?.screenBrightness?.takeIf { it >= 0f } ?: 0.5f
                            maxVolume = audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
                            startVolume = audioManager.getStreamVolume(AudioManager.STREAM_MUSIC)
                            dragBasePosMs = currentPositionMs
                            dragSeekMs = currentPositionMs
                            dragMode = when {
                                startOffset.x < width * 0.30f -> GestureHudType.BRIGHTNESS
                                startOffset.x > width * 0.70f -> GestureHudType.VOLUME
                                else -> GestureHudType.SEEK
                            }
                        },
                        onDrag = { change, dragAmount ->
                            change.consume()
                            totalDx += dragAmount.x
                            totalDy += dragAmount.y

                            if (abs(totalDx) > abs(totalDy) * 1.3f && abs(totalDx) > 24f) {
                                dragMode = GestureHudType.SEEK
                            }

                            when (dragMode) {
                                GestureHudType.BRIGHTNESS -> {
                                    val delta = -totalDy / (size.height.toFloat().coerceAtLeast(1f))
                                    val nextBrightness = (startBrightness + delta).coerceIn(0.02f, 1.0f)
                                    activity?.window?.let { win ->
                                        val lp = win.attributes
                                        lp.screenBrightness = nextBrightness
                                        win.attributes = lp
                                    }
                                    gestureHudType = GestureHudType.BRIGHTNESS
                                    gestureHudLabel = "${(nextBrightness * 100).roundToInt()}%"
                                }
                                GestureHudType.VOLUME -> {
                                    val delta = -totalDy / (size.height.toFloat().coerceAtLeast(1f))
                                    val targetVol = (startVolume + delta * maxVolume)
                                        .roundToInt()
                                        .coerceIn(0, maxVolume)
                                    audioManager.setStreamVolume(AudioManager.STREAM_MUSIC, targetVol, 0)
                                    val pct = ((targetVol.toFloat() / maxVolume.toFloat()) * 100f).roundToInt()
                                    gestureHudType = GestureHudType.VOLUME
                                    gestureHudLabel = "$pct%"
                                }
                                GestureHudType.SEEK -> {
                                    val dur = currentDurationMs
                                    if (dur > 0L) {
                                        val deltaMs = ((totalDx / size.width.toFloat().coerceAtLeast(1f)) * 90_000f).toLong()
                                        dragSeekMs = (dragBasePosMs + deltaMs).coerceIn(0L, dur)
                                        gestureHudType = GestureHudType.SEEK
                                        gestureHudLabel = TimeFormatter.formatTimestamp(dragSeekMs)
                                    }
                                }
                                else -> Unit
                            }
                        },
                        onDragEnd = {
                            if (dragMode == GestureHudType.SEEK && currentDurationMs > 0L) {
                                currentOnSeekTo(dragSeekMs)
                            }
                            dragMode = null
                            gestureHudType = null
                        },
                        onDragCancel = {
                            dragMode = null
                            gestureHudType = null
                        }
                    )
                }
        )

        // Layer 3: Buffering, Errors, and Gesture Feedback HUD
        if (state.isBuffering) {
            CircularProgressIndicator(
                color = ElectricCyan,
                modifier = Modifier.size(40.dp)
            )
        }

        if (state.errorMessage != null) {
            Surface(
                color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.92f),
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier
                    .align(Alignment.Center)
                    .padding(24.dp)
            ) {
                Text(
                    text = state.errorMessage,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onErrorContainer,
                    modifier = Modifier.padding(16.dp)
                )
            }
        } else if (state.isCasting && state.previewErrorMessage != null) {
            Surface(
                color = Color.Black.copy(alpha = 0.78f),
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier
                    .align(Alignment.Center)
                    .padding(horizontal = 24.dp)
                    .testTag("preview_error_banner")
            ) {
                Text(
                    text = state.previewErrorMessage,
                    style = MaterialTheme.typography.bodySmall,
                    color = CinemaAmber,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp)
                )
            }
        }

        AnimatedVisibility(
            visible = gestureHudType != null,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier.align(Alignment.Center)
        ) {
            Surface(
                color = Color.Black.copy(alpha = 0.78f),
                shape = RoundedCornerShape(14.dp)
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    val icon = when (gestureHudType) {
                        GestureHudType.BRIGHTNESS -> Icons.Rounded.Brightness6
                        GestureHudType.VOLUME -> Icons.AutoMirrored.Rounded.VolumeUp
                        GestureHudType.SEEK -> Icons.Rounded.FastForward
                        GestureHudType.DOUBLE_TAP -> if (doubleTapForward) Icons.Rounded.FastForward else Icons.Rounded.FastRewind
                        null -> Icons.Rounded.Brightness6
                    }
                    Icon(icon, contentDescription = null, tint = ElectricCyan)
                    Text(
                        text = gestureHudLabel,
                        style = MaterialTheme.typography.titleMedium,
                        color = Color.White
                    )
                }
            }
        }

        // Layer 4: Player Overlay Controls (independent manual visibility, local & during Cast)
        if (!state.isInPictureInPicture) {
            PlayerControlsOverlay(
                visible = controlsVisible,
                state = state,
                isCastSdkAvailable = isCastSdkAvailable,
                showSidebar = showSidebar,
                onBack = onBack,
                onToggleFavorite = onToggleFavorite,
                onCastUnavailableClick = onCastUnavailableClick,
                onEnterPip = onEnterPip,
                onShowVideoInfo = onShowVideoInfo,
                onShowSidebar = onShowSidebar,
                onToggleLock = onToggleLock,
                onTogglePlayPause = onTogglePlayPause,
                onSeekTo = onSeekTo,
                onPreviousVideo = onPreviousVideo,
                onNextVideo = onNextVideo,
                onPreviousChapter = onPreviousChapter,
                onNextChapter = onNextChapter,
                onOpenSpeedSheet = onOpenSpeedSheet,
                onOpenAudioSheet = onOpenAudioSheet,
                onOpenSubtitleSheet = onOpenSubtitleSheet,
                onOpenAspectSheet = onOpenAspectSheet,
                onToggleFullscreen = onToggleFullscreen,
                isOrientationLockedLandscape = isOrientationLockedLandscape,
                onRotateScreen = onRotateScreen
            )
        }
    }
}

@Composable
private fun ExternalDisplayRemoteViewport(
    displayName: String,
    widthPx: Int,
    heightPx: Int,
    activeChapter: Chapter?
) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0xFF0E141E))
            .testTag("external_display_remote_viewport"),
        contentAlignment = Alignment.Center
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.padding(20.dp)
        ) {
            Icon(
                imageVector = Icons.Rounded.ConnectedTv,
                contentDescription = null,
                tint = ElectricCyan,
                modifier = Modifier.size(42.dp)
            )
            Text(
                text = "Playing on $displayName",
                style = MaterialTheme.typography.titleMedium,
                color = Color.White
            )
            if (widthPx > 0 && heightPx > 0) {
                Text(
                    text = "${widthPx}×${heightPx} External Output • No sidebar on TV",
                    style = MaterialTheme.typography.labelSmall,
                    color = ElectricCyan
                )
            }
            if (activeChapter != null) {
                Text(
                    text = "Chapter: ${activeChapter.title}",
                    style = MaterialTheme.typography.bodySmall,
                    color = CinemaAmber
                )
            }
        }
    }
}
