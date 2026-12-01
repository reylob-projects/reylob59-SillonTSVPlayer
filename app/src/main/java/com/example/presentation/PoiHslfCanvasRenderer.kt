package com.example.presentation

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.net.Uri
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import com.example.model.PresentationDocumentInfo
import com.example.model.PresentationFormat
import com.example.model.SlideInfo
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.apache.poi.hslf.record.Document
import org.apache.poi.hslf.record.Record
import org.apache.poi.hslf.record.RecordTypes
import org.apache.poi.hslf.record.SlideListWithText
import org.apache.poi.hslf.record.TextBytesAtom
import org.apache.poi.hslf.record.TextCharsAtom
import org.apache.poi.hslf.record.TextHeaderAtom
import org.apache.poi.hslf.usermodel.HSLFSlideShowImpl
import java.io.File
import java.io.FileInputStream
import kotlin.math.roundToInt

/**
 * Android-safe legacy binary PowerPoint (.ppt / .pps) fallback renderer powered by Apache POI 3.17
 * low-level HSLF records and rendered directly to Android [Canvas] (never invoking `java.awt`).
 */
class PoiHslfCanvasRenderer : PresentationRenderer {

    override val engineName: String = "Apache POI HSLF Canvas"

    override fun isAvailable(): Boolean = true

    override fun supportsFormat(format: PresentationFormat): Boolean {
        return format == PresentationFormat.PPT || format == PresentationFormat.PPS
    }

    override suspend fun open(
        context: Context,
        uri: Uri,
        fileNameHint: String?,
        password: String?
    ): PresentationOpenResult = withContext(Dispatchers.IO) {
        val stream = runCatching {
            if (uri.scheme == "file") {
                FileInputStream(File(uri.path ?: return@runCatching null))
            } else {
                context.contentResolver.openInputStream(uri)
            }
        }.getOrNull() ?: return@withContext PresentationOpenResult.Error(
            "Unable to open legacy PowerPoint stream.",
            engineName
        )

        var hslfImpl: HSLFSlideShowImpl? = null
        try {
            stream.use { input ->
                hslfImpl = HSLFSlideShowImpl(input)
            }
            val impl = hslfImpl ?: return@withContext PresentationOpenResult.Error(
                "Could not parse binary PowerPoint container.",
                engineName
            )

            if (impl.documentEncryptionAtom != null) {
                impl.close()
                return@withContext PresentationOpenResult.PasswordRequired(
                    message = "This encrypted .ppt presentation requires password support.",
                    wrongPassword = !password.isNullOrEmpty()
                )
            }

            val docRecord = impl.records?.filterIsInstance<Document>()?.firstOrNull()
            val docAtom = docRecord?.documentAtom
            // DocumentAtom stores slide dimensions in master units (576 units/inch = 8 units/point)
            val widthPt = ((docAtom?.slideSizeX ?: 5760L) / 8f).takeIf { it > 100f } ?: 720f
            val heightPt = ((docAtom?.slideSizeY ?: 4320L) / 8f).takeIf { it > 100f } ?: 540f

            val parsedSlides = extractSlidesFromDocument(docRecord)
            val pictures = runCatching {
                impl.pictureData.mapNotNull { pic ->
                    val data = pic.data ?: return@mapNotNull null
                    if (data.size > 16 * 1024 * 1024) return@mapNotNull null
                    data
                }
            }.getOrDefault(emptyList())

            impl.close()

            if (parsedSlides.isEmpty()) {
                return@withContext PresentationOpenResult.Error(
                    "No slides found in this binary .ppt presentation.",
                    engineName
                )
            }

            val slideInfos = parsedSlides.mapIndexed { idx, content ->
                SlideInfo(
                    index = idx,
                    title = content.title,
                    notes = content.notes,
                    widthPx = widthPt.roundToInt(),
                    heightPx = heightPt.roundToInt()
                )
            }

            val docInfo = PresentationDocumentInfo(
                slideCount = slideInfos.size,
                slideWidthPt = widthPt,
                slideHeightPt = heightPt,
                slides = slideInfos,
                engineName = engineName,
                missingFonts = emptyList(),
                hasMacrosOrUnsupportedMedia = true,
                unsupportedNotes = listOf(
                    "Rendered via open-source Apache POI binary fallback; complex .ppt master graphics and animations are simplified.",
                    "Embedded VBA macros (if present) are never executed."
                )
            )

            PresentationOpenResult.Success(
                HslfSession(docInfo, parsedSlides, pictures)
            )
        } catch (t: Throwable) {
            runCatching { hslfImpl?.close() }
            PresentationOpenResult.Error(
                message = t.localizedMessage ?: "Failed to decode legacy .ppt presentation.",
                engineName = engineName
            )
        }
    }

    private data class HslfSlideContent(
        val title: String?,
        val paragraphs: List<String>,
        val notes: String?
    )

    private fun extractSlidesFromDocument(doc: Document?): List<HslfSlideContent> {
        val slideList = doc?.slideSlideListWithText ?: return emptyList()
        val notesList = doc.notesSlideListWithText
        val notesByIndex = extractNotesTexts(notesList)

        val slideAtomSets = slideList.slideAtomsSets
        if (slideAtomSets.isEmpty()) return emptyList()

        return slideAtomSets.mapIndexed { index, set ->
            val texts = mutableListOf<Pair<Int, String>>()
            var currentType = TextHeaderAtom.OTHER_TYPE
            for (rec in set.slideRecords) {
                when (rec) {
                    is TextHeaderAtom -> currentType = rec.textType
                    is TextCharsAtom -> {
                        val txt = rec.text?.replace('\r', '\n')?.trim().orEmpty()
                        if (txt.isNotBlank()) texts.add(currentType to txt)
                    }
                    is TextBytesAtom -> {
                        val txt = rec.text?.replace('\r', '\n')?.trim().orEmpty()
                        if (txt.isNotBlank()) texts.add(currentType to txt)
                    }
                }
            }
            val title = texts.firstOrNull {
                it.first == TextHeaderAtom.TITLE_TYPE || it.first == TextHeaderAtom.CENTER_TITLE_TYPE
            }?.second?.lineSequence()?.firstOrNull()?.take(100)
                ?: texts.firstOrNull()?.second?.lineSequence()?.firstOrNull()?.take(100)

            val body = texts.flatMap { (_, str) ->
                str.lines().map { it.trim() }.filter { it.isNotBlank() }
            }.distinct()

            HslfSlideContent(
                title = title,
                paragraphs = body,
                notes = notesByIndex[index]
            )
        }
    }

    private fun extractNotesTexts(notesList: SlideListWithText?): Map<Int, String> {
        if (notesList == null) return emptyMap()
        val result = mutableMapOf<Int, String>()
        notesList.slideAtomsSets.forEachIndexed { idx, set ->
            val parts = mutableListOf<String>()
            for (rec in set.slideRecords) {
                when (rec) {
                    is TextCharsAtom -> rec.text?.trim()?.takeIf { it.isNotBlank() }?.let(parts::add)
                    is TextBytesAtom -> rec.text?.trim()?.takeIf { it.isNotBlank() }?.let(parts::add)
                }
            }
            if (parts.isNotEmpty()) {
                result[idx] = parts.joinToString("\n")
            }
        }
        return result
    }

    private class HslfSession(
        override val documentInfo: PresentationDocumentInfo,
        private val slides: List<HslfSlideContent>,
        private val pictureBlobs: List<ByteArray>
    ) : PresentationSession {

        override suspend fun renderSlide(slideIndex: Int, maxWidthPx: Int, maxHeightPx: Int): Bitmap =
            withContext(Dispatchers.Default) {
                val (w, h) = computeTargetRenderSize(
                    documentInfo.slideWidthPt,
                    documentInfo.slideHeightPt,
                    maxWidthPx,
                    maxHeightPx
                )
                val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
                val canvas = Canvas(bmp)
                drawSlide(canvas, w, h, slideIndex)
                bmp
            }

        override suspend fun renderThumbnail(slideIndex: Int, maxWidthPx: Int, maxHeightPx: Int): Bitmap {
            return renderSlide(slideIndex, maxWidthPx, maxHeightPx)
        }

        private fun drawSlide(canvas: Canvas, w: Int, h: Int, slideIndex: Int) {
            val content = slides.getOrNull(slideIndex) ?: return
            canvas.drawColor(Color.WHITE)

            // Subtle header accent bar
            val headerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.parseColor("#0F172A")
            }
            val headerH = h * 0.19f
            canvas.drawRect(0f, 0f, w.toFloat(), headerH, headerPaint)

            val accentPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.parseColor("#00B8D4")
            }
            canvas.drawRect(0f, headerH, w.toFloat(), headerH + (h * 0.012f).coerceAtLeast(3f), accentPaint)

            val padX = w * 0.06f
            val titleText = content.title ?: "Slide ${slideIndex + 1}"
            val titlePaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.WHITE
                textSize = (h * 0.062f).coerceIn(14f, 52f)
                typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
            }
            drawWrappedText(
                canvas = canvas,
                text = titleText,
                paint = titlePaint,
                left = padX,
                top = h * 0.045f,
                width = (w - padX * 2f).toInt().coerceAtLeast(16)
            )

            // Optional embedded picture preview on the right when available for this slide
            val hasSidePicture = slideIndex < pictureBlobs.size
            val bodyWidth = if (hasSidePicture) (w * 0.54f) else (w - padX * 2f)

            val bodyLines = content.paragraphs.drop(if (content.title != null) 1 else 0)
            val bodyText = bodyLines.joinToString("\n• ", prefix = if (bodyLines.isNotEmpty()) "• " else "")
            if (bodyText.isNotBlank()) {
                val bodyPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = Color.parseColor("#1E293B")
                    textSize = (h * 0.040f).coerceIn(10f, 32f)
                    typeface = Typeface.SANS_SERIF
                }
                drawWrappedText(
                    canvas = canvas,
                    text = bodyText,
                    paint = bodyPaint,
                    left = padX,
                    top = headerH + h * 0.06f,
                    width = bodyWidth.toInt().coerceAtLeast(16)
                )
            }

            if (hasSidePicture) {
                val picBytes = pictureBlobs[slideIndex]
                val picBmp = runCatching { BitmapFactory.decodeByteArray(picBytes, 0, picBytes.size) }.getOrNull()
                if (picBmp != null) {
                    val dst = RectF(w * 0.62f, headerH + h * 0.08f, w - padX, h * 0.88f)
                    canvas.drawBitmap(picBmp, null, dst, Paint(Paint.FILTER_BITMAP_FLAG))
                    picBmp.recycle()
                }
            }

            // Slide footer number
            val footerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.parseColor("#64748B")
                textSize = (h * 0.028f).coerceIn(8f, 20f)
                textAlign = Paint.Align.RIGHT
            }
            canvas.drawText(
                "${slideIndex + 1} / ${slides.size}",
                w - padX,
                h * 0.95f,
                footerPaint
            )
        }

        private fun drawWrappedText(
            canvas: Canvas,
            text: String,
            paint: TextPaint,
            left: Float,
            top: Float,
            width: Int
        ) {
            val layout = StaticLayout.Builder.obtain(text, 0, text.length, paint, width)
                .setAlignment(Layout.Alignment.ALIGN_NORMAL)
                .setLineSpacing(0f, 1.18f)
                .build()
            canvas.save()
            canvas.translate(left, top)
            layout.draw(canvas)
            canvas.restore()
        }

        override fun close() = Unit
    }
}
