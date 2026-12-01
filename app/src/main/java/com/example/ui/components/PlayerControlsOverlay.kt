package com.example.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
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
import androidx.compose.material.icons.automirrored.rounded.ListAlt
import androidx.compose.material.icons.rounded.AspectRatio
import androidx.compose.material.icons.rounded.Audiotrack
import androidx.compose.material.icons.rounded.CastConnected
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.ClosedCaption
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.Fullscreen
import androidx.compose.material.icons.rounded.FullscreenExit
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.LockOpen
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PictureInPictureAlt
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.ScreenRotation
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.SubtitlesOff
import androidx.compose.material.icons.rounded.UploadFile
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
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
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.media3.common.text.Cue
import com.example.R
import com.example.model.AspectRatioMode
import com.example.model.CastConnectionState
import com.example.model.PlaybackState
import com.example.model.TimeFormatter
import com.example.model.TrackOption
import com.example.model.VideoMetadataInfo
import com.example.ui.theme.CinemaAmber
import com.example.ui.theme.CyanContainer
import com.example.ui.theme.ElectricCyan
import com.example.ui.theme.EmeraldCast

@Composable
fun SubtitleCueOverlay(
    cues: List<Cue>,
    enabled: Boolean,
    modifier: Modifier = Modifier
) {
    if (!enabled || cues.isEmpty()) return
    val text = cues.mapNotNull { it.text?.toString()?.trim() }
        .filter { it.isNotEmpty() }
        .joinToString("\n")
    if (text.isEmpty()) return

    Box(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 24.dp, vertical = 14.dp),
        contentAlignment = Alignment.BottomCenter
    ) {
        Surface(
            color = Color.Black.copy(alpha = 0.72f),
            shape = RoundedCornerShape(6.dp)
        ) {
            Text(
                text = text,
                style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.Medium),
                color = Color.White,
                textAlign = TextAlign.Center,
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
            )
        }
    }
}

@Composable
fun PlayerControlsOverlay(
    visible: Boolean,
    state: PlaybackState,
    isCastSdkAvailable: Boolean,
    showSidebar: Boolean,
    onBack: () -> Unit,
    onToggleFavorite: () -> Unit,
    onCastUnavailableClick: () -> Unit,
    onEnterPip: () -> Unit,
    onShowVideoInfo: () -> Unit,
    onShowSidebar: () -> Unit,
    onToggleLock: () -> Unit,
    onTogglePlayPause: () -> Unit,
    onSeekTo: (Long) -> Unit,
    onPreviousVideo: () -> Unit,
    onNextVideo: () -> Unit,
    onPreviousChapter: () -> Unit,
    onNextChapter: () -> Unit,
    onOpenSpeedSheet: () -> Unit,
    onOpenAudioSheet: () -> Unit,
    onOpenSubtitleSheet: () -> Unit,
    onOpenAspectSheet: () -> Unit,
    onToggleFullscreen: () -> Unit,
    isOrientationLockedLandscape: Boolean = false,
    onRotateScreen: () -> Unit = {},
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
                color = Color.Black.copy(alpha = 0.75f),
                shape = RoundedCornerShape(50),
                modifier = Modifier
                    .clip(RoundedCornerShape(50))
                    .clickable(onClick = onToggleLock)
                    .testTag("unlock_controls_button")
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
                                Color.Black.copy(alpha = 0.20f),
                                Color.Black.copy(alpha = 0.84f)
                            )
                        )
                    ),
                verticalArrangement = Arrangement.SpaceBetween
            ) {
                // Top Overlay Bar
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .pointerInput(Unit) { detectTapGestures {} }
                        .padding(horizontal = 8.dp, vertical = 2.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(
                        onClick = onBack,
                        modifier = Modifier.testTag("player_back_button")
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                            contentDescription = stringResource(R.string.cd_back),
                            tint = Color.White
                        )
                    }

                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = state.currentVideo?.title ?: "No Video Selected",
                            style = MaterialTheme.typography.titleMedium,
                            color = Color.White,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        if (state.isCasting) {
                            val castLabel = when (val cs = state.castState) {
                                is CastConnectionState.Connected -> "Casting to ${cs.deviceName} • Preview muted"
                                is CastConnectionState.Connecting -> "Connecting to ${cs.deviceName}..."
                                else -> "Casting to TV • Preview muted"
                            }
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                                modifier = Modifier.testTag("cast_status_badge")
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.CastConnected,
                                    contentDescription = null,
                                    tint = EmeraldCast,
                                    modifier = Modifier.size(13.dp)
                                )
                                Text(
                                    text = castLabel,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = EmeraldCast,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        } else {
                            state.activeChapter?.let { ch ->
                                Text(
                                    text = "Ch ${ch.orderIndex + 1}: ${ch.title}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = ElectricCyan,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }

                    IconButton(
                        onClick = onToggleFavorite,
                        modifier = Modifier.testTag("player_favorite_button")
                    ) {
                        Icon(
                            imageVector = if (state.currentVideo?.isFavorite == true) {
                                Icons.Rounded.Favorite
                            } else {
                                Icons.Rounded.FavoriteBorder
                            },
                            contentDescription = stringResource(R.string.cd_favorite),
                            tint = if (state.currentVideo?.isFavorite == true) CinemaAmber else Color.White
                        )
                    }

                    CastActionButton(
                        isCastSdkAvailable = isCastSdkAvailable,
                        isCasting = state.isCasting,
                        onUnavailableClick = onCastUnavailableClick
                    )

                    IconButton(
                        onClick = onEnterPip,
                        modifier = Modifier.testTag("player_pip_button")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.PictureInPictureAlt,
                            contentDescription = stringResource(R.string.cd_pip),
                            tint = Color.White
                        )
                    }

                    if (!showSidebar) {
                        IconButton(
                            onClick = onShowSidebar,
                            modifier = Modifier.testTag("show_sidebar_button")
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Rounded.ListAlt,
                                contentDescription = stringResource(R.string.cd_toggle_sidebar),
                                tint = ElectricCyan
                            )
                        }
                    }

                    Box {
                        IconButton(
                            onClick = { showMoreMenu = true },
                            modifier = Modifier.testTag("player_more_menu_button")
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.MoreVert,
                                contentDescription = stringResource(R.string.cd_more_options),
                                tint = Color.White
                            )
                        }

                        DropdownMenu(
                            expanded = showMoreMenu,
                            onDismissRequest = { showMoreMenu = false },
                            modifier = Modifier.testTag("player_more_menu")
                        ) {
                            DropdownMenuItem(
                                text = { Text("Playback speed") },
                                leadingIcon = {
                                    Icon(
                                        imageVector = Icons.Rounded.Speed,
                                        contentDescription = null
                                    )
                                },
                                trailingIcon = {
                                    Text(
                                        text = "${state.playbackSpeed}x",
                                        style = MaterialTheme.typography.labelMedium,
                                        color = ElectricCyan
                                    )
                                },
                                onClick = {
                                    showMoreMenu = false
                                    onOpenSpeedSheet()
                                },
                                modifier = Modifier.testTag("menu_speed_item")
                            )

                            DropdownMenuItem(
                                text = { Text("Audio tracks") },
                                leadingIcon = {
                                    Icon(
                                        imageVector = Icons.Rounded.Audiotrack,
                                        contentDescription = null
                                    )
                                },
                                onClick = {
                                    showMoreMenu = false
                                    onOpenAudioSheet()
                                },
                                modifier = Modifier.testTag("menu_audio_item")
                            )

                            DropdownMenuItem(
                                text = { Text("Subtitles") },
                                leadingIcon = {
                                    Icon(
                                        imageVector = if (state.subtitlesEnabled) {
                                            Icons.Rounded.ClosedCaption
                                        } else {
                                            Icons.Rounded.SubtitlesOff
                                        },
                                        contentDescription = null,
                                        tint = if (state.subtitlesEnabled) {
                                            ElectricCyan
                                        } else {
                                            MaterialTheme.colorScheme.onSurfaceVariant
                                        }
                                    )
                                },
                                trailingIcon = {
                                    Text(
                                        text = if (state.subtitlesEnabled) "On" else "Off",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = if (state.subtitlesEnabled) {
                                            ElectricCyan
                                        } else {
                                            MaterialTheme.colorScheme.onSurfaceVariant
                                        }
                                    )
                                },
                                onClick = {
                                    showMoreMenu = false
                                    onOpenSubtitleSheet()
                                },
                                modifier = Modifier.testTag("menu_subtitles_item")
                            )

                            DropdownMenuItem(
                                text = { Text("Aspect ratio & zoom") },
                                leadingIcon = {
                                    Icon(
                                        imageVector = Icons.Rounded.AspectRatio,
                                        contentDescription = null
                                    )
                                },
                                trailingIcon = {
                                    Text(
                                        text = state.aspectRatioMode.label,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                },
                                onClick = {
                                    showMoreMenu = false
                                    onOpenAspectSheet()
                                },
                                modifier = Modifier.testTag("menu_aspect_item")
                            )

                            HorizontalDivider()

                            DropdownMenuItem(
                                text = { Text("Video details") },
                                leadingIcon = {
                                    Icon(
                                        imageVector = Icons.Rounded.Info,
                                        contentDescription = null
                                    )
                                },
                                onClick = {
                                    showMoreMenu = false
                                    onShowVideoInfo()
                                },
                                modifier = Modifier.testTag("menu_details_item")
                            )
                        }
                    }
                }

                // Center area is now clean/empty (free of transport buttons)
                Spacer(modifier = Modifier.weight(1f))

                // Bottom Scrub Bar & Controls Stack
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .pointerInput(Unit) { detectTapGestures {} }
                        .padding(vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    // 1. Timestamps & Chapter skip buttons
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "${TimeFormatter.formatTimestamp(state.currentPositionMs)} / ${TimeFormatter.formatTimestamp(state.durationMs)}",
                            style = MaterialTheme.typography.labelMedium,
                            color = Color.White
                        )

                        if (state.chapters.isNotEmpty()) {
                            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                TextButton(
                                    onClick = onPreviousChapter,
                                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                                    modifier = Modifier
                                        .defaultMinSize(minWidth = 1.dp, minHeight = 28.dp)
                                        .testTag("previous_chapter_button")
                                ) {
                                    Text("Prev Ch", color = CinemaAmber)
                                }
                                TextButton(
                                    onClick = onNextChapter,
                                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                                    modifier = Modifier
                                        .defaultMinSize(minWidth = 1.dp, minHeight = 28.dp)
                                        .testTag("next_chapter_button")
                                ) {
                                    Text("Next Ch", color = CinemaAmber)
                                }
                            }
                        }
                    }

                    // 2. Seek Bar (ABOVE the main playback buttons)
                    ChapterSeekBar(
                        currentPositionMs = state.currentPositionMs,
                        bufferedPositionMs = state.bufferedPositionMs,
                        durationMs = state.durationMs,
                        chapters = state.chapters,
                        onSeekTo = onSeekTo,
                        modifier = Modifier.padding(horizontal = 16.dp)
                    )

                    // 3. Unified Bottom Control Row: Lock (left), centered [Previous, Play/Pause, Next], Rotate & Fullscreen (right)
                    BoxWithConstraints(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 8.dp, vertical = 2.dp)
                    ) {
                        val canStrictCenter = maxWidth >= 344.dp
                        val centerSpacing = when {
                            maxWidth >= 480.dp -> 20.dp
                            maxWidth >= 380.dp -> 12.dp
                            else -> 4.dp
                        }
                        val playButtonSize = if (maxWidth >= 480.dp) 52.dp else 46.dp
                        val playIconSize = if (maxWidth >= 480.dp) 30.dp else 26.dp

                        val prevEnabled = state.currentPlaylistIndex > 0 || state.currentPositionMs > 5000L
                        val nextEnabled = state.currentPlaylistIndex in 0 until (state.playlist.size - 1)

                        val transportCluster: @Composable () -> Unit = {
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(centerSpacing),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                IconButton(
                                    onClick = onPreviousVideo,
                                    enabled = prevEnabled,
                                    modifier = Modifier.testTag("previous_video_button")
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.SkipPrevious,
                                        contentDescription = stringResource(R.string.cd_previous_video),
                                        tint = if (prevEnabled) Color.White else Color.White.copy(alpha = 0.38f),
                                        modifier = Modifier.size(28.dp)
                                    )
                                }

                                Surface(
                                    color = ElectricCyan,
                                    shape = CircleShape,
                                    modifier = Modifier
                                        .size(playButtonSize)
                                        .clip(CircleShape)
                                        .clickable(onClick = onTogglePlayPause)
                                        .testTag("play_pause_button")
                                ) {
                                    Box(contentAlignment = Alignment.Center) {
                                        Icon(
                                            imageVector = if (state.isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                                            contentDescription = stringResource(R.string.cd_play_pause),
                                            tint = MaterialTheme.colorScheme.onPrimary,
                                            modifier = Modifier.size(playIconSize)
                                        )
                                    }
                                }

                                IconButton(
                                    onClick = onNextVideo,
                                    enabled = nextEnabled,
                                    modifier = Modifier.testTag("next_video_button")
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.SkipNext,
                                        contentDescription = stringResource(R.string.cd_next_video),
                                        tint = if (nextEnabled) Color.White else Color.White.copy(alpha = 0.38f),
                                        modifier = Modifier.size(28.dp)
                                    )
                                }
                            }
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = if (canStrictCenter) Arrangement.Start else Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Box(
                                modifier = if (canStrictCenter) Modifier.weight(1f) else Modifier,
                                contentAlignment = Alignment.CenterStart
                            ) {
                                IconButton(
                                    onClick = onToggleLock,
                                    modifier = Modifier.testTag("lock_controls_button")
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.LockOpen,
                                        contentDescription = stringResource(R.string.cd_lock_controls),
                                        tint = Color.White,
                                        modifier = Modifier.size(20.dp)
                                    )
                                }
                            }

                            transportCluster()

                            Row(
                                modifier = if (canStrictCenter) Modifier.weight(1f) else Modifier,
                                horizontalArrangement = Arrangement.End,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                IconButton(
                                    onClick = onRotateScreen,
                                    modifier = Modifier.testTag("rotate_screen_button")
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.ScreenRotation,
                                        contentDescription = stringResource(R.string.cd_rotate_screen),
                                        tint = if (isOrientationLockedLandscape) ElectricCyan else Color.White,
                                        modifier = Modifier.size(20.dp)
                                    )
                                }

                                IconButton(
                                    onClick = onToggleFullscreen,
                                    modifier = Modifier.testTag("fullscreen_button")
                                ) {
                                    Icon(
                                        imageVector = if (state.isFullscreen) {
                                            Icons.Rounded.FullscreenExit
                                        } else {
                                            Icons.Rounded.Fullscreen
                                        },
                                        contentDescription = stringResource(R.string.cd_fullscreen),
                                        tint = Color.White
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TrackSelectionSheet(
    title: String,
    tracks: List<TrackOption>,
    isSubtitleSheet: Boolean,
    subtitlesEnabled: Boolean,
    externalSubtitleName: String?,
    onSelectTrack: (TrackOption) -> Unit,
    onDisableSubtitles: () -> Unit,
    onPickExternalSubtitle: () -> Unit,
    onDismiss: () -> Unit
) {
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(text = title, style = MaterialTheme.typography.headlineSmall)
            HorizontalDivider()

            if (isSubtitleSheet) {
                OutlinedButton(
                    onClick = {
                        onPickExternalSubtitle()
                        onDismiss()
                    },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Icon(Icons.Rounded.UploadFile, contentDescription = null)
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        externalSubtitleName?.let { "Loaded: $it (Change)" }
                            ?: "Load External Subtitle (.srt / .vtt / .ass)"
                    )
                }

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .clickable {
                            onDisableSubtitles()
                            onDismiss()
                        }
                        .padding(horizontal = 12.dp, vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text("Subtitles Off", style = MaterialTheme.typography.bodyLarge)
                    if (!subtitlesEnabled) {
                        Icon(Icons.Rounded.Check, contentDescription = null, tint = ElectricCyan)
                    }
                }
            }

            if (tracks.isEmpty()) {
                Text(
                    text = if (isSubtitleSheet) "No embedded subtitle tracks in this video." else "No alternate audio tracks detected.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(vertical = 12.dp)
                )
            } else {
                tracks.forEach { track ->
                    val selected = track.isSelected && (!isSubtitleSheet || subtitlesEnabled)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .background(if (selected) CyanContainer else Color.Transparent)
                            .clickable {
                                onSelectTrack(track)
                                onDismiss()
                            }
                            .padding(horizontal = 12.dp, vertical = 14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = track.label,
                            style = MaterialTheme.typography.bodyLarge,
                            color = if (selected) ElectricCyan else MaterialTheme.colorScheme.onSurface
                        )
                        if (selected) {
                            Icon(Icons.Rounded.Check, contentDescription = null, tint = ElectricCyan)
                        }
                    }
                }
            }
            Spacer(modifier = Modifier.height(18.dp))
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PlaybackSpeedAndAspectSheet(
    isSpeedSheet: Boolean,
    currentSpeed: Float,
    currentAspectMode: AspectRatioMode,
    currentZoomScale: Float,
    onSelectSpeed: (Float) -> Unit,
    onSelectAspect: (AspectRatioMode) -> Unit,
    onZoomChange: (Float) -> Unit,
    onDismiss: () -> Unit
) {
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            if (isSpeedSheet) {
                Text("Playback Speed", style = MaterialTheme.typography.headlineSmall)
                val presets = listOf(0.5f, 0.75f, 1.0f, 1.25f, 1.5f, 1.75f, 2.0f)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    presets.forEach { speed ->
                        val active = kotlin.math.abs(currentSpeed - speed) < 0.05f
                        Surface(
                            modifier = Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(10.dp))
                                .clickable {
                                    onSelectSpeed(speed)
                                    onDismiss()
                                },
                            color = if (active) ElectricCyan else MaterialTheme.colorScheme.surfaceVariant,
                            shape = RoundedCornerShape(10.dp)
                        ) {
                            Text(
                                text = "${speed}x",
                                style = MaterialTheme.typography.labelMedium,
                                color = if (active) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface,
                                textAlign = TextAlign.Center,
                                modifier = Modifier.padding(vertical = 12.dp)
                            )
                        }
                    }
                }
            } else {
                Text("Aspect Ratio & Zoom", style = MaterialTheme.typography.headlineSmall)
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    AspectRatioMode.entries.forEach { mode ->
                        val selected = mode == currentAspectMode
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .background(if (selected) CyanContainer else Color.Transparent)
                                .clickable { onSelectAspect(mode) }
                                .padding(horizontal = 12.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = mode.label,
                                color = if (selected) ElectricCyan else MaterialTheme.colorScheme.onSurface
                            )
                            if (selected) {
                                Icon(Icons.Rounded.Check, contentDescription = null, tint = ElectricCyan)
                            }
                        }
                    }
                }

                Text(
                    text = "Zoom: ${String.format("%.2fx", currentZoomScale)}",
                    style = MaterialTheme.typography.labelMedium,
                    color = ElectricCyan
                )
                Slider(
                    value = currentZoomScale,
                    onValueChange = onZoomChange,
                    valueRange = 0.75f..2.5f
                )
            }
            Spacer(modifier = Modifier.height(16.dp))
        }
    }
}

@Composable
fun VideoInfoDialog(
    info: VideoMetadataInfo,
    chapterCount: Int,
    hasEmbeddedChapters: Boolean,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Video Information") },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                InfoRow("Title", info.title.ifBlank { "Unknown" })
                InfoRow("Container", info.containerFormat.ifBlank { info.mimeType.ifBlank { "Unknown" } })
                InfoRow(
                    "Resolution",
                    if (info.width > 0 && info.height > 0) "${info.width} x ${info.height}" else "Unknown"
                )
                InfoRow("Duration", TimeFormatter.formatTimestamp(info.durationMs))
                InfoRow("Video Codec", info.videoCodec.ifBlank { "N/A" })
                InfoRow("Audio Codec", info.audioCodec.ifBlank { "N/A" })
                if (info.frameRate > 0f) {
                    InfoRow("Frame Rate", "${String.format("%.2f", info.frameRate)} fps")
                }
                if (info.sizeBytes > 0L) {
                    val mb = info.sizeBytes / (1024.0 * 1024.0)
                    InfoRow("File Size", String.format("%.1f MB", mb))
                }
                InfoRow(
                    "Chapters",
                    "$chapterCount (${if (hasEmbeddedChapters) "Embedded metadata" else "Manual / None"})"
                )
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text("Close")
            }
        }
    )
}

@Composable
private fun InfoRow(label: String, value: String) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(modifier = Modifier.width(12.dp))
        Text(
            text = value,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.End,
            modifier = Modifier.weight(1f, fill = false)
        )
    }
}
