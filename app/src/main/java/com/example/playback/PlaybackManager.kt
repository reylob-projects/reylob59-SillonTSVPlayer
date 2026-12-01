package com.example.playback

import android.content.ComponentName
import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import androidx.annotation.OptIn
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.Tracks
import androidx.media3.common.text.Cue
import androidx.media3.common.text.CueGroup
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import com.example.cast.CastManager
import com.example.cast.RemotePlaybackSnapshot
import com.example.chapter.ChapterRepository
import com.example.data.local.SettingsDataStore
import com.example.data.repository.VideoRepository
import com.example.display.ExternalDisplayManager
import com.example.model.AspectRatioMode
import com.example.model.CastConnectionState
import com.example.model.Chapter
import com.example.model.PlayerSettings
import com.example.model.TrackOption
import com.example.model.VideoItem
import com.example.model.VideoMetadataInfo
import com.google.common.util.concurrent.ListenableFuture
import com.google.common.util.concurrent.MoreExecutors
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
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlin.math.abs

/**
 * Coordinates Media3 [MediaController] (connected to [PlaybackService]), [ChapterRepository],
 * [CastManager], [ExternalDisplayManager], and [PlaybackStateManager].
 *
 * During Google Cast playback:
 * - Remote TV playback via [CastManager] is authoritative for position, play/pause, speed, and audio.
 * - A dedicated muted [castPreviewPlayer] renders the local phone video preview and subtitles
 *   without requesting audio focus or producing duplicate audio.
 * - Periodic sync keeps the local preview aligned with the TV and restores local playback on disconnect.
 */
@OptIn(UnstableApi::class)
class PlaybackManager(
    private val context: Context,
    private val videoRepository: VideoRepository,
    private val chapterRepository: ChapterRepository,
    private val settingsDataStore: SettingsDataStore,
    val castManager: CastManager,
    val externalDisplayManager: ExternalDisplayManager,
    private val previewPlayerFactory: (() -> Player)? = null
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    val stateManager = PlaybackStateManager()
    val playbackState = stateManager.state

    private val _playerFlow = MutableStateFlow<Player?>(null)
    val playerFlow: StateFlow<Player?> = _playerFlow.asStateFlow()

    private val _subtitleCues = MutableStateFlow<List<Cue>>(emptyList())
    val subtitleCues: StateFlow<List<Cue>> = _subtitleCues.asStateFlow()

    private var controllerFuture: ListenableFuture<MediaController>? = null
    private var mediaController: MediaController? = null
    private var castPreviewPlayer: Player? = null

    private var chapterObserverJob: Job? = null
    private var tickerJob: Job? = null
    private var pendingVideoToPlay: Pair<VideoItem, List<VideoItem>>? = null
    private var pendingChapterSeekMs: Long? = null
    private var lastSavedAtMs: Long = 0L
    private var currentSettings = PlayerSettings()

    private var wasCastingSessionActive = false
    private var lastPreviewSyncSeekAtMs: Long = 0L
    private var castSeekGuardTargetMs: Long = -1L
    private var castSeekGuardUntilMs: Long = 0L
    private var castPlayGuardTarget: Boolean? = null
    private var castPlayGuardUntilMs: Long = 0L
    private var loadedPreviewVideoUri: String? = null
    private var loadedPreviewSubtitleUri: String? = null

    private val playerListener = object : Player.Listener {
        override fun onIsPlayingChanged(isPlaying: Boolean) {
            val player = mediaController ?: return
            if (!playbackState.value.isCasting) {
                stateManager.updatePlaybackStatus(
                    isPlaying = isPlaying,
                    isBuffering = player.playbackState == Player.STATE_BUFFERING,
                    isEnded = player.playbackState == Player.STATE_ENDED
                )
            }
            if (!isPlaying) {
                persistCurrentPosition(force = true)
            }
        }

        override fun onPlaybackStateChanged(playbackStateCode: Int) {
            val player = mediaController ?: return
            if (!playbackState.value.isCasting) {
                stateManager.updatePlaybackStatus(
                    isPlaying = player.isPlaying,
                    isBuffering = playbackStateCode == Player.STATE_BUFFERING,
                    isEnded = playbackStateCode == Player.STATE_ENDED
                )
                stateManager.updatePosition(
                    positionMs = player.currentPosition,
                    durationMs = player.duration.takeIf { it != C.TIME_UNSET } ?: 0L,
                    bufferedMs = player.bufferedPosition
                )
                if (playbackStateCode == Player.STATE_ENDED && currentSettings.autoPlayNext) {
                    nextVideo()
                }
            }
        }

        override fun onTracksChanged(tracks: Tracks) {
            if (!playbackState.value.isCasting) {
                refreshTracksAndVideoInfo(tracks, fromPreviewPlayer = false)
            }
        }

        override fun onCues(cueGroup: CueGroup) {
            if (!playbackState.value.isCasting) {
                _subtitleCues.value = cueGroup.cues
            }
        }

        override fun onPlaybackParametersChanged(playbackParameters: PlaybackParameters) {
            if (!playbackState.value.isCasting) {
                stateManager.updatePlaybackSpeed(playbackParameters.speed)
            }
        }

        override fun onPlayerError(error: PlaybackException) {
            if (!playbackState.value.isCasting) {
                stateManager.setError(error.localizedMessage ?: "Playback error occurred")
            }
        }
    }

    private val previewPlayerListener = object : Player.Listener {
        override fun onTracksChanged(tracks: Tracks) {
            if (playbackState.value.isCasting) {
                refreshTracksAndVideoInfo(tracks, fromPreviewPlayer = true)
            }
        }

        override fun onCues(cueGroup: CueGroup) {
            if (playbackState.value.isCasting) {
                _subtitleCues.value = cueGroup.cues
            }
        }

        override fun onPlayerError(error: PlaybackException) {
            // Keep remote Cast playback authoritative; never abort Cast or set fatal playback error.
            if (playbackState.value.isCasting) {
                stateManager.setPreviewError(
                    "Phone preview paused (${error.localizedMessage ?: "codec error"}) • TV continues playing"
                )
            }
        }
    }

    init {
        scope.launch {
            settingsDataStore.settingsFlow.collectLatest { settings ->
                currentSettings = settings
                externalDisplayManager.setAutoPresentationEnabled(settings.autoUseExternalDisplay)
            }
        }

        scope.launch {
            castManager.castState.collectLatest { castState ->
                val wasCasting = playbackState.value.isCasting
                stateManager.updateCastState(castState)
                val isNowCasting = castState is CastConnectionState.Connected ||
                    castState is CastConnectionState.Connecting
                if (wasCasting && !isNowCasting && wasCastingSessionActive) {
                    handleCastDisconnected(
                        lastRemotePosMs = playbackState.value.currentPositionMs,
                        wasRemotePlaying = playbackState.value.isPlaying
                    )
                }
            }
        }

        scope.launch {
            externalDisplayManager.displayState.collectLatest { displayState ->
                stateManager.updateExternalDisplayState(displayState)
            }
        }

        castManager.onSessionConnected = {
            handleCastConnected()
        }
        castManager.onSessionDisconnected = { remotePosMs, wasRemotePlaying ->
            handleCastDisconnected(remotePosMs, wasRemotePlaying)
        }
    }

    fun onActivityStart() {
        castManager.initialize()
        if (playbackState.value.currentVideo != null || pendingVideoToPlay != null) {
            connect()
        }
    }

    fun connect() {
        castManager.initialize()
        if (controllerFuture != null) return

        val token = SessionToken(context, ComponentName(context, PlaybackService::class.java))
        val future = MediaController.Builder(context, token).buildAsync()
        controllerFuture = future
        future.addListener({
            try {
                val controller = future.get()
                mediaController = controller
                controller.addListener(playerListener)
                if (playbackState.value.isCasting) {
                    controller.pause()
                    val preview = castPreviewPlayer ?: playbackState.value.currentVideo?.let { video ->
                        prepareCastPreviewPlayer(
                            video = video,
                            startPosMs = playbackState.value.currentPositionMs,
                            autoPlay = playbackState.value.isPlaying,
                            speed = playbackState.value.playbackSpeed
                        )
                    }
                    _playerFlow.value = preview ?: controller
                } else {
                    _playerFlow.value = controller
                    externalDisplayManager.attachPlayer(controller)
                }
                startPositionTicker()

                pendingVideoToPlay?.let { (video, playlist) ->
                    pendingVideoToPlay = null
                    openVideo(video, playlist)
                }
            } catch (e: Exception) {
                stateManager.setError("Failed to connect media service: ${e.localizedMessage}")
            }
        }, MoreExecutors.directExecutor())
    }

    fun disconnect() {
        persistCurrentPosition(force = true)
        tickerJob?.cancel()
        tickerJob = null
        externalDisplayManager.attachPlayer(null)
        releaseCastPreviewPlayer()
        mediaController?.removeListener(playerListener)
        mediaController = null
        _playerFlow.value = null
        controllerFuture?.let { MediaController.releaseFuture(it) }
        controllerFuture = null
    }

    fun openVideo(video: VideoItem, playlist: List<VideoItem> = listOf(video)) {
        val isNewVideo = playbackState.value.currentVideo?.uri != video.uri
        if (isNewVideo) {
            pendingChapterSeekMs = null
        }
        stateManager.setVideoAndPlaylist(video, playlist)
        _subtitleCues.value = emptyList()

        // Immediately load embedded & manual chapters
        observeAndLoadChapters(video)

        val controller = mediaController
        if (controller == null && !playbackState.value.isCasting) {
            pendingVideoToPlay = video to playlist
            connect()
            return
        }

        scope.launch {
            val latestSettings = settingsDataStore.settingsFlow.first()
            currentSettings = latestSettings
            val freshRecord = videoRepository.getVideoByUri(video.uri) ?: video
            val pendingChapterStart = pendingChapterSeekMs
            pendingChapterSeekMs = null

            val startPos = pendingChapterStart ?: if (latestSettings.rememberPlaybackPosition &&
                freshRecord.lastPositionMs > 2000L &&
                (freshRecord.durationMs <= 0L || freshRecord.lastPositionMs < freshRecord.durationMs - 5000L)
            ) {
                freshRecord.lastPositionMs
            } else {
                0L
            }

            if (playbackState.value.isCasting) {
                wasCastingSessionActive = true
                controller?.pause()
                val speed = latestSettings.defaultPlaybackSpeed
                castManager.loadMediaToCast(freshRecord, startPos, autoPlay = true)
                if (speed != 1.0f) {
                    castManager.setPlaybackSpeed(speed)
                }
                val preview = prepareCastPreviewPlayer(
                    video = freshRecord,
                    startPosMs = startPos,
                    autoPlay = true,
                    speed = speed
                )
                _playerFlow.value = preview
                setCastSeekGuard(startPos)
                setCastPlayGuard(true)
                stateManager.updatePlaybackSpeed(speed)
                stateManager.updatePosition(startPos, freshRecord.durationMs)
                stateManager.updatePlaybackStatus(isPlaying = true, isBuffering = false, isEnded = false)
                startPositionTicker()
            } else if (controller != null) {
                val mediaItem = buildMediaItem(freshRecord, freshRecord.externalSubtitleUri)
                controller.setMediaItem(mediaItem, startPos)
                controller.setPlaybackSpeed(latestSettings.defaultPlaybackSpeed)
                controller.prepare()
                controller.play()
                _playerFlow.value = controller
                externalDisplayManager.attachPlayer(controller)
                stateManager.updatePosition(startPos, freshRecord.durationMs)
                stateManager.updatePlaybackStatus(isPlaying = true, isBuffering = false, isEnded = false)
            }
            videoRepository.updatePlaybackProgress(freshRecord.uri, startPos, freshRecord.durationMs)
        }
    }

    private fun observeAndLoadChapters(video: VideoItem) {
        chapterObserverJob?.cancel()
        chapterObserverJob = scope.launch {
            launch {
                chapterRepository.loadChaptersForVideo(video.uri, video.durationMs)
            }
            chapterRepository.observeChapters(video.uri, video.durationMs)
                .collectLatest { (chapters, hasEmbedded) ->
                    stateManager.updateChapters(chapters, hasEmbedded)
                }
        }
    }

    fun togglePlayPause() {
        if (playbackState.value.isCasting) {
            val current = playbackState.value
            val nextPlaying = !current.isPlaying
            if (nextPlaying) {
                if (current.isEnded) {
                    castManager.seekTo(0L)
                    castPreviewPlayer?.seekTo(0L)
                    setCastSeekGuard(0L)
                    stateManager.updatePosition(0L, current.durationMs)
                }
                castManager.play()
                castPreviewPlayer?.play()
            } else {
                castManager.pause()
                castPreviewPlayer?.pause()
            }
            setCastPlayGuard(nextPlaying)
            stateManager.updatePlaybackStatus(
                isPlaying = nextPlaying,
                isBuffering = false,
                isEnded = false
            )
            return
        }

        val controller = mediaController ?: return
        if (controller.playbackState == Player.STATE_ENDED) {
            controller.seekTo(0L)
            controller.play()
        } else if (controller.isPlaying) {
            controller.pause()
        } else {
            controller.play()
        }
    }

    fun seekTo(positionMs: Long) {
        val duration = playbackState.value.durationMs
        val clamped = if (duration > 0L) positionMs.coerceIn(0L, duration) else positionMs.coerceAtLeast(0L)

        if (playbackState.value.isCasting) {
            castManager.seekTo(clamped)
            castPreviewPlayer?.let { preview ->
                if (preview.playbackState != Player.STATE_IDLE) {
                    preview.seekTo(clamped)
                    lastPreviewSyncSeekAtMs = System.currentTimeMillis()
                }
            }
            setCastSeekGuard(clamped)
            stateManager.updatePosition(clamped, duration)
            return
        }

        val controller = mediaController ?: return
        controller.seekTo(clamped)
        stateManager.updatePosition(clamped, duration)
    }

    fun seekBy(deltaMs: Long) {
        seekTo(playbackState.value.currentPositionMs + deltaMs)
    }

    /**
     * One-tap chapter / bookmark jump:
     * - Immediately seeks to the chapter or bookmark start time
     * - Starts/resumes playback instantaneously even if paused or ended
     * - Updates active chapter indicator immediately
     * - Works seamlessly both locally and while casting to TV
     */
    fun selectChapter(chapter: Chapter) {
        val targetMs = chapter.startTimeMs.coerceAtLeast(0L)

        if (playbackState.value.isCasting) {
            castManager.seekTo(targetMs)
            castManager.play()
            castPreviewPlayer?.let { preview ->
                if (preview.playbackState == Player.STATE_IDLE) {
                    preview.prepare()
                }
                preview.seekTo(targetMs)
                preview.play()
                lastPreviewSyncSeekAtMs = System.currentTimeMillis()
            }
            setCastSeekGuard(targetMs)
            setCastPlayGuard(true)
            stateManager.updatePosition(targetMs, playbackState.value.durationMs)
            stateManager.updatePlaybackStatus(
                isPlaying = true,
                isBuffering = false,
                isEnded = false
            )
            return
        }

        val controller = mediaController
        if (controller == null) {
            pendingChapterSeekMs = targetMs
            stateManager.updatePosition(targetMs, playbackState.value.durationMs)
            stateManager.updatePlaybackStatus(
                isPlaying = true,
                isBuffering = true,
                isEnded = false
            )
            if (playbackState.value.currentVideo != null) {
                connect()
            }
            return
        }

        if (controller.playbackState == Player.STATE_IDLE) {
            controller.prepare()
        }
        controller.seekTo(targetMs)
        controller.play()
        stateManager.updatePosition(targetMs, playbackState.value.durationMs)
        stateManager.updatePlaybackStatus(
            isPlaying = true,
            isBuffering = controller.playbackState == Player.STATE_BUFFERING,
            isEnded = false
        )
    }

    fun nextChapter() {
        val state = playbackState.value
        val next = state.chapters.getOrNull(state.activeChapterIndex + 1)
            ?: state.chapters.firstOrNull { it.startTimeMs > state.currentPositionMs + 500L }
            ?: return
        selectChapter(next)
    }

    fun previousChapter() {
        val state = playbackState.value
        val current = state.activeChapter
        val target = if (current != null && state.currentPositionMs - current.startTimeMs > 3000L) {
            current
        } else {
            state.chapters.getOrNull((state.activeChapterIndex - 1).coerceAtLeast(0))
        } ?: return
        selectChapter(target)
    }

    fun nextVideo() {
        val state = playbackState.value
        val next = state.playlist.getOrNull(state.currentPlaylistIndex + 1) ?: return
        openVideo(next, state.playlist)
    }

    fun previousVideo() {
        val state = playbackState.value
        if (state.currentPositionMs > 5000L) {
            seekTo(0L)
            return
        }
        val prev = state.playlist.getOrNull(state.currentPlaylistIndex - 1) ?: return
        openVideo(prev, state.playlist)
    }

    fun setPlaybackSpeed(speed: Float) {
        val safeSpeed = speed.coerceIn(0.25f, 3.0f)
        if (playbackState.value.isCasting) {
            castManager.setPlaybackSpeed(safeSpeed)
            castPreviewPlayer?.setPlaybackSpeed(safeSpeed)
        } else {
            mediaController?.setPlaybackSpeed(safeSpeed)
        }
        stateManager.updatePlaybackSpeed(safeSpeed)
    }

    fun setAspectRatioMode(mode: AspectRatioMode) {
        stateManager.updateAspectRatio(mode)
    }

    fun cycleAspectRatioMode() {
        val modes = AspectRatioMode.entries
        val next = modes[(modes.indexOf(playbackState.value.aspectRatioMode) + 1) % modes.size]
        stateManager.updateAspectRatio(next)
    }

    fun setZoomScale(scale: Float) {
        stateManager.updateZoomScale(scale)
    }

    fun toggleControlsLocked() {
        stateManager.setControlsLocked(!playbackState.value.isControlsLocked)
    }

    fun setFullscreen(fullscreen: Boolean) {
        stateManager.setFullscreen(fullscreen)
    }

    fun setInPictureInPicture(inPip: Boolean) {
        stateManager.setInPictureInPicture(inPip)
    }

    fun selectTrack(option: TrackOption) {
        if (playbackState.value.isCasting) {
            if (!option.isAudio) {
                castPreviewPlayer?.let { preview ->
                    val group = preview.currentTracks.groups.getOrNull(option.groupIndex)
                    if (group != null) {
                        preview.trackSelectionParameters = preview.trackSelectionParameters.buildUpon()
                            .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false)
                            .setOverrideForType(TrackSelectionOverride(group.mediaTrackGroup, option.trackIndex))
                            .build()
                    }
                }
                // Re-enable external subtitle track on Cast receiver if present
                if (playbackState.value.externalSubtitleName != null) {
                    castManager.setActiveTrackIds(longArrayOf(1L))
                }
            }
            mediaController?.let { controller ->
                val group = controller.currentTracks.groups.getOrNull(option.groupIndex)
                if (group != null) {
                    val trackType = if (option.isAudio) C.TRACK_TYPE_AUDIO else C.TRACK_TYPE_TEXT
                    controller.trackSelectionParameters = controller.trackSelectionParameters.buildUpon()
                        .setTrackTypeDisabled(trackType, false)
                        .setOverrideForType(TrackSelectionOverride(group.mediaTrackGroup, option.trackIndex))
                        .build()
                }
            }
            stateManager.updateTrackSelection(
                selectedId = option.id,
                isAudio = option.isAudio,
                subtitlesEnabled = if (!option.isAudio) true else playbackState.value.subtitlesEnabled
            )
            return
        }

        val controller = mediaController ?: return
        val group = controller.currentTracks.groups.getOrNull(option.groupIndex) ?: return
        val trackType = if (option.isAudio) C.TRACK_TYPE_AUDIO else C.TRACK_TYPE_TEXT
        val builder = controller.trackSelectionParameters.buildUpon()
            .setTrackTypeDisabled(trackType, false)
            .setOverrideForType(TrackSelectionOverride(group.mediaTrackGroup, option.trackIndex))
        controller.trackSelectionParameters = builder.build()
    }

    fun disableSubtitles() {
        if (playbackState.value.isCasting) {
            castPreviewPlayer?.let { preview ->
                preview.trackSelectionParameters = preview.trackSelectionParameters.buildUpon()
                    .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true)
                    .build()
            }
            mediaController?.let { controller ->
                controller.trackSelectionParameters = controller.trackSelectionParameters.buildUpon()
                    .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true)
                    .build()
            }
            _subtitleCues.value = emptyList()
            castManager.setActiveTrackIds(longArrayOf())
            stateManager.updateTrackSelection(
                selectedId = null,
                isAudio = false,
                subtitlesEnabled = false
            )
            return
        }

        val controller = mediaController ?: return
        controller.trackSelectionParameters = controller.trackSelectionParameters.buildUpon()
            .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true)
            .build()
    }

    fun loadExternalSubtitle(subtitleUri: Uri) {
        val video = playbackState.value.currentVideo ?: return
        val subName = queryFileName(subtitleUri)

        scope.launch {
            videoRepository.setExternalSubtitle(video.uri, subtitleUri.toString())
            val updated = video.copy(externalSubtitleUri = subtitleUri.toString())
            stateManager.setExternalSubtitleName(subName)
            stateManager.setVideoAndPlaylistKeepPosition(updated)

            if (playbackState.value.isCasting) {
                val pos = playbackState.value.currentPositionMs
                val wasPlaying = playbackState.value.isPlaying
                val speed = playbackState.value.playbackSpeed
                castManager.loadMediaToCast(updated, pos, wasPlaying)
                if (speed != 1.0f) castManager.setPlaybackSpeed(speed)
                loadedPreviewSubtitleUri = null
                val preview = prepareCastPreviewPlayer(updated, pos, autoPlay = wasPlaying, speed = speed)
                preview.trackSelectionParameters = preview.trackSelectionParameters.buildUpon()
                    .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false)
                    .build()
                _playerFlow.value = preview
            } else {
                val controller = mediaController ?: return@launch
                val position = controller.currentPosition
                val wasPlaying = controller.isPlaying
                val mediaItem = buildMediaItem(updated, subtitleUri.toString())
                controller.setMediaItem(mediaItem, position)
                controller.trackSelectionParameters = controller.trackSelectionParameters.buildUpon()
                    .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false)
                    .build()
                controller.prepare()
                controller.playWhenReady = wasPlaying
            }
        }
    }

    fun addManualChapter(title: String, timestampMs: Long = playbackState.value.currentPositionMs) {
        val video = playbackState.value.currentVideo ?: return
        scope.launch {
            chapterRepository.addManualChapter(
                videoUri = video.uri,
                title = title,
                startTimeMs = timestampMs,
                durationMs = playbackState.value.durationMs
            )
        }
    }

    fun deleteManualChapter(chapterId: String) {
        val video = playbackState.value.currentVideo ?: return
        scope.launch {
            chapterRepository.deleteManualChapter(video.uri, chapterId)
        }
    }

    fun toggleFavorite() {
        val video = playbackState.value.currentVideo ?: return
        scope.launch {
            videoRepository.toggleFavorite(video.uri)
            stateManager.updateFavorite(!video.isFavorite)
        }
    }

    fun handleCastConnected() {
        wasCastingSessionActive = true
        val video = playbackState.value.currentVideo ?: return
        val controller = mediaController
        val currentPos = controller?.currentPosition?.coerceAtLeast(0L)
            ?: playbackState.value.currentPositionMs
        val wasPlaying = controller?.isPlaying ?: playbackState.value.isPlaying
        val speed = playbackState.value.playbackSpeed

        controller?.pause()
        castManager.loadMediaToCast(video, currentPos, wasPlaying)
        if (speed != 1.0f) {
            castManager.setPlaybackSpeed(speed)
        }

        val preview = prepareCastPreviewPlayer(
            video = video,
            startPosMs = currentPos,
            autoPlay = wasPlaying,
            speed = speed
        )
        _playerFlow.value = preview
        setCastSeekGuard(currentPos)
        setCastPlayGuard(wasPlaying)
        stateManager.updatePosition(currentPos, playbackState.value.durationMs)
        stateManager.updatePlaybackStatus(isPlaying = wasPlaying, isBuffering = false, isEnded = false)
        startPositionTicker()
    }

    fun handleCastDisconnected(lastRemotePosMs: Long, wasRemotePlaying: Boolean = false) {
        if (!wasCastingSessionActive && castPreviewPlayer == null) return
        wasCastingSessionActive = false
        clearCastGuards()
        releaseCastPreviewPlayer()
        stateManager.setPreviewError(null)

        val controller = mediaController
        _playerFlow.value = controller
        externalDisplayManager.attachPlayer(controller)

        val video = playbackState.value.currentVideo ?: return
        if (controller == null) return

        val pos = if (lastRemotePosMs > 0L) lastRemotePosMs else playbackState.value.currentPositionMs
        val shouldPlay = wasRemotePlaying || playbackState.value.isPlaying
        val speed = playbackState.value.playbackSpeed

        val sameMediaAlreadyLoaded = controller.currentMediaItem?.mediaId == video.uri &&
            controller.playbackState != Player.STATE_IDLE
        if (sameMediaAlreadyLoaded) {
            controller.seekTo(pos)
        } else {
            val mediaItem = buildMediaItem(video, video.externalSubtitleUri)
            controller.setMediaItem(mediaItem, pos)
            controller.prepare()
        }
        controller.setPlaybackSpeed(speed)
        controller.playWhenReady = shouldPlay
        if (shouldPlay) {
            controller.play()
        } else {
            controller.pause()
        }
        stateManager.updatePosition(pos, playbackState.value.durationMs)
        stateManager.updatePlaybackStatus(isPlaying = shouldPlay, isBuffering = false, isEnded = false)
    }

    /**
     * Synchronizes [PlaybackState] and the muted local [castPreviewPlayer] with the authoritative
     * remote TV snapshot. Invoked periodically by [startPositionTicker] and testable directly.
     */
    internal fun syncWithRemoteSnapshot(snapshot: RemotePlaybackSnapshot, nowMs: Long = System.currentTimeMillis()) {
        val state = playbackState.value
        if (!state.isCasting) return

        val effectivePos = if (nowMs < castSeekGuardUntilMs && castSeekGuardTargetMs >= 0L) {
            if (abs(snapshot.positionMs - castSeekGuardTargetMs) <= 1500L) {
                castSeekGuardTargetMs = -1L
                castSeekGuardUntilMs = 0L
                snapshot.positionMs
            } else {
                castSeekGuardTargetMs
            }
        } else {
            castSeekGuardTargetMs = -1L
            snapshot.positionMs
        }

        val playGuard = castPlayGuardTarget
        val effectivePlaying = if (nowMs < castPlayGuardUntilMs && playGuard != null) {
            if (snapshot.isPlaying == playGuard) {
                castPlayGuardTarget = null
                castPlayGuardUntilMs = 0L
                snapshot.isPlaying
            } else {
                playGuard
            }
        } else {
            castPlayGuardTarget = null
            snapshot.isPlaying
        }

        val resolvedDuration = if (snapshot.durationMs > 0L) snapshot.durationMs else state.durationMs
        stateManager.updatePosition(effectivePos, resolvedDuration)
        stateManager.updatePlaybackStatus(
            isPlaying = effectivePlaying,
            isBuffering = snapshot.isBuffering,
            isEnded = snapshot.isEnded
        )

        val preview = castPreviewPlayer
        if (preview != null) {
            // Defensively enforce zero volume on local preview
            if (preview.volume != 0f) {
                preview.volume = 0f
            }
            if (abs(preview.playbackParameters.speed - state.playbackSpeed) > 0.01f) {
                preview.setPlaybackSpeed(state.playbackSpeed)
            }

            if (snapshot.isBuffering || snapshot.isEnded) {
                if (preview.playWhenReady) {
                    preview.pause()
                }
            } else {
                if (effectivePlaying && !preview.playWhenReady) {
                    preview.play()
                } else if (!effectivePlaying && preview.playWhenReady) {
                    preview.pause()
                }
            }

            val drift = abs(preview.currentPosition - effectivePos)
            val driftThreshold = if (effectivePlaying) 1200L else 500L
            if (drift > driftThreshold &&
                nowMs - lastPreviewSyncSeekAtMs > 1000L &&
                preview.playbackState != Player.STATE_IDLE
            ) {
                preview.seekTo(effectivePos)
                lastPreviewSyncSeekAtMs = nowMs
            }
        }

        if (effectivePlaying) {
            persistCurrentPosition(force = false)
        }

        if (snapshot.isEnded && currentSettings.autoPlayNext) {
            nextVideo()
        }
    }

    private fun prepareCastPreviewPlayer(
        video: VideoItem,
        startPosMs: Long,
        autoPlay: Boolean,
        speed: Float
    ): Player {
        val preview = ensureCastPreviewPlayer()
        stateManager.setPreviewError(null)
        preview.volume = 0f
        preview.trackSelectionParameters = preview.trackSelectionParameters.buildUpon()
            .setTrackTypeDisabled(C.TRACK_TYPE_AUDIO, true)
            .build()

        val needsReload = loadedPreviewVideoUri != video.uri ||
            loadedPreviewSubtitleUri != video.externalSubtitleUri ||
            preview.playbackState == Player.STATE_IDLE

        if (needsReload) {
            loadedPreviewVideoUri = video.uri
            loadedPreviewSubtitleUri = video.externalSubtitleUri
            val mediaItem = buildMediaItem(video, video.externalSubtitleUri)
            preview.setMediaItem(mediaItem, startPosMs.coerceAtLeast(0L))
            preview.prepare()
        } else {
            preview.seekTo(startPosMs.coerceAtLeast(0L))
        }
        preview.setPlaybackSpeed(speed)
        preview.playWhenReady = autoPlay
        if (autoPlay) {
            preview.play()
        } else {
            preview.pause()
        }
        lastPreviewSyncSeekAtMs = System.currentTimeMillis()
        return preview
    }

    private fun ensureCastPreviewPlayer(): Player {
        castPreviewPlayer?.let { return it }
        val created = previewPlayerFactory?.invoke() ?: ExoPlayer.Builder(context.applicationContext)
            .setAudioAttributes(AudioAttributes.DEFAULT, /* handleAudioFocus= */ false)
            .setHandleAudioBecomingNoisy(false)
            .build()
        created.volume = 0f
        created.trackSelectionParameters = created.trackSelectionParameters.buildUpon()
            .setTrackTypeDisabled(C.TRACK_TYPE_AUDIO, true)
            .build()
        created.addListener(previewPlayerListener)
        castPreviewPlayer = created
        return created
    }

    private fun releaseCastPreviewPlayer() {
        castPreviewPlayer?.let { preview ->
            runCatching {
                preview.removeListener(previewPlayerListener)
                preview.stop()
                preview.release()
            }
        }
        castPreviewPlayer = null
        loadedPreviewVideoUri = null
        loadedPreviewSubtitleUri = null
    }

    private fun setCastSeekGuard(targetMs: Long) {
        castSeekGuardTargetMs = targetMs.coerceAtLeast(0L)
        castSeekGuardUntilMs = System.currentTimeMillis() + 1500L
    }

    private fun setCastPlayGuard(targetPlaying: Boolean) {
        castPlayGuardTarget = targetPlaying
        castPlayGuardUntilMs = System.currentTimeMillis() + 1500L
    }

    private fun clearCastGuards() {
        castSeekGuardTargetMs = -1L
        castSeekGuardUntilMs = 0L
        castPlayGuardTarget = null
        castPlayGuardUntilMs = 0L
    }

    private fun startPositionTicker() {
        if (tickerJob?.isActive == true) return
        tickerJob = scope.launch {
            while (isActive) {
                val state = playbackState.value
                if (state.isCasting) {
                    val snapshot = castManager.getRemotePlaybackSnapshot()
                    if (snapshot != null) {
                        syncWithRemoteSnapshot(snapshot)
                    }
                } else {
                    val controller = mediaController
                    if (controller != null && controller.mediaItemCount > 0) {
                        val pos = controller.currentPosition.coerceAtLeast(0L)
                        val dur = controller.duration.takeIf { it != C.TIME_UNSET } ?: state.durationMs
                        val buf = controller.bufferedPosition.coerceAtLeast(pos)
                        stateManager.updatePosition(pos, dur, buf)
                        if (controller.isPlaying) {
                            persistCurrentPosition(force = false)
                        }
                    }
                }
                delay(250L)
            }
        }
    }

    private fun persistCurrentPosition(force: Boolean) {
        val video = playbackState.value.currentVideo ?: return
        val now = System.currentTimeMillis()
        if (!force && now - lastSavedAtMs < 3000L) return
        lastSavedAtMs = now
        val pos = playbackState.value.currentPositionMs
        val dur = playbackState.value.durationMs
        scope.launch {
            videoRepository.updatePlaybackProgress(video.uri, pos, dur)
        }
    }

    private fun refreshTracksAndVideoInfo(tracks: Tracks, fromPreviewPlayer: Boolean) {
        val audio = mutableListOf<TrackOption>()
        val subs = mutableListOf<TrackOption>()
        var width = playbackState.value.videoInfo.width
        var height = playbackState.value.videoInfo.height
        var videoCodec = ""
        var audioCodec = ""
        var frameRate = 0f
        var bitrate = 0

        val previousSelectedAudioId = playbackState.value.audioTracks.firstOrNull { it.isSelected }?.id

        tracks.groups.forEachIndexed { groupIdx, group ->
            for (trackIdx in 0 until group.length) {
                val format = group.getTrackFormat(trackIdx)
                val isSelected = group.isTrackSelected(trackIdx)
                when (group.type) {
                    C.TRACK_TYPE_VIDEO -> {
                        if (isSelected || width == 0) {
                            if (format.width > 0) width = format.width
                            if (format.height > 0) height = format.height
                            if (format.frameRate > 0f) frameRate = format.frameRate
                            if (format.bitrate > 0) bitrate = format.bitrate
                            videoCodec = format.codecs ?: format.sampleMimeType.orEmpty()
                        }
                    }
                    C.TRACK_TYPE_AUDIO -> {
                        val trackId = "a_${groupIdx}_$trackIdx"
                        val effectiveSelected = if (fromPreviewPlayer) {
                            if (previousSelectedAudioId != null) trackId == previousSelectedAudioId else audio.isEmpty()
                        } else {
                            isSelected
                        }
                        if (effectiveSelected && audioCodec.isBlank()) {
                            audioCodec = format.codecs ?: format.sampleMimeType.orEmpty()
                        }
                        val label = buildTrackLabel(
                            rawLabel = format.label,
                            lang = format.language,
                            fallback = "Audio ${audio.size + 1}",
                            codec = format.sampleMimeType
                        )
                        audio.add(
                            TrackOption(
                                id = trackId,
                                groupIndex = groupIdx,
                                trackIndex = trackIdx,
                                label = label,
                                language = format.language,
                                isSelected = effectiveSelected,
                                isAudio = true
                            )
                        )
                    }
                    C.TRACK_TYPE_TEXT -> {
                        val label = buildTrackLabel(
                            rawLabel = format.label,
                            lang = format.language,
                            fallback = "Subtitle ${subs.size + 1}",
                            codec = format.sampleMimeType
                        )
                        subs.add(
                            TrackOption(
                                id = "s_${groupIdx}_$trackIdx",
                                groupIndex = groupIdx,
                                trackIndex = trackIdx,
                                label = label,
                                language = format.language,
                                isSelected = isSelected,
                                isAudio = false
                            )
                        )
                    }
                }
            }
        }

        val activePlayer = if (fromPreviewPlayer) castPreviewPlayer else mediaController
        val subsDisabled = activePlayer?.trackSelectionParameters?.disabledTrackTypes
            ?.contains(C.TRACK_TYPE_TEXT) == true

        stateManager.updateTracks(audio, subs, !subsDisabled)

        val video = playbackState.value.currentVideo
        val durationMs = activePlayer?.duration?.takeIf { it != C.TIME_UNSET }
            ?: playbackState.value.durationMs
        if (video != null) {
            stateManager.updateVideoMetadataInfo(
                VideoMetadataInfo(
                    title = video.title,
                    mimeType = video.mimeType.orEmpty(),
                    containerFormat = video.title.substringAfterLast('.', "").uppercase(),
                    videoCodec = videoCodec,
                    audioCodec = audioCodec,
                    width = width,
                    height = height,
                    frameRate = frameRate,
                    bitrateBps = bitrate,
                    durationMs = durationMs,
                    sizeBytes = video.sizeBytes,
                    uri = video.uri
                )
            )
            if (width > 0 && height > 0) {
                scope.launch {
                    videoRepository.updateVideoSpecs(video.uri, width, height, durationMs)
                }
            }
        }
    }

    private fun buildTrackLabel(
        rawLabel: String?,
        lang: String?,
        fallback: String,
        codec: String?
    ): String {
        val parts = listOfNotNull(
            rawLabel?.takeIf { it.isNotBlank() },
            lang?.takeIf { it.isNotBlank() && it != "und" }?.uppercase()
        ).distinct()
        val base = if (parts.isNotEmpty()) parts.joinToString(" • ") else fallback
        val shortCodec = codec?.substringAfterLast('/')?.uppercase()
        return if (!shortCodec.isNullOrBlank()) "$base ($shortCodec)" else base
    }

    private fun buildMediaItem(video: VideoItem, externalSubtitleUri: String?): MediaItem {
        val builder = MediaItem.Builder()
            .setMediaId(video.uri)
            .setUri(video.uri)
            .setMediaMetadata(
                MediaMetadata.Builder()
                    .setTitle(video.title)
                    .setSubtitle(video.folderName)
                    .build()
            )
        if (!externalSubtitleUri.isNullOrBlank()) {
            val subUri = Uri.parse(externalSubtitleUri)
            val subMime = inferSubtitleMimeType(subUri)
            val subConfig = MediaItem.SubtitleConfiguration.Builder(subUri)
                .setMimeType(subMime)
                .setSelectionFlags(C.SELECTION_FLAG_DEFAULT)
                .setLabel(queryFileName(subUri))
                .build()
            builder.setSubtitleConfigurations(listOf(subConfig))
        }
        return builder.build()
    }

    private fun inferSubtitleMimeType(uri: Uri): String {
        val name = queryFileName(uri).lowercase()
        return when {
            name.endsWith(".vtt") -> MimeTypes.TEXT_VTT
            name.endsWith(".ass") || name.endsWith(".ssa") -> MimeTypes.TEXT_SSA
            name.endsWith(".ttml") || name.endsWith(".dfxp") -> MimeTypes.APPLICATION_TTML
            else -> MimeTypes.APPLICATION_SUBRIP
        }
    }

    private fun queryFileName(uri: Uri): String {
        return try {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
                ?.use { c ->
                    if (c.moveToFirst()) {
                        val idx = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                        if (idx >= 0) return c.getString(idx) ?: "Subtitles"
                    }
                }
            uri.lastPathSegment?.substringAfterLast('/') ?: "Subtitles"
        } catch (_: Exception) {
            "Subtitles"
        }
    }
}
