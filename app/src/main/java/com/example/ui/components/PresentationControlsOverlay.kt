package com.example.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.NavigateBefore
import androidx.compose.material.icons.automirrored.rounded.NavigateNext
import androidx.compose.material.icons.rounded.AspectRatio
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.Fullscreen
import androidx.compose.material.icons.rounded.FullscreenExit
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.LockOpen
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.ScreenRotation
import androidx.compose.material.icons.rounded.Slideshow
import androidx.compose.material.icons.rounded.Timer
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.model.CastConnectionState
import com.example.model.PresentationReaderState
import com.example.model.SlideFitMode
import com.example.ui.theme.AmberContainer
import com.example.ui.theme.CinemaAmber
import com.example.ui.theme.CyanContainer
import com.example.ui.theme.ElectricCyan
import com.example.ui.theme.EmeraldCast
import kotlin.math.roundToInt

@Composable
fun PresentationControlsOverlay(
    visible: Boolean,
    state: PresentationReaderState,
    isCastSdkAvailable: Boolean,
    showSidebar: Boolean,
    isOrientationLockedLandscape: Boolean,
    onBack: () -> Unit,
    onToggleFavorite: () -> Unit,
    onCastUnavailableClick: () -> Unit,
    onToggleSpeakerNotes: () -> Unit,
    onShowSidebar: () -> Unit,
    onOpenFitSheet: () -> Unit,
    onShowDocumentInfo: () -> Unit,
    onPreviousSlide: () -> Unit,
    onNextSlide: () -> Unit,
    onSelectSlide: (Int) -> Unit,
    onToggleSlideshow: () -> Unit,
    onToggleLock: () -> Unit,
    onRotateScreen: () -> Unit,
    onToggleFullscreen: () -> Unit,
    modifier: Modifier = Modifier
) {
    var showMoreMenu by remember { mutableStateOf(false) }

    LaunchedEffect(visible, state.isControlsLocked) {
        if (!visible || state.isControlsLocked) {
            showMoreMenu = false
        }
    }

    Box(modifier = modifier.fillMaxSize()) {
        // Locked controls floating unlock chip
        AnimatedVisibility(
            visible = visible && state.isControlsLocked,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier
                .align(Alignment.BottomStart)
                .padding(16.dp)
        ) {
            Surface(
                color = Color.Black.copy(alpha = 0.78f),
                shape = RoundedCornerShape(50),
                modifier = Modifier
                    .clip(RoundedCornerShape(50))
                    .clickable(onClick = onToggleLock)
                    .testTag("presentation_unlock_button")
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Lock,
                        contentDescription = stringResource(R.string.cd_unlock_controls),
                        tint = CinemaAmber,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = "Unlock",
                        style = MaterialTheme.typography.titleSmall,
                        color = Color.White
                    )
                }
            }
        }

        AnimatedVisibility(
            visible = visible && !state.isControlsLocked,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier.fillMaxSize()
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        Brush.verticalGradient(
                            colors = listOf(
                                Color.Black.copy(alpha = 0.76f),
                                Color.Black.copy(alpha = 0.14f),
                                Color.Black.copy(alpha = 0.82f)
                            )
                        )
                    ),
                verticalArrangement = Arrangement.SpaceBetween
            ) {
                // Top Toolbar (mirrors Video Player: Back, Title, Favorite, Notes, Cast, Restore Sidebar, 3-dots)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .pointerInput(Unit) { detectTapGestures {} }
                        .padding(horizontal = 8.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(
                        onClick = onBack,
                        modifier = Modifier.testTag("presentation_back_button")
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                            contentDescription = stringResource(R.string.cd_back),
                            tint = Color.White
                        )
                    }

                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = state.currentPresentation?.title ?: "Presentation",
                            style = MaterialTheme.typography.titleMedium,
                            color = Color.White,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        val total = state.totalSlides
                        val slideLabel = if (total > 0) {
                            "Slide ${state.currentSlideIndex + 1} of $total"
                        } else {
                            state.currentPresentation?.format?.label ?: "Deck"
                        }
                        val engineLabel = state.documentInfo?.engineName?.let { " • $it" }.orEmpty()
                        Text(
                            text = "$slideLabel$engineLabel",
                            style = MaterialTheme.typography.labelMedium,
                            color = ElectricCyan,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }

                    IconButton(
                        onClick = onToggleFavorite,
                        modifier = Modifier.testTag("presentation_favorite_button")
                    ) {
                        Icon(
                            imageVector = if (state.currentPresentation?.isFavorite == true) {
                                Icons.Rounded.Favorite
                            } else {
                                Icons.Rounded.FavoriteBorder
                            },
                            contentDescription = stringResource(R.string.cd_favorite),
                            tint = if (state.currentPresentation?.isFavorite == true) CinemaAmber else Color.White
                        )
                    }

                    IconButton(
                        onClick = onToggleSpeakerNotes,
                        modifier = Modifier.testTag("presentation_notes_button")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Description,
                            contentDescription = "Toggle speaker notes",
                            tint = if (state.showSpeakerNotes) CinemaAmber else Color.White
                        )
                    }

                    CastActionButton(
                        isCastSdkAvailable = isCastSdkAvailable,
                        isCasting = state.isCasting,
                        onUnavailableClick = onCastUnavailableClick
                    )

                    if (!showSidebar && !state.isFullscreen) {
                        Surface(
                            color = AmberContainer,
                            shape = RoundedCornerShape(50),
                            modifier = Modifier
                                .padding(horizontal = 4.dp)
                                .clip(RoundedCornerShape(50))
                                .clickable(onClick = onShowSidebar)
                                .testTag("restore_presentation_sidebar_pill")
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Slideshow,
                                    contentDescription = "Show slide sidebar",
                                    tint = CinemaAmber,
                                    modifier = Modifier.size(16.dp)
                                )
                                Spacer(modifier = Modifier.width(4.dp))
                                Text(
                                    text = "Slides",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = CinemaAmber
                                )
                            }
                        }
                    }

                    Box {
                        IconButton(
                            onClick = { showMoreMenu = true },
                            modifier = Modifier.testTag("presentation_more_menu_button")
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.MoreVert,
                                contentDescription = stringResource(R.string.cd_more_options),
                                tint = Color.White
                            )
                        }
                        DropdownMenu(
                            expanded = showMoreMenu,
                            onDismissRequest = { showMoreMenu = false }
                        ) {
                            DropdownMenuItem(
                                text = { Text("Fit & Zoom (${state.fitMode.label})") },
                                leadingIcon = {
                                    Icon(Icons.Rounded.AspectRatio, contentDescription = null)
                                },
                                onClick = {
                                    showMoreMenu = false
                                    onOpenFitSheet()
                                },
                                modifier = Modifier.testTag("pres_menu_fit_zoom")
                            )
                            DropdownMenuItem(
                                text = {
                                    Text(
                                        if (state.isSlideshowPlaying) {
                                            "Pause Auto-Advance (${state.slideshowIntervalSeconds}s)"
                                        } else {
                                            "Start Slideshow (${state.slideshowIntervalSeconds}s)"
                                        }
                                    )
                                },
                                leadingIcon = {
                                    Icon(Icons.Rounded.Timer, contentDescription = null)
                                },
                                onClick = {
                                    showMoreMenu = false
                                    onToggleSlideshow()
                                },
                                modifier = Modifier.testTag("pres_menu_slideshow")
                            )
                            DropdownMenuItem(
                                text = { Text("Document Details & Disclosures") },
                                leadingIcon = {
                                    Icon(Icons.Rounded.Info, contentDescription = null)
                                },
                                onClick = {
                                    showMoreMenu = false
                                    onShowDocumentInfo()
                                },
                                modifier = Modifier.testTag("pres_menu_details")
                            )
                        }
                    }
                }

                // Center Transport Row: [PREV SLIDE] [PLAY/PAUSE SLIDESHOW] [NEXT SLIDE]
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 24.dp),
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    val hasPrev = state.currentSlideIndex > 0
                    val hasNext = state.currentSlideIndex < state.totalSlides - 1

                    Surface(
                        color = Color.Black.copy(alpha = 0.62f),
                        shape = CircleShape,
                        modifier = Modifier
                            .size(52.dp)
                            .clip(CircleShape)
                            .clickable(enabled = hasPrev, onClick = onPreviousSlide)
                            .testTag("prev_slide_button")
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Rounded.NavigateBefore,
                                contentDescription = "Previous slide",
                                tint = if (hasPrev) Color.White else Color.White.copy(alpha = 0.35f),
                                modifier = Modifier.size(32.dp)
                            )
                        }
                    }

                    Spacer(modifier = Modifier.width(24.dp))

                    Surface(
                        color = if (state.isSlideshowPlaying) CinemaAmber else ElectricCyan,
                        shape = CircleShape,
                        modifier = Modifier
                            .size(58.dp)
                            .clip(CircleShape)
                            .clickable(enabled = state.totalSlides > 1, onClick = onToggleSlideshow)
                            .testTag("slideshow_toggle_button")
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = if (state.isSlideshowPlaying) {
                                    Icons.Rounded.Pause
                                } else {
                                    Icons.Rounded.PlayArrow
                                },
                                contentDescription = if (state.isSlideshowPlaying) {
                                    "Pause slideshow"
                                } else {
                                    "Start slideshow"
                                },
                                tint = Color.Black,
                                modifier = Modifier.size(32.dp)
                            )
                        }
                    }

                    Spacer(modifier = Modifier.width(24.dp))

                    Surface(
                        color = Color.Black.copy(alpha = 0.62f),
                        shape = CircleShape,
                        modifier = Modifier
                            .size(52.dp)
                            .clip(CircleShape)
                            .clickable(enabled = hasNext, onClick = onNextSlide)
                            .testTag("next_slide_button")
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Rounded.NavigateNext,
                                contentDescription = "Next slide",
                                tint = if (hasNext) Color.White else Color.White.copy(alpha = 0.35f),
                                modifier = Modifier.size(32.dp)
                            )
                        }
                    }
                }

                // Bottom Bar: Slide progress scrubber + Lock, Rotate, Fullscreen
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .pointerInput(Unit) { detectTapGestures {} }
                        .padding(horizontal = 12.dp, vertical = 6.dp)
                ) {
                    val total = state.totalSlides.coerceAtLeast(1)
                    var isDraggingSlider by remember { mutableStateOf(false) }
                    var sliderValue by remember(state.currentSlideIndex) {
                        mutableFloatStateOf(state.currentSlideIndex.toFloat())
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "${(if (isDraggingSlider) sliderValue.roundToInt() else state.currentSlideIndex) + 1} / $total",
                            style = MaterialTheme.typography.labelMedium,
                            color = Color.White,
                            modifier = Modifier.testTag("slide_number_indicator")
                        )
                        Spacer(modifier = Modifier.width(10.dp))
                        Slider(
                            value = if (isDraggingSlider) sliderValue else state.currentSlideIndex.toFloat(),
                            onValueChange = {
                                isDraggingSlider = true
                                sliderValue = it
                            },
                            onValueChangeFinished = {
                                isDraggingSlider = false
                                onSelectSlide(sliderValue.roundToInt())
                            },
                            valueRange = 0f..(total - 1).coerceAtLeast(1).toFloat(),
                            enabled = state.totalSlides > 1,
                            colors = SliderDefaults.colors(
                                thumbColor = CinemaAmber,
                                activeTrackColor = CinemaAmber,
                                inactiveTrackColor = Color.White.copy(alpha = 0.28f)
                            ),
                            modifier = Modifier
                                .weight(1f)
                                .testTag("slide_seek_slider")
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            if (state.isSlideshowPlaying) {
                                Surface(
                                    color = AmberContainer,
                                    shape = RoundedCornerShape(50)
                                ) {
                                    Text(
                                        text = "AUTO • ${state.slideshowIntervalSeconds}s",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = CinemaAmber,
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                                    )
                                }
                            }
                            if (state.castState is CastConnectionState.Connected) {
                                Surface(
                                    color = Color.Black.copy(alpha = 0.6f),
                                    shape = RoundedCornerShape(50)
                                ) {
                                    Text(
                                        text = "TV • ${state.castState.deviceName}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = EmeraldCast,
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                                    )
                                }
                            }
                        }

                        Row(verticalAlignment = Alignment.CenterVertically) {
                            IconButton(
                                onClick = onToggleLock,
                                modifier = Modifier.testTag("presentation_lock_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.LockOpen,
                                    contentDescription = stringResource(R.string.cd_lock_controls),
                                    tint = Color.White
                                )
                            }
                            IconButton(
                                onClick = onRotateScreen,
                                modifier = Modifier.testTag("presentation_rotate_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.ScreenRotation,
                                    contentDescription = stringResource(R.string.cd_rotate_screen),
                                    tint = if (isOrientationLockedLandscape) ElectricCyan else Color.White
                                )
                            }
                            IconButton(
                                onClick = onToggleFullscreen,
                                modifier = Modifier.testTag("presentation_fullscreen_button")
                            ) {
                                Icon(
                                    imageVector = if (state.isFullscreen) {
                                        Icons.Rounded.FullscreenExit
                                    } else {
                                        Icons.Rounded.Fullscreen
                                    },
                                    contentDescription = stringResource(R.string.cd_fullscreen),
                                    tint = if (state.isFullscreen) ElectricCyan else Color.White
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun PresentationPasswordDialog(
    fileName: String,
    isWrongPassword: Boolean,
    onSubmit: (String) -> Unit,
    onCancel: () -> Unit
) {
    var password by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onCancel,
        title = { Text("Password Required") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = "\"$fileName\" is encrypted. Enter its password to open and render slides locally.",
                    style = MaterialTheme.typography.bodyMedium
                )
                if (isWrongPassword) {
                    Text(
                        text = "Incorrect password. Please try again.",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.error
                    )
                }
                OutlinedTextField(
                    value = password,
                    onValueChange = { password = it },
                    label = { Text("Presentation password") },
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("presentation_password_input")
                )
            }
        },
        confirmButton = {
            Button(
                onClick = { onSubmit(password) },
                enabled = password.isNotEmpty(),
                modifier = Modifier.testTag("presentation_password_submit")
            ) {
                Text("Unlock")
            }
        },
        dismissButton = {
            TextButton(onClick = onCancel) {
                Text("Close")
            }
        }
    )
}

@Composable
fun PresentationInfoDialog(
    state: PresentationReaderState,
    onDismiss: () -> Unit
) {
    val item = state.currentPresentation
    val info = state.documentInfo
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(item?.title ?: "Presentation Details") },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text("File: ${item?.fileName.orEmpty()}", style = MaterialTheme.typography.bodyMedium)
                Text(
                    "Format: ${item?.format?.label ?: "Unknown"} • Slides: ${state.totalSlides}",
                    style = MaterialTheme.typography.bodyMedium
                )
                if (info != null) {
                    Text(
                        "Rendering Engine: ${info.engineName}",
                        style = MaterialTheme.typography.bodyMedium,
                        color = ElectricCyan
                    )
                    Text(
                        "Slide Aspect: ${String.format("%.2f", info.aspectRatio)}:1 (${info.slideWidthPt.roundToInt()}×${info.slideHeightPt.roundToInt()} pt)",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    if (info.missingFonts.isNotEmpty()) {
                        HorizontalDivider()
                        Text(
                            "Substituted Missing Fonts (${info.missingFonts.size})",
                            style = MaterialTheme.typography.labelLarge,
                            color = CinemaAmber
                        )
                        Text(
                            info.missingFonts.joinToString(", "),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    if (info.unsupportedNotes.isNotEmpty()) {
                        HorizontalDivider()
                        Text(
                            "Compatibility & Security Notes",
                            style = MaterialTheme.typography.labelLarge,
                            color = ElectricCyan
                        )
                        info.unsupportedNotes.forEach { note ->
                            Text(
                                "• $note",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text("Close")
            }
        }
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SlideFitAndZoomSheet(
    currentFitMode: SlideFitMode,
    currentZoomScale: Float,
    onSelectFitMode: (SlideFitMode) -> Unit,
    onZoomChange: (Float) -> Unit,
    onDismiss: () -> Unit
) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surface
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text("Slide Sizing & Zoom", style = MaterialTheme.typography.titleLarge)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                SlideFitMode.entries.forEach { mode ->
                    FilterChip(
                        selected = currentFitMode == mode,
                        onClick = { onSelectFitMode(mode) },
                        label = { Text(mode.label) },
                        modifier = Modifier.testTag("slide_fit_${mode.name.lowercase()}")
                    )
                }
            }
            Text(
                text = "Zoom: ${String.format("%.2fx", currentZoomScale)}",
                style = MaterialTheme.typography.labelLarge,
                color = ElectricCyan
            )
            Slider(
                value = currentZoomScale,
                onValueChange = onZoomChange,
                valueRange = 1.0f..3.0f,
                modifier = Modifier.fillMaxWidth()
            )
            OutlinedButton(
                onClick = {
                    onSelectFitMode(SlideFitMode.FIT)
                    onZoomChange(1.0f)
                },
                modifier = Modifier.fillMaxWidth()
            ) {
                Text("Reset to Fit Screen")
            }
            Spacer(modifier = Modifier.height(12.dp))
        }
    }
}
