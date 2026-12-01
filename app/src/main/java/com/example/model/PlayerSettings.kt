package com.example.model

enum class VideoSortOption(val label: String) {
    NAME("Name"),
    DATE_ADDED("Date Added"),
    DURATION("Duration"),
    SIZE("File Size")
}

enum class SortDirection(val label: String) {
    ASCENDING("Ascending"),
    DESCENDING("Descending")
}

enum class MediaPermissionStatus {
    UNKNOWN,
    GRANTED,
    DENIED,
    PERMANENTLY_DENIED
}

data class PlayerSettings(
    val showChapterSidebar: Boolean = true,
    val rememberPlaybackPosition: Boolean = true,
    val defaultPlaybackSpeed: Float = 1.0f,
    val autoPlayNext: Boolean = true,
    val doubleTapSeekSeconds: Int = 10,
    val gestureControlsEnabled: Boolean = true,
    val castReceiverAppId: String = "",
    val autoUseExternalDisplay: Boolean = true,
    val sortOption: VideoSortOption = VideoSortOption.DATE_ADDED,
    val sortDirection: SortDirection = SortDirection.DESCENDING,
    val chapterSidebarWidthRatio: Float = 0.34f,
    val chapterPanelHeightRatio: Float = 0.50f,
    val showPresentationSidebar: Boolean = true,
    val presentationSidebarWidthRatio: Float = 0.30f,
    val presentationPanelHeightRatio: Float = 0.34f,
    val slideshowIntervalSeconds: Int = 5,
    val presentationEnginePreference: PresentationEnginePreference = PresentationEnginePreference.AUTO,
    val presentationSortOption: VideoSortOption = VideoSortOption.DATE_ADDED,
    val presentationSortDirection: SortDirection = SortDirection.DESCENDING
)
