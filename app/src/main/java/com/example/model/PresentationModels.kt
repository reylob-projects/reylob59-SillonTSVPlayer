package com.example.model

enum class PresentationFormat(
    val label: String,
    val extensions: Set<String>,
    val mimeTypes: Set<String>
) {
    PPTX(
        label = "PPTX",
        extensions = setOf("pptx"),
        mimeTypes = setOf("application/vnd.openxmlformats-officedocument.presentationml.presentation")
    ),
    PPT(
        label = "PPT",
        extensions = setOf("ppt"),
        mimeTypes = setOf("application/vnd.ms-powerpoint")
    ),
    PPSX(
        label = "PPSX",
        extensions = setOf("ppsx"),
        mimeTypes = setOf("application/vnd.openxmlformats-officedocument.presentationml.slideshow")
    ),
    PPS(
        label = "PPS",
        extensions = setOf("pps"),
        mimeTypes = setOf("application/vnd.ms-powerpoint")
    ),
    ODP(
        label = "ODP",
        extensions = setOf("odp"),
        mimeTypes = setOf("application/vnd.oasis.opendocument.presentation")
    ),
    UNKNOWN(
        label = "DECK",
        extensions = emptySet(),
        mimeTypes = emptySet()
    );

    companion object {
        val ALL_EXTENSIONS: Set<String> = setOf("pptx", "ppt", "ppsx", "pps", "odp")

        val ALL_MIME_TYPES: Set<String> = setOf(
            "application/vnd.openxmlformats-officedocument.presentationml.presentation",
            "application/vnd.openxmlformats-officedocument.presentationml.slideshow",
            "application/vnd.ms-powerpoint",
            "application/vnd.oasis.opendocument.presentation"
        )

        fun fromFileNameAndMime(fileName: String?, mimeType: String?): PresentationFormat {
            val ext = fileName?.substringAfterLast('.', "")?.lowercase().orEmpty()
            return when (ext) {
                "pptx" -> PPTX
                "ppt" -> PPT
                "ppsx" -> PPSX
                "pps" -> PPS
                "odp" -> ODP
                else -> {
                    val mime = mimeType?.lowercase().orEmpty()
                    when {
                        mime.contains("presentationml.presentation") -> PPTX
                        mime.contains("presentationml.slideshow") -> PPSX
                        mime.contains("opendocument.presentation") -> ODP
                        mime.contains("ms-powerpoint") -> PPT
                        else -> UNKNOWN
                    }
                }
            }
        }
    }
}

enum class PresentationEnginePreference(val label: String) {
    AUTO("Auto (@aiden0z PPTX + Offline Canvas)"),
    CANVAS_FALLBACK("Offline Canvas Fallback (Direct)")
}

enum class SlideFitMode(val label: String) {
    FIT("Fit"),
    FILL("Fill"),
    ZOOM("Zoom")
}

data class PresentationItem(
    val uri: String,
    val title: String,
    val fileName: String = title,
    val format: PresentationFormat = PresentationFormat.fromFileNameAndMime(fileName, null),
    val sizeBytes: Long = 0L,
    val lastModifiedMs: Long = 0L,
    val folderName: String = "Internal Storage",
    val folderKey: String = folderName,
    val folderUri: String? = null,
    val relativePath: String = "",
    val volumeName: String = "",
    val mimeType: String? = null,
    val slideCount: Int = 0,
    val lastViewedSlideIndex: Int = 0,
    val lastOpenedAt: Long = 0L,
    val isFavorite: Boolean = false,
    val thumbnailPath: String? = null,
    val cachedSignature: String = "",
    val mediaStoreId: Long? = null,
    val isFromMediaStore: Boolean = false,
    val isNew: Boolean = false,
    val isPasswordProtected: Boolean = false,
    val renderWarning: String? = null
)

data class SlideInfo(
    val index: Int,
    val title: String? = null,
    val notes: String? = null,
    val widthPx: Int = 1280,
    val heightPx: Int = 720
)

data class PresentationDocumentInfo(
    val slideCount: Int,
    val slideWidthPt: Float,
    val slideHeightPt: Float,
    val slides: List<SlideInfo>,
    val engineName: String,
    val missingFonts: List<String> = emptyList(),
    val hasMacrosOrUnsupportedMedia: Boolean = false,
    val unsupportedNotes: List<String> = emptyList()
) {
    val aspectRatio: Float
        get() = if (slideWidthPt > 0f && slideHeightPt > 0f) {
            (slideWidthPt / slideHeightPt).coerceIn(0.4f, 3.0f)
        } else {
            16f / 9f
        }
}

data class PresentationReaderState(
    val currentPresentation: PresentationItem? = null,
    val playlist: List<PresentationItem> = emptyList(),
    val documentInfo: PresentationDocumentInfo? = null,
    val slides: List<SlideInfo> = emptyList(),
    val currentSlideIndex: Int = 0,
    val isLoadingDocument: Boolean = false,
    val isRenderingSlide: Boolean = false,
    val errorMessage: String? = null,
    val requiresPassword: Boolean = false,
    val isPasswordError: Boolean = false,
    val isControlsLocked: Boolean = false,
    val isFullscreen: Boolean = false,
    val isSlideshowPlaying: Boolean = false,
    val slideshowIntervalSeconds: Int = 5,
    val fitMode: SlideFitMode = SlideFitMode.FIT,
    val zoomScale: Float = 1.0f,
    val showSpeakerNotes: Boolean = false,
    val castState: CastConnectionState = CastConnectionState.Disconnected,
    val externalDisplayState: ExternalDisplayState = ExternalDisplayState.Empty,
    val activeSlideRenderVersion: Int = 0,
    val thumbnailVersion: Int = 0
) {
    val totalSlides: Int
        get() = slides.size.takeIf { it > 0 } ?: (currentPresentation?.slideCount ?: 0)

    val currentSlideInfo: SlideInfo?
        get() = slides.getOrNull(currentSlideIndex)

    val isCasting: Boolean
        get() = castState is CastConnectionState.Connected || castState is CastConnectionState.Connecting

    val isExternalDisplayActive: Boolean
        get() = externalDisplayState.isConnected
}
