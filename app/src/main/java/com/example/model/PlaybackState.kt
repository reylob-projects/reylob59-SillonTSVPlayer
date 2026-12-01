package com.example.model

enum class AspectRatioMode(val label: String) {
    FIT("Fit"),
    FILL("Fill"),
    ZOOM("Zoom"),
    RATIO_16_9("16:9"),
    RATIO_4_3("4:3"),
    RATIO_21_9("21:9")
}

data class TrackOption(
    val id: String,
    val groupIndex: Int,
    val trackIndex: Int,
    val label: String,
    val language: String?,
    val isSelected: Boolean,
    val isAudio: Boolean
)

sealed interface CastConnectionState {
    data object Disconnected : CastConnectionState
    data class Connecting(val deviceName: String) : CastConnectionState
    data class Connected(val deviceName: String, val streamUrl: String? = null) : CastConnectionState
    data class Unavailable(val reason: String) : CastConnectionState
}

data class ExternalDisplayState(
    val isConnected: Boolean = false,
    val displayId: Int? = null,
    val displayName: String? = null,
    val widthPx: Int = 0,
    val heightPx: Int = 0
) {
    companion object {
        val Empty = ExternalDisplayState()
    }
}

data class VideoMetadataInfo(
    val title: String = "",
    val mimeType: String = "",
    val containerFormat: String = "",
    val videoCodec: String = "",
    val audioCodec: String = "",
    val width: Int = 0,
    val height: Int = 0,
    val frameRate: Float = 0f,
    val bitrateBps: Int = 0,
    val durationMs: Long = 0L,
    val sizeBytes: Long = 0L,
    val uri: String = ""
)

data class PlaybackState(
    val currentVideo: VideoItem? = null,
    val playlist: List<VideoItem> = emptyList(),
    val currentPlaylistIndex: Int = -1,
    val isPlaying: Boolean = false,
    val isBuffering: Boolean = false,
    val isEnded: Boolean = false,
    val currentPositionMs: Long = 0L,
    val durationMs: Long = 0L,
    val bufferedPositionMs: Long = 0L,
    val playbackSpeed: Float = 1.0f,
    val aspectRatioMode: AspectRatioMode = AspectRatioMode.FIT,
    val zoomScale: Float = 1.0f,
    val chapters: List<Chapter> = emptyList(),
    val hasEmbeddedChapters: Boolean = false,
    val activeChapterIndex: Int = -1,
    val activeChapterId: String? = null,
    val audioTracks: List<TrackOption> = emptyList(),
    val subtitleTracks: List<TrackOption> = emptyList(),
    val subtitlesEnabled: Boolean = true,
    val externalSubtitleName: String? = null,
    val isControlsLocked: Boolean = false,
    val isFullscreen: Boolean = false,
    val isInPictureInPicture: Boolean = false,
    val castState: CastConnectionState = CastConnectionState.Disconnected,
    val externalDisplayState: ExternalDisplayState = ExternalDisplayState.Empty,
    val videoInfo: VideoMetadataInfo = VideoMetadataInfo(),
    val errorMessage: String? = null,
    val previewErrorMessage: String? = null
) {
    val activeChapter: Chapter?
        get() = chapters.getOrNull(activeChapterIndex)

    val isCasting: Boolean
        get() = castState is CastConnectionState.Connected || castState is CastConnectionState.Connecting

    val isExternalDisplayActive: Boolean
        get() = externalDisplayState.isConnected
}
