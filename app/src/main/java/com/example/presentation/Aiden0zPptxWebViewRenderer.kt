package com.example.presentation

import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import com.example.model.PresentationDocumentInfo
import com.example.model.PresentationFormat
import com.example.model.SlideInfo
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.Collections
import kotlin.math.roundToInt

/**
 * Primary open-source PPTX / PPSX renderer powered locally offline by
 * `@aiden0z/pptx-renderer@1.4.0` (Apache License 2.0) via [PresentationWebViewEngine].
 *
 * Produces clean, watermark-free slides, thumbnails, shapes, tables, images, backgrounds,
 * and ECharts charts without requiring network connectivity or commercial licenses.
 */
class Aiden0zPptxWebViewRenderer(
    private val webViewEngine: PresentationWebViewEngine
) : PresentationRenderer {

    override val engineName: String = "@aiden0z/pptx-renderer 1.4.0 (Apache-2.0)"

    override fun isAvailable(): Boolean = webViewEngine.isAvailable()

    override fun supportsFormat(format: PresentationFormat): Boolean {
        return format == PresentationFormat.PPTX || format == PresentationFormat.PPSX
    }

    override suspend fun open(
        context: Context,
        uri: Uri,
        fileNameHint: String?,
        password: String?
    ): PresentationOpenResult = withContext(Dispatchers.IO) {
        if (!isAvailable()) {
            return@withContext PresentationOpenResult.Error(
                message = "Android WebView runtime is unavailable in this environment.",
                engineName = engineName
            )
        }

        val format = resolvePresentationFormat(context, uri, fileNameHint)
        if (format != PresentationFormat.PPTX &&
            format != PresentationFormat.PPSX &&
            format != PresentationFormat.UNKNOWN
        ) {
            return@withContext PresentationOpenResult.Error(
                message = "${format.label} is not an OOXML PPTX/PPSX file.",
                engineName = engineName
            )
        }

        val meta = OoxmlMetadataExtractor.inspect(context, uri)
        if (meta.isEncrypted) {
            return@withContext PresentationOpenResult.Error(
                message = "This presentation is password-protected/encrypted. Offline open-source renderers cannot decrypt encrypted Office files.",
                engineName = engineName
            )
        }

        return@withContext try {
            val loaded = webViewEngine.openDeck(uri)
            if (loaded.slideCount <= 0) {
                return@withContext PresentationOpenResult.Error(
                    message = "Presentation contains 0 slides.",
                    engineName = engineName
                )
            }

            // Browser CSS px -> PostScript pt (72/96)
            val widthPt = (loaded.widthPx * 0.75f).takeIf { it > 50f } ?: 960f
            val heightPt = (loaded.heightPx * 0.75f).takeIf { it > 50f } ?: 540f

            val slideInfos = (0 until loaded.slideCount).map { idx ->
                SlideInfo(
                    index = idx,
                    title = meta.slideTitles[idx],
                    notes = meta.slideNotes[idx],
                    widthPx = widthPt.roundToInt(),
                    heightPx = heightPt.roundToInt()
                )
            }

            val notesList = loaded.unsupportedNotes.toMutableList()
            if (meta.hasVbaMacros) {
                notesList += "Embedded VBA macros/binaries are never executed."
            }
            if (loaded.embeddedFontCount == 0) {
                notesList += "Non-embedded desktop fonts fall back cleanly to Android system fonts."
            }

            val docInfo = PresentationDocumentInfo(
                slideCount = loaded.slideCount,
                slideWidthPt = widthPt,
                slideHeightPt = heightPt,
                slides = slideInfos,
                engineName = engineName,
                missingFonts = emptyList(),
                hasMacrosOrUnsupportedMedia = meta.hasVbaMacros || loaded.unsupportedNotes.isNotEmpty(),
                unsupportedNotes = notesList.distinct()
            )

            PresentationOpenResult.Success(
                WebViewPresentationSession(
                    uri = uri,
                    webViewEngine = webViewEngine,
                    documentInfo = docInfo
                )
            )
        } catch (t: Throwable) {
            PresentationOpenResult.Error(
                message = t.localizedMessage ?: "Failed to open PPTX/PPSX in offline renderer.",
                engineName = engineName
            )
        }
    }

    private class WebViewPresentationSession(
        private val uri: Uri,
        private val webViewEngine: PresentationWebViewEngine,
        override val documentInfo: PresentationDocumentInfo
    ) : PresentationSession {

        private val observedMissingFonts = Collections.synchronizedSet(linkedSetOf<String>())

        override suspend fun renderSlide(slideIndex: Int, maxWidthPx: Int, maxHeightPx: Int): Bitmap {
            val (w, h) = computeTargetRenderSize(
                slideWidthPt = documentInfo.slideWidthPt,
                slideHeightPt = documentInfo.slideHeightPt,
                maxWidthPx = maxWidthPx,
                maxHeightPx = maxHeightPx
            )
            val rendered = webViewEngine.renderSlide(
                uri = uri,
                slideIndex = slideIndex,
                widthPx = w,
                heightPx = h
            )
            if (rendered.missingFonts.isNotEmpty()) {
                observedMissingFonts.addAll(rendered.missingFonts)
            }
            return rendered.bitmap
        }

        override suspend fun renderThumbnail(slideIndex: Int, maxWidthPx: Int, maxHeightPx: Int): Bitmap {
            return renderSlide(slideIndex, maxWidthPx, maxHeightPx)
        }

        override fun close() {
            // Deck release is triggered explicitly if needed; no blocking on caller thread
        }
    }
}
