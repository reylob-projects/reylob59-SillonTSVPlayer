package com.example.playback

import com.example.model.AspectRatioMode
import com.example.model.CastConnectionState
import com.example.model.Chapter
import com.example.model.ExternalDisplayState
import com.example.model.PlaybackState
import com.example.model.TrackOption
import com.example.model.VideoItem
import com.example.model.VideoMetadataInfo
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/**
 * Pure UI-independent state holder that manages [PlaybackState] and automatically keeps
 * active chapter selection synchronized with the current playback position.
 */
class PlaybackStateManager {

    private val _state = MutableStateFlow(PlaybackState())
    val state: StateFlow<PlaybackState> = _state.asStateFlow()

    fun setVideoAndPlaylist(video: VideoItem, playlist: List<VideoItem>) {
        val index = playlist.indexOfFirst { it.uri == video.uri }.let { if (it >= 0) it else 0 }
        val resolvedPlaylist = if (playlist.isEmpty()) listOf(video) else playlist
        _state.update {
            it.copy(
                currentVideo = video,
                playlist = resolvedPlaylist,
                currentPlaylistIndex = index,
                durationMs = video.durationMs,
                currentPositionMs = 0L,
                chapters = emptyList(),
                hasEmbeddedChapters = false,
                activeChapterIndex = -1,
                activeChapterId = null,
                externalSubtitleName = video.externalSubtitleUri?.substringAfterLast('/'),
                errorMessage = null,
                previewErrorMessage = null,
                videoInfo = VideoMetadataInfo(
                    title = video.title,
                    mimeType = video.mimeType.orEmpty(),
                    width = video.width,
                    height = video.height,
                    durationMs = video.durationMs,
                    sizeBytes = video.sizeBytes,
                    uri = video.uri
                )
            )
        }
    }

    fun setVideoAndPlaylistKeepPosition(video: VideoItem) {
        _state.update { current ->
            val updatedPlaylist = current.playlist.map {
                if (it.uri == video.uri) video else it
            }
            current.copy(
                currentVideo = video,
                playlist = updatedPlaylist
            )
        }
    }

    fun updateChapters(chapters: List<Chapter>, hasEmbeddedChapters: Boolean) {
        _state.update { current ->
            val activeIdx = findActiveChapterIndex(chapters, current.currentPositionMs)
            current.copy(
                chapters = chapters,
                hasEmbeddedChapters = hasEmbeddedChapters,
                activeChapterIndex = activeIdx,
                activeChapterId = chapters.getOrNull(activeIdx)?.id
            )
        }
    }

    fun updatePosition(positionMs: Long, durationMs: Long, bufferedMs: Long = positionMs) {
        _state.update { current ->
            val safePos = positionMs.coerceAtLeast(0L)
            val resolvedDuration = if (durationMs > 0L) durationMs else current.durationMs
            val activeIdx = findActiveChapterIndex(current.chapters, safePos)
            current.copy(
                currentPositionMs = safePos,
                durationMs = resolvedDuration,
                bufferedPositionMs = bufferedMs.coerceAtLeast(safePos),
                activeChapterIndex = activeIdx,
                activeChapterId = current.chapters.getOrNull(activeIdx)?.id
            )
        }
    }

    fun updatePlaybackStatus(isPlaying: Boolean, isBuffering: Boolean, isEnded: Boolean) {
        _state.update {
            it.copy(isPlaying = isPlaying, isBuffering = isBuffering, isEnded = isEnded)
        }
    }

    fun updatePlaybackSpeed(speed: Float) {
        _state.update { it.copy(playbackSpeed = speed) }
    }

    fun updateAspectRatio(mode: AspectRatioMode) {
        _state.update { it.copy(aspectRatioMode = mode) }
    }

    fun updateZoomScale(scale: Float) {
        _state.update { it.copy(zoomScale = scale.coerceIn(0.5f, 3.0f)) }
    }

    fun updateTracks(
        audioTracks: List<TrackOption>,
        subtitleTracks: List<TrackOption>,
        subtitlesEnabled: Boolean
    ) {
        _state.update {
            it.copy(
                audioTracks = audioTracks,
                subtitleTracks = subtitleTracks,
                subtitlesEnabled = subtitlesEnabled
            )
        }
    }

    fun updateVideoMetadataInfo(info: VideoMetadataInfo) {
        _state.update { it.copy(videoInfo = info) }
    }

    fun updateFavorite(isFavorite: Boolean) {
        _state.update { current ->
            current.copy(currentVideo = current.currentVideo?.copy(isFavorite = isFavorite))
        }
    }

    fun setControlsLocked(locked: Boolean) {
        _state.update { it.copy(isControlsLocked = locked) }
    }

    fun setFullscreen(fullscreen: Boolean) {
        _state.update { it.copy(isFullscreen = fullscreen) }
    }

    fun setInPictureInPicture(inPip: Boolean) {
        _state.update { it.copy(isInPictureInPicture = inPip) }
    }

    fun updateCastState(castState: CastConnectionState) {
        _state.update { it.copy(castState = castState) }
    }

    fun updateExternalDisplayState(displayState: ExternalDisplayState) {
        _state.update { it.copy(externalDisplayState = displayState) }
    }

    fun setExternalSubtitleName(name: String?) {
        _state.update { it.copy(externalSubtitleName = name) }
    }

    fun setError(message: String?) {
        _state.update { it.copy(errorMessage = message) }
    }

    fun setPreviewError(message: String?) {
        _state.update { it.copy(previewErrorMessage = message) }
    }

    fun updateTrackSelection(selectedId: String?, isAudio: Boolean, subtitlesEnabled: Boolean) {
        _state.update { current ->
            if (isAudio) {
                current.copy(
                    audioTracks = current.audioTracks.map { it.copy(isSelected = it.id == selectedId) }
                )
            } else {
                current.copy(
                    subtitlesEnabled = subtitlesEnabled,
                    subtitleTracks = current.subtitleTracks.map {
                        it.copy(isSelected = subtitlesEnabled && it.id == selectedId)
                    }
                )
            }
        }
    }

    companion object {
        /**
         * Determines which chapter corresponds to [positionMs].
         * Includes a small 150ms tolerance so keyframe seek rounding lands on the tapped chapter.
         */
        fun findActiveChapterIndex(chapters: List<Chapter>, positionMs: Long): Int {
            if (chapters.isEmpty() || positionMs < 0L) return -1
            var activeIdx = -1
            for (i in chapters.indices) {
                if (chapters[i].startTimeMs <= positionMs + 150L) {
                    activeIdx = i
                } else {
                    break
                }
            }
            return activeIdx
        }
    }
}
