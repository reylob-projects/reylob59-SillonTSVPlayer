package com.example.ui.screens

import android.app.Activity
import android.content.pm.ActivityInfo
import android.content.res.Configuration
import android.graphics.Bitmap
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CastConnected
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ConnectedTv
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.graphics.asImageBitmap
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import com.example.model.CastConnectionState
import com.example.model.PlayerSettings
import com.example.model.PresentationReaderState
import com.example.model.SlideFitMode
import com.example.ui.components.PresentationControlsOverlay
import com.example.ui.components.PresentationInfoDialog
import com.example.ui.components.PresentationPasswordDialog
import com.example.ui.components.SlideFitAndZoomSheet
import com.example.ui.components.SlideThumbnailSidebar
import com.example.ui.theme.CinemaAmber
import com.example.ui.theme.ElectricCyan
import com.example.ui.theme.EmeraldCast

private enum class ReaderOrientationMode {
    AUTO,
    LOCKED_LANDSCAPE,
    LOCKED_PORTRAIT
}

@Composable
fun PresentationReaderScreen(
    state: PresentationReaderState,
    activeSlideBitmap: Bitmap?,
    settings: PlayerSettings,
    isCastSdkAvailable: Boolean,
    castErrorMessage: String? = null,
    loadThumbnail: suspend (Int) -> Bitmap?,
    onBack: () -> Unit,
    onSelectSlide: (Int) -> Unit,
    onPreviousSlide: () -> Unit,
    onNextSlide: () -> Unit,
    onToggleSlideshow: () -> Unit,
    onToggleSpeakerNotes: () -> Unit,
    onToggleFavorite: () -> Unit,
    onToggleLock: () -> Unit,
    onToggleFullscreen: (Boolean) -> Unit,
    onToggleSidebarPreference: (Boolean) -> Unit,
    onSelectFitMode: (SlideFitMode) -> Unit,
    onZoomChange: (Float) -> Unit,
    onSubmitPassword: (String) -> Unit,
    onDisconnectCast: () -> Unit,
    onUpdateSidebarWidthRatio: (Float) -> Unit = {},
    onUpdatePanelHeightRatio: (Float) -> Unit = {}
) {
    val context = LocalContext.current
    val view = LocalView.current

    var controlsVisible by rememberSaveable { mutableStateOf(true) }
    var showFitSheet by remember { mutableStateOf(false) }
    var showDocInfoDialog by remember { mutableStateOf(false) }
    var showCastInfoDialog by remember { mutableStateOf(false) }
    var orientationMode by rememberSaveable { mutableStateOf(ReaderOrientationMode.AUTO) }

    var landscapeSidebarWidthRatio by remember(settings.presentationSidebarWidthRatio) {
        mutableFloatStateOf(settings.presentationSidebarWidthRatio.coerceIn(0.20f, 0.55f))
    }
    var portraitPanelHeightRatio by remember(settings.presentationPanelHeightRatio) {
        mutableFloatStateOf(settings.presentationPanelHeightRatio.coerceIn(0.22f, 0.60f))
    }

    BackHandler {
        if (state.isFullscreen) {
            orientationMode = ReaderOrientationMode.AUTO
            onToggleFullscreen(false)
        } else {
            onBack()
        }
    }

    val configuration = LocalConfiguration.current
    val showSidebar = settings.showPresentationSidebar && !state.isFullscreen

    val effectiveRequestedOrientation = when {
        state.isFullscreen || orientationMode == ReaderOrientationMode.LOCKED_LANDSCAPE ->
            ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
        orientationMode == ReaderOrientationMode.LOCKED_PORTRAIT ->
            ActivityInfo.SCREEN_ORIENTATION_SENSOR_PORTRAIT
        else -> ActivityInfo.SCREEN_ORIENTATION_FULL_USER
    }

    LaunchedEffect(effectiveRequestedOrientation) {
        val activity = context as? Activity ?: return@LaunchedEffect
        if (activity.requestedOrientation != effectiveRequestedOrientation) {
            activity.requestedOrientation = effectiveRequestedOrientation
        }
    }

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

    val castDeviceName = when (val cs = state.castState) {
        is CastConnectionState.Connected -> cs.deviceName
        is CastConnectionState.Connecting -> cs.deviceName
        else -> null
    }
    val slideAspectRatio = state.documentInfo?.aspectRatio ?: (16f / 9f)
    val deckUri = state.currentPresentation?.uri.orEmpty()

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
            .testTag("presentation_reader_root")
    ) {
        val density = LocalDensity.current
        val isLandscapeOrientation =
            maxWidth > maxHeight || configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
        val isLandscapeOrWide = isLandscapeOrientation || maxWidth >= 640.dp
        val isImmersiveMode = isLandscapeOrientation || state.isFullscreen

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

        val insetsModifier = if (isImmersiveMode) {
            Modifier
        } else {
            Modifier.statusBarsPadding().navigationBarsPadding()
        }

        val dividerThickness = 28.dp
        val dividerThicknessPx = with(density) { dividerThickness.toPx() }

        if (isLandscapeOrWide) {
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
                    .testTag("landscape_presentation_row")
            ) {
                val sidebarWeight = if (showSidebar) landscapeSidebarWidthRatio.coerceIn(0.20f, 0.55f) else 0f
                val slideWeight = if (showSidebar) (1f - sidebarWeight).coerceIn(0.45f, 0.80f) else 1f

                PresentationStageContainer(
                    state = state,
                    activeSlideBitmap = activeSlideBitmap,
                    controlsVisible = controlsVisible,
                    isCastSdkAvailable = isCastSdkAvailable,
                    castErrorMessage = castErrorMessage,
                    showSidebar = showSidebar,
                    isOrientationLockedLandscape =
                        state.isFullscreen || orientationMode == ReaderOrientationMode.LOCKED_LANDSCAPE,
                    onToggleControls = { controlsVisible = !controlsVisible },
                    onBack = {
                        if (state.isFullscreen) onToggleFullscreen(false) else onBack()
                    },
                    onPreviousSlide = onPreviousSlide,
                    onNextSlide = onNextSlide,
                    onSelectSlide = onSelectSlide,
                    onToggleSlideshow = onToggleSlideshow,
                    onToggleSpeakerNotes = onToggleSpeakerNotes,
                    onToggleFavorite = onToggleFavorite,
                    onToggleLock = onToggleLock,
                    onRotateScreen = {
                        if (isLandscapeOrientation || state.isFullscreen) {
                            if (state.isFullscreen) onToggleFullscreen(false)
                            orientationMode = ReaderOrientationMode.LOCKED_PORTRAIT
                        } else {
                            orientationMode = ReaderOrientationMode.LOCKED_LANDSCAPE
                        }
                    },
                    onToggleFullscreen = {
                        val nextFs = !state.isFullscreen
                        if (!nextFs) orientationMode = ReaderOrientationMode.AUTO
                        onToggleFullscreen(nextFs)
                    },
                    onShowSidebar = { onToggleSidebarPreference(true) },
                    onOpenFitSheet = { showFitSheet = true },
                    onShowDocumentInfo = { showDocInfoDialog = true },
                    onCastUnavailableClick = { showCastInfoDialog = true },
                    onDisconnectCast = onDisconnectCast,
                    modifier = Modifier
                        .weight(slideWeight)
                        .fillMaxHeight()
                )

                if (showSidebar) {
                    Box(
                        modifier = Modifier
                            .width(dividerThickness)
                            .fillMaxHeight()
                            .background(MaterialTheme.colorScheme.surface)
                            .onGloballyPositioned { landscapeDividerCoords = it }
                            .pointerInput(Unit) {
                                var dragStartRootX = 0f
                                var dragStartRatio = 0.30f
                                detectHorizontalDragGestures(
                                    onDragStart = { startOffset ->
                                        isDraggingSidebar = true
                                        dragStartRatio = currentLandscapeRatio
                                        dragStartRootX =
                                            landscapeDividerCoords?.localToRoot(startOffset)?.x
                                                ?: startOffset.x
                                    },
                                    onHorizontalDrag = { change, _ ->
                                        change.consume()
                                        val currentRootX =
                                            landscapeDividerCoords?.localToRoot(change.position)?.x
                                                ?: change.position.x
                                        val totalDeltaX = currentRootX - dragStartRootX
                                        val deltaRatio = -totalDeltaX / currentAvailableLandscapePx
                                        landscapeSidebarWidthRatio =
                                            (dragStartRatio + deltaRatio).coerceIn(0.20f, 0.55f)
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
                                        CinemaAmber
                                    } else {
                                        MaterialTheme.colorScheme.outline.copy(alpha = 0.85f)
                                    }
                                )
                        )
                    }

                    SlideThumbnailSidebar(
                        deckUri = deckUri,
                        slides = state.slides,
                        currentSlideIndex = state.currentSlideIndex,
                        slideAspectRatio = slideAspectRatio,
                        isCasting = state.isCasting,
                        castDeviceName = castDeviceName,
                        isExternalDisplayActive = state.isExternalDisplayActive,
                        externalDisplayName = state.externalDisplayState.displayName,
                        isLandscapeLayout = true,
                        loadThumbnail = loadThumbnail,
                        onSelectSlide = onSelectSlide,
                        onHideSidebar = { onToggleSidebarPreference(false) },
                        modifier = Modifier
                            .weight(sidebarWeight)
                            .fillMaxHeight()
                            .windowInsetsPadding(WindowInsets.displayCutout.only(WindowInsetsSides.End))
                    )
                }
            }
        } else {
            // PHONE PORTRAIT: Slide stage on top, draggable divider, persistent SlideThumbnailSidebar below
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
                    .testTag("portrait_presentation_column")
            ) {
                val sidebarWeight = if (showSidebar) portraitPanelHeightRatio.coerceIn(0.22f, 0.60f) else 0f
                val slideWeight = if (!showSidebar || state.isFullscreen) {
                    1f
                } else {
                    (1f - sidebarWeight).coerceIn(0.40f, 0.78f)
                }

                PresentationStageContainer(
                    state = state,
                    activeSlideBitmap = activeSlideBitmap,
                    controlsVisible = controlsVisible,
                    isCastSdkAvailable = isCastSdkAvailable,
                    castErrorMessage = castErrorMessage,
                    showSidebar = showSidebar,
                    isOrientationLockedLandscape =
                        state.isFullscreen || orientationMode == ReaderOrientationMode.LOCKED_LANDSCAPE,
                    onToggleControls = { controlsVisible = !controlsVisible },
                    onBack = {
                        if (state.isFullscreen) onToggleFullscreen(false) else onBack()
                    },
                    onPreviousSlide = onPreviousSlide,
                    onNextSlide = onNextSlide,
                    onSelectSlide = onSelectSlide,
                    onToggleSlideshow = onToggleSlideshow,
                    onToggleSpeakerNotes = onToggleSpeakerNotes,
                    onToggleFavorite = onToggleFavorite,
                    onToggleLock = onToggleLock,
                    onRotateScreen = {
                        if (isLandscapeOrientation || state.isFullscreen) {
                            if (state.isFullscreen) onToggleFullscreen(false)
                            orientationMode = ReaderOrientationMode.LOCKED_PORTRAIT
                        } else {
                            orientationMode = ReaderOrientationMode.LOCKED_LANDSCAPE
                        }
                    },
                    onToggleFullscreen = {
                        val nextFs = !state.isFullscreen
                        if (!nextFs) orientationMode = ReaderOrientationMode.AUTO
                        onToggleFullscreen(nextFs)
                    },
                    onShowSidebar = { onToggleSidebarPreference(true) },
                    onOpenFitSheet = { showFitSheet = true },
                    onShowDocumentInfo = { showDocInfoDialog = true },
                    onCastUnavailableClick = { showCastInfoDialog = true },
                    onDisconnectCast = onDisconnectCast,
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(slideWeight)
                )

                if (showSidebar) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(dividerThickness)
                            .background(MaterialTheme.colorScheme.surface)
                            .onGloballyPositioned { portraitDividerCoords = it }
                            .pointerInput(Unit) {
                                var dragStartRootY = 0f
                                var dragStartRatio = 0.34f
                                detectVerticalDragGestures(
                                    onDragStart = { startOffset ->
                                        isDraggingPanel = true
                                        dragStartRatio = currentPortraitRatio
                                        dragStartRootY =
                                            portraitDividerCoords?.localToRoot(startOffset)?.y
                                                ?: startOffset.y
                                    },
                                    onVerticalDrag = { change, _ ->
                                        change.consume()
                                        val currentRootY =
                                            portraitDividerCoords?.localToRoot(change.position)?.y
                                                ?: change.position.y
                                        val totalDeltaY = currentRootY - dragStartRootY
                                        val deltaRatio = -totalDeltaY / currentAvailablePortraitPx
                                        portraitPanelHeightRatio =
                                            (dragStartRatio + deltaRatio).coerceIn(0.22f, 0.60f)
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
                                        CinemaAmber
                                    } else {
                                        MaterialTheme.colorScheme.outline.copy(alpha = 0.85f)
                                    }
                                )
                        )
                    }

                    SlideThumbnailSidebar(
                        deckUri = deckUri,
                        slides = state.slides,
                        currentSlideIndex = state.currentSlideIndex,
                        slideAspectRatio = slideAspectRatio,
                        isCasting = state.isCasting,
                        castDeviceName = castDeviceName,
                        isExternalDisplayActive = state.isExternalDisplayActive,
                        externalDisplayName = state.externalDisplayState.displayName,
                        isLandscapeLayout = false,
                        loadThumbnail = loadThumbnail,
                        onSelectSlide = onSelectSlide,
                        onHideSidebar = { onToggleSidebarPreference(false) },
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(sidebarWeight)
                    )
                }
            }
        }
    }

    if (state.requiresPassword && state.currentPresentation != null) {
        PresentationPasswordDialog(
            fileName = state.currentPresentation.fileName,
            isWrongPassword = state.isPasswordError,
            onSubmit = onSubmitPassword,
            onCancel = onBack
        )
    }

    if (showFitSheet) {
        SlideFitAndZoomSheet(
            currentFitMode = state.fitMode,
            currentZoomScale = state.zoomScale,
            onSelectFitMode = onSelectFitMode,
            onZoomChange = onZoomChange,
            onDismiss = { showFitSheet = false }
        )
    }

    if (showDocInfoDialog) {
        PresentationInfoDialog(
            state = state,
            onDismiss = { showDocInfoDialog = false }
        )
    }

    if (showCastInfoDialog) {
        AlertDialog(
            onDismissRequest = { showCastInfoDialog = false },
            title = { Text("Cast Presentation to TV") },
            text = {
                Text(
                    "Tap the Cast icon when a Google Cast TV is on the same Wi-Fi network, or connect a USB-C HDMI cable. The TV displays ONLY the active slide cleanly while your phone keeps the thumbnail sidebar, speaker notes, and navigation controls."
                )
            },
            confirmButton = {
                TextButton(onClick = { showCastInfoDialog = false }) { Text("OK") }
            }
        )
    }
}

@Composable
private fun PresentationStageContainer(
    state: PresentationReaderState,
    activeSlideBitmap: Bitmap?,
    controlsVisible: Boolean,
    isCastSdkAvailable: Boolean,
    castErrorMessage: String?,
    showSidebar: Boolean,
    isOrientationLockedLandscape: Boolean,
    onToggleControls: () -> Unit,
    onBack: () -> Unit,
    onPreviousSlide: () -> Unit,
    onNextSlide: () -> Unit,
    onSelectSlide: (Int) -> Unit,
    onToggleSlideshow: () -> Unit,
    onToggleSpeakerNotes: () -> Unit,
    onToggleFavorite: () -> Unit,
    onToggleLock: () -> Unit,
    onRotateScreen: () -> Unit,
    onToggleFullscreen: () -> Unit,
    onShowSidebar: () -> Unit,
    onOpenFitSheet: () -> Unit,
    onShowDocumentInfo: () -> Unit,
    onCastUnavailableClick: () -> Unit,
    onDisconnectCast: () -> Unit,
    modifier: Modifier = Modifier
) {
    Column(modifier = modifier.background(Color.Black)) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
                .clipToBounds()
                .testTag("presentation_slide_stage")
        ) {
            // Rendered Slide Canvas
            val bmp = activeSlideBitmap
            if (bmp != null && !bmp.isRecycled) {
                val contentScale = when (state.fitMode) {
                    SlideFitMode.FILL -> ContentScale.Crop
                    SlideFitMode.FIT, SlideFitMode.ZOOM -> ContentScale.Fit
                }
                val scale = state.zoomScale.coerceIn(1.0f, 3.0f)
                Image(
                    bitmap = bmp.asImageBitmap(),
                    contentDescription = "Slide ${state.currentSlideIndex + 1} of ${state.totalSlides}",
                    contentScale = contentScale,
                    modifier = Modifier
                        .fillMaxSize()
                        .graphicsLayer {
                            scaleX = scale
                            scaleY = scale
                        }
                        .testTag("active_slide_image")
                )
            } else if (!state.isLoadingDocument && state.errorMessage == null) {
                Box(
                    modifier = Modifier.fillMaxSize(),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = state.currentPresentation?.title ?: "Slide Viewer",
                        style = MaterialTheme.typography.titleMedium,
                        color = Color.White.copy(alpha = 0.6f)
                    )
                }
            }

            // Gesture layer (tap toggles controls; double-tap left/right steps slide)
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .pointerInput(state.isControlsLocked, state.totalSlides) {
                        detectTapGestures(
                            onTap = { onToggleControls() },
                            onDoubleTap = { offset ->
                                if (!state.isControlsLocked && state.totalSlides > 1) {
                                    if (offset.x < size.width * 0.35f) {
                                        onPreviousSlide()
                                    } else if (offset.x > size.width * 0.65f) {
                                        onNextSlide()
                                    } else {
                                        onToggleControls()
                                    }
                                }
                            }
                        )
                    }
                    .testTag("presentation_gesture_layer")
            )

            // TV Cast / HDMI status badge (mirrors VideoPlayerScreen, indicates TV shows slide only)
            val castDevice = when (val cs = state.castState) {
                is CastConnectionState.Connected -> cs.deviceName
                is CastConnectionState.Connecting -> cs.deviceName
                else -> null
            }
            if (castDevice != null || state.isExternalDisplayActive) {
                Surface(
                    color = Color.Black.copy(alpha = 0.72f),
                    shape = RoundedCornerShape(50),
                    border = BorderStroke(1.dp, EmeraldCast.copy(alpha = 0.6f)),
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .padding(top = 52.dp)
                        .testTag("presentation_tv_status_badge")
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 5.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Icon(
                            imageVector = if (castDevice != null) {
                                Icons.Rounded.CastConnected
                            } else {
                                Icons.Rounded.ConnectedTv
                            },
                            contentDescription = null,
                            tint = EmeraldCast,
                            modifier = Modifier.size(15.dp)
                        )
                        val label = if (castDevice != null) {
                            "Casting slide to $castDevice (TV shows slide only)"
                        } else {
                            "Presenting on ${state.externalDisplayState.displayName} (TV shows slide only)"
                        }
                        Text(
                            text = label,
                            style = MaterialTheme.typography.labelSmall,
                            color = EmeraldCast,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        if (castDevice != null) {
                            TextButton(
                                onClick = onDisconnectCast,
                                modifier = Modifier.height(26.dp)
                            ) {
                                Text("Stop", color = CinemaAmber, style = MaterialTheme.typography.labelSmall)
                            }
                        }
                    }
                }
            }

            if (!castErrorMessage.isNullOrBlank()) {
                Surface(
                    color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.92f),
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .padding(horizontal = 16.dp, vertical = 84.dp)
                ) {
                    Text(
                        text = castErrorMessage,
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onErrorContainer,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                    )
                }
            }

            if (state.isLoadingDocument || state.isRenderingSlide) {
                CircularProgressIndicator(
                    color = CinemaAmber,
                    modifier = Modifier.align(Alignment.Center)
                )
            }

            val err = state.errorMessage
            if (!err.isNullOrBlank() && !state.requiresPassword && !state.isLoadingDocument) {
                Surface(
                    color = Color.Black.copy(alpha = 0.88f),
                    shape = RoundedCornerShape(14.dp),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.error),
                    modifier = Modifier
                        .align(Alignment.Center)
                        .padding(24.dp)
                ) {
                    Row(
                        modifier = Modifier.padding(16.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.ErrorOutline,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.error
                        )
                        Text(
                            text = err,
                            style = MaterialTheme.typography.bodyMedium,
                            color = Color.White
                        )
                    }
                }
            }

            PresentationControlsOverlay(
                visible = controlsVisible,
                state = state,
                isCastSdkAvailable = isCastSdkAvailable,
                showSidebar = showSidebar,
                isOrientationLockedLandscape = isOrientationLockedLandscape,
                onBack = onBack,
                onToggleFavorite = onToggleFavorite,
                onCastUnavailableClick = onCastUnavailableClick,
                onToggleSpeakerNotes = onToggleSpeakerNotes,
                onShowSidebar = onShowSidebar,
                onOpenFitSheet = onOpenFitSheet,
                onShowDocumentInfo = onShowDocumentInfo,
                onPreviousSlide = onPreviousSlide,
                onNextSlide = onNextSlide,
                onSelectSlide = onSelectSlide,
                onToggleSlideshow = onToggleSlideshow,
                onToggleLock = onToggleLock,
                onRotateScreen = onRotateScreen,
                onToggleFullscreen = onToggleFullscreen
            )
        }

        // Collapsible Speaker Notes (strictly on phone, never rendered on TV)
        AnimatedVisibility(visible = state.showSpeakerNotes) {
            val notes = state.currentSlideInfo?.notes
            Surface(
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                tonalElevation = 2.dp,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 64.dp, max = 140.dp)
                    .testTag("speaker_notes_panel")
            ) {
                Column(modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Description,
                                contentDescription = null,
                                tint = CinemaAmber,
                                modifier = Modifier.size(16.dp)
                            )
                            Text(
                                text = "Speaker Notes • Slide ${state.currentSlideIndex + 1}",
                                style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                                color = CinemaAmber
                            )
                        }
                        IconButton(
                            onClick = onToggleSpeakerNotes,
                            modifier = Modifier.size(28.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Close,
                                contentDescription = "Close speaker notes",
                                modifier = Modifier.size(16.dp)
                            )
                        }
                    }
                    Spacer(modifier = Modifier.height(4.dp))
                    Box(modifier = Modifier.verticalScroll(rememberScrollState())) {
                        Text(
                            text = notes?.takeIf { it.isNotBlank() }
                                ?: "No speaker notes recorded on this slide.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }
    }
}
