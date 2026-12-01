package com.example.presentation

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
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
import org.xmlpull.v1.XmlPullParser
import org.xmlpull.v1.XmlPullParserFactory
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileInputStream
import java.util.zip.ZipInputStream
import kotlin.math.roundToInt

/**
 * Android-safe OOXML (.pptx / .ppsx) and ODP (.odp) Canvas fallback renderer.
 * Parses ZIP XML packages securely with bounded entry counts/sizes and renders backgrounds,
 * shapes, tables, images, formatted text runs, and notes onto Android [Canvas] without `java.awt`.
 */
class OoxmlSlideCanvasRenderer : PresentationRenderer {

    override val engineName: String = "Android OOXML/ODP Canvas"

    override fun isAvailable(): Boolean = true

    override fun supportsFormat(format: PresentationFormat): Boolean {
        return format in setOf(
            PresentationFormat.PPTX,
            PresentationFormat.PPSX,
            PresentationFormat.ODP
        )
    }

    override suspend fun open(
        context: Context,
        uri: Uri,
        fileNameHint: String?,
        password: String?
    ): PresentationOpenResult = withContext(Dispatchers.IO) {
        val format = resolvePresentationFormat(context, uri, fileNameHint)
        val stream = runCatching {
            if (uri.scheme == "file") {
                FileInputStream(File(uri.path ?: return@runCatching null))
            } else {
                context.contentResolver.openInputStream(uri)
            }
        }.getOrNull() ?: return@withContext PresentationOpenResult.Error(
            "Unable to open presentation file stream.",
            engineName
        )

        try {
            val entries = readBoundedZipEntries(stream)
            if (entries.containsKey("EncryptedPackage") || entries.containsKey("EncryptionInfo")) {
                return@withContext PresentationOpenResult.PasswordRequired(
                    message = "This presentation is encrypted. Enter the password to open.",
                    wrongPassword = !password.isNullOrEmpty()
                )
            }

            if (format == PresentationFormat.ODP || entries.containsKey("content.xml")) {
                return@withContext parseOdpDocument(entries)
            }
            parseOoxmlDocument(entries)
        } catch (t: Throwable) {
            PresentationOpenResult.Error(
                message = t.localizedMessage ?: "Failed to parse presentation archive.",
                engineName = engineName
            )
        }
    }

    private fun readBoundedZipEntries(rawStream: java.io.InputStream): Map<String, ByteArray> {
        val map = linkedMapOf<String, ByteArray>()
        var totalBytes = 0L
        ZipInputStream(rawStream).use { zis ->
            var entry = zis.nextEntry
            var count = 0
            val buffer = ByteArray(16_384)
            while (entry != null && count < MAX_ZIP_ENTRIES) {
                count++
                if (!entry.isDirectory) {
                    val name = entry.name.trimStart('/')
                    if (!name.contains("..")) {
                        val baos = ByteArrayOutputStream()
                        var entryBytes = 0L
                        while (true) {
                            val read = zis.read(buffer)
                            if (read <= 0) break
                            entryBytes += read
                            totalBytes += read
                            if (entryBytes > MAX_ENTRY_BYTES || totalBytes > MAX_TOTAL_BYTES) {
                                break
                            }
                            baos.write(buffer, 0, read)
                        }
                        if (entryBytes <= MAX_ENTRY_BYTES) {
                            map[name] = baos.toByteArray()
                        }
                    }
                }
                zis.closeEntry()
                entry = zis.nextEntry
            }
        }
        return map
    }

    private fun parseOoxmlDocument(entries: Map<String, ByteArray>): PresentationOpenResult {
        val presBytes = entries["ppt/presentation.xml"]
            ?: return PresentationOpenResult.Error("Missing ppt/presentation.xml in archive.", engineName)

        val presRels = parseRelationships(entries["ppt/_rels/presentation.xml.rels"])
        val (slideWidthEmu, slideHeightEmu, slideRelIds) = parsePresentationXml(presBytes)
        val widthPt = (slideWidthEmu / EMU_PER_POINT).takeIf { it > 100f } ?: 960f
        val heightPt = (slideHeightEmu / EMU_PER_POINT).takeIf { it > 100f } ?: 540f
        val themeColors = entries["ppt/theme/theme1.xml"]?.let(::parseThemeColors).orEmpty()

        val slidePaths = if (slideRelIds.isNotEmpty()) {
            slideRelIds.mapNotNull { relId ->
                presRels[relId]?.let { resolveZipRelativePath("ppt/", it) }
            }
        } else {
            entries.keys
                .filter { it.startsWith("ppt/slides/slide") && it.endsWith(".xml") }
                .sortedBy { extractSlideFileNumber(it) }
        }

        if (slidePaths.isEmpty()) {
            return PresentationOpenResult.Error("Presentation contains 0 slides.", engineName)
        }

        val parsedSlides = slidePaths.mapIndexed { idx, slidePath ->
            val slideXml = entries[slidePath]
            val relsPath = slidePath.substringBeforeLast('/') + "/_rels/" + slidePath.substringAfterLast('/') + ".rels"
            val slideRels = parseRelationships(entries[relsPath])
            val notesTarget = slideRels.values.firstOrNull { it.contains("notesSlide") }
                ?.let { resolveZipRelativePath(slidePath.substringBeforeLast('/') + "/", it) }
            val notesText = notesTarget?.let { entries[it] }?.let(::extractPlainTextFromXml)

            val model = if (slideXml != null) {
                parseSlideXml(slideXml, slideRels, slidePath.substringBeforeLast('/') + "/", themeColors)
            } else {
                ParsedSlide(title = "Slide ${idx + 1}", bgColor = Color.WHITE)
            }
            model.copy(notes = notesText)
        }

        val hasMedia = entries.keys.any {
            it.startsWith("ppt/media/") && (it.endsWith(".mp4") || it.endsWith(".mp3") || it.endsWith(".wav"))
        }
        val hasMacros = entries.keys.any { it.contains("vbaProject.bin", ignoreCase = true) }

        val notesList = mutableListOf(
            "Rendered via open-source OOXML Canvas fallback."
        )
        if (hasMacros) {
            notesList += "Embedded VBA macro binary ignored and never executed."
        }
        if (hasMedia) {
            notesList += "Embedded audio/video playback is unsupported in the slide reader."
        }

        val slideInfos = parsedSlides.mapIndexed { idx, s ->
            SlideInfo(
                index = idx,
                title = s.title,
                notes = s.notes,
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
            hasMacrosOrUnsupportedMedia = hasMacros || hasMedia,
            unsupportedNotes = notesList
        )

        return PresentationOpenResult.Success(
            CanvasSlideSession(docInfo, parsedSlides, entries, slideWidthEmu.toFloat(), slideHeightEmu.toFloat())
        )
    }

    private fun parseOdpDocument(entries: Map<String, ByteArray>): PresentationOpenResult {
        val contentXml = entries["content.xml"]
            ?: return PresentationOpenResult.Error("Missing content.xml in ODP package.", engineName)

        val slides = mutableListOf<ParsedSlide>()
        val parser = newPullParser(contentXml)
        var inPage = false
        var inNotes = false
        var pageTitle: String? = null
        val pageLines = mutableListOf<String>()
        val notesLines = mutableListOf<String>()
        var currentText = StringBuilder()

        var event = parser.eventType
        while (event != XmlPullParser.END_DOCUMENT) {
            val tag = parser.name.orEmpty()
            when (event) {
                XmlPullParser.START_TAG -> {
                    when {
                        tag.endsWith("page") && !tag.contains("master") && !tag.contains("notes") -> {
                            inPage = true
                            inNotes = false
                            pageTitle = parser.getAttributeValue(null, "draw:name")
                            pageLines.clear()
                            notesLines.clear()
                        }
                        tag.endsWith("notes") -> inNotes = true
                        tag.endsWith(":p") || tag == "text:p" || tag == "p" -> currentText.clear()
                    }
                }
                XmlPullParser.TEXT -> {
                    if (inPage) currentText.append(parser.text.orEmpty())
                }
                XmlPullParser.END_TAG -> {
                    when {
                        (tag.endsWith(":p") || tag == "text:p" || tag == "p") && inPage -> {
                            val line = currentText.toString().trim()
                            if (line.isNotBlank()) {
                                if (inNotes) notesLines.add(line) else pageLines.add(line)
                            }
                            currentText.clear()
                        }
                        tag.endsWith("notes") -> inNotes = false
                        tag.endsWith("page") && inPage -> {
                            inPage = false
                            val title = pageLines.firstOrNull() ?: pageTitle ?: "Slide ${slides.size + 1}"
                            val elements = mutableListOf<SlideElement>()
                            if (title.isNotBlank()) {
                                elements += SlideElement.ShapeBox(
                                    rectEmu = RectF(600_000f, 360_000f, 8_544_000f, 1_400_000f),
                                    fillColor = Color.parseColor("#0F172A"),
                                    strokeColor = null,
                                    shapeKind = "roundRect",
                                    paragraphs = listOf(SlideParagraph(listOf(SlideRun(title, 26f, true, false, Color.WHITE))))
                                )
                            }
                            val body = pageLines.drop(if (pageLines.firstOrNull() == title) 1 else 0)
                            if (body.isNotEmpty()) {
                                val paras = body.map {
                                    SlideParagraph(listOf(SlideRun("• $it", 17f, false, false, Color.parseColor("#1E293B"))))
                                }
                                elements += SlideElement.ShapeBox(
                                    rectEmu = RectF(600_000f, 1_650_000f, 8_544_000f, 6_200_000f),
                                    fillColor = null,
                                    strokeColor = null,
                                    shapeKind = "rect",
                                    paragraphs = paras
                                )
                            }
                            slides += ParsedSlide(
                                title = title,
                                bgColor = Color.WHITE,
                                elements = elements,
                                notes = notesLines.joinToString("\n").takeIf { it.isNotBlank() }
                            )
                        }
                    }
                }
            }
            event = parser.next()
        }

        if (slides.isEmpty()) {
            return PresentationOpenResult.Error("No slides could be extracted from ODP presentation.", engineName)
        }

        val slideInfos = slides.mapIndexed { idx, s ->
            SlideInfo(idx, s.title, s.notes, 960, 540)
        }
        val docInfo = PresentationDocumentInfo(
            slideCount = slideInfos.size,
            slideWidthPt = 960f,
            slideHeightPt = 540f,
            slides = slideInfos,
            engineName = engineName,
            unsupportedNotes = listOf("ODP opened via open-source Canvas fallback.")
        )
        return PresentationOpenResult.Success(
            CanvasSlideSession(docInfo, slides, entries, 9_144_000f, 5_143_500f)
        )
    }

    private fun parsePresentationXml(bytes: ByteArray): Triple<Long, Long, List<String>> {
        val parser = newPullParser(bytes)
        var cx = 12_192_000L
        var cy = 6_858_000L
        val relIds = mutableListOf<String>()
        var event = parser.eventType
        while (event != XmlPullParser.END_DOCUMENT) {
            if (event == XmlPullParser.START_TAG) {
                when (parser.name?.substringAfter(':')) {
                    "sldSz" -> {
                        cx = parser.getAttributeValue(null, "cx")?.toLongOrNull() ?: cx
                        cy = parser.getAttributeValue(null, "cy")?.toLongOrNull() ?: cy
                    }
                    "sldId" -> {
                        val rId = (0 until parser.attributeCount).firstOrNull {
                            parser.getAttributeName(it).endsWith("id") && parser.getAttributeName(it) != "id"
                        }?.let { parser.getAttributeValue(it) }
                            ?: parser.getAttributeValue(null, "r:id")
                        if (!rId.isNullOrBlank()) relIds.add(rId)
                    }
                }
            }
            event = parser.next()
        }
        return Triple(cx, cy, relIds)
    }

    private fun parseRelationships(bytes: ByteArray?): Map<String, String> {
        if (bytes == null) return emptyMap()
        val parser = newPullParser(bytes)
        val map = linkedMapOf<String, String>()
        var event = parser.eventType
        while (event != XmlPullParser.END_DOCUMENT) {
            if (event == XmlPullParser.START_TAG && parser.name?.substringAfter(':') == "Relationship") {
                val id = parser.getAttributeValue(null, "Id")
                val target = parser.getAttributeValue(null, "Target")
                if (!id.isNullOrBlank() && !target.isNullOrBlank()) {
                    map[id] = target
                }
            }
            event = parser.next()
        }
        return map
    }

    private fun parseThemeColors(bytes: ByteArray): Map<String, Int> {
        val parser = newPullParser(bytes)
        val colors = mutableMapOf<String, Int>()
        var currentKey: String? = null
        var event = parser.eventType
        while (event != XmlPullParser.END_DOCUMENT) {
            val tag = parser.name?.substringAfter(':').orEmpty()
            when (event) {
                XmlPullParser.START_TAG -> {
                    if (tag in setOf("dk1", "lt1", "dk2", "lt2", "accent1", "accent2", "accent3", "accent4")) {
                        currentKey = tag
                    } else if (currentKey != null && tag == "srgbClr") {
                        parser.getAttributeValue(null, "val")?.let(::parseHexColor)?.let {
                            colors[currentKey!!] = it
                        }
                    } else if (currentKey != null && tag == "sysClr") {
                        parser.getAttributeValue(null, "lastClr")?.let(::parseHexColor)?.let {
                            colors[currentKey!!] = it
                        }
                    }
                }
                XmlPullParser.END_TAG -> if (tag == currentKey) currentKey = null
            }
            event = parser.next()
        }
        return colors
    }

    private fun parseSlideXml(
        bytes: ByteArray,
        rels: Map<String, String>,
        slideBaseDir: String,
        themeColors: Map<String, Int>
    ): ParsedSlide {
        val parser = newPullParser(bytes)
        var bgColor = Color.WHITE
        var bgGradientEnd: Int? = null
        val elements = mutableListOf<SlideElement>()

        var inBg = false
        var inSp = false
        var inPic = false
        var inTable = false
        var inLn = false
        var inParagraph = false
        var inRun = false
        var inText = false
        var isTitlePlaceholder = false

        var shapeRect: RectF? = null
        var shapeKind = "rect"
        var shapeFill: Int? = null
        var shapeStroke: Int? = null
        var picPath: String? = null

        val paragraphs = mutableListOf<SlideParagraph>()
        var currentRuns = mutableListOf<SlideRun>()
        var currentAlign = Layout.Alignment.ALIGN_NORMAL
        var runFontPt = 18f
        var runBold = false
        var runItalic = false
        var runColor = Color.parseColor("#1E293B")
        val runText = StringBuilder()

        val tableRows = mutableListOf<List<String>>()
        var currentTableRow = mutableListOf<String>()
        var currentCellText = StringBuilder()
        var inTableCell = false

        var firstTitle: String? = null

        var event = parser.eventType
        while (event != XmlPullParser.END_DOCUMENT) {
            val tag = parser.name?.substringAfter(':').orEmpty()
            when (event) {
                XmlPullParser.START_TAG -> {
                    when (tag) {
                        "bg" -> inBg = true
                        "sp" -> {
                            inSp = true
                            shapeRect = null
                            shapeKind = "rect"
                            shapeFill = null
                            shapeStroke = null
                            isTitlePlaceholder = false
                            paragraphs.clear()
                        }
                        "pic" -> {
                            inPic = true
                            shapeRect = null
                            picPath = null
                        }
                        "tbl" -> {
                            inTable = true
                            tableRows.clear()
                        }
                        "graphicFrame" -> {
                            shapeRect = null
                        }
                        "tr" -> if (inTable) currentTableRow = mutableListOf()
                        "tc" -> if (inTable) {
                            inTableCell = true
                            currentCellText.clear()
                        }
                        "ph" -> {
                            val type = parser.getAttributeValue(null, "type").orEmpty()
                            if (type == "title" || type == "ctrTitle") isTitlePlaceholder = true
                        }
                        "xfrm" -> if (shapeRect == null && (inSp || inPic || inTable)) {
                            shapeRect = RectF(0f, 0f, 0f, 0f)
                        }
                        "off" -> shapeRect?.let { r ->
                            val x = parser.getAttributeValue(null, "x")?.toFloatOrNull() ?: 0f
                            val y = parser.getAttributeValue(null, "y")?.toFloatOrNull() ?: 0f
                            r.left = x
                            r.top = y
                        }
                        "ext" -> shapeRect?.let { r ->
                            val cx = parser.getAttributeValue(null, "cx")?.toFloatOrNull() ?: 0f
                            val cy = parser.getAttributeValue(null, "cy")?.toFloatOrNull() ?: 0f
                            r.right = r.left + cx
                            r.bottom = r.top + cy
                        }
                        "prstGeom" -> {
                            shapeKind = parser.getAttributeValue(null, "prst") ?: "rect"
                        }
                        "ln" -> inLn = true
                        "srgbClr", "schemeClr" -> {
                            val parsed = resolveColorAttr(parser, tag, themeColors)
                            if (parsed != null) {
                                when {
                                    inBg -> {
                                        if (bgColor == Color.WHITE) bgColor = parsed else bgGradientEnd = parsed
                                    }
                                    inRun -> runColor = parsed
                                    inLn -> shapeStroke = parsed
                                    inSp && shapeFill == null -> shapeFill = parsed
                                }
                            }
                        }
                        "blip" -> if (inPic) {
                            val rId = (0 until parser.attributeCount).firstOrNull {
                                parser.getAttributeName(it).endsWith("embed")
                            }?.let { parser.getAttributeValue(it) }
                            val relTarget = rId?.let { rels[it] }
                            if (relTarget != null) {
                                picPath = resolveZipRelativePath(slideBaseDir, relTarget)
                            }
                        }
                        "p" -> if (inSp) {
                            inParagraph = true
                            currentRuns = mutableListOf()
                            currentAlign = Layout.Alignment.ALIGN_NORMAL
                        }
                        "pPr" -> if (inParagraph) {
                            currentAlign = when (parser.getAttributeValue(null, "algn")) {
                                "ctr" -> Layout.Alignment.ALIGN_CENTER
                                "r" -> Layout.Alignment.ALIGN_OPPOSITE
                                else -> Layout.Alignment.ALIGN_NORMAL
                            }
                        }
                        "r" -> if (inParagraph) {
                            inRun = true
                            runFontPt = if (isTitlePlaceholder) 28f else 18f
                            runBold = isTitlePlaceholder
                            runItalic = false
                            runColor = if (isDarkColor(bgColor)) Color.WHITE else Color.parseColor("#1E293B")
                            runText.clear()
                        }
                        "rPr" -> if (inRun) {
                            parser.getAttributeValue(null, "sz")?.toFloatOrNull()?.let { sz ->
                                runFontPt = (sz / 100f).coerceIn(8f, 72f)
                            }
                            parser.getAttributeValue(null, "b")?.let { b ->
                                runBold = b == "1" || b.equals("true", true)
                            }
                            parser.getAttributeValue(null, "i")?.let { itVal ->
                                runItalic = itVal == "1" || itVal.equals("true", true)
                            }
                        }
                        "t" -> if (inRun || inTableCell) inText = true
                    }
                }
                XmlPullParser.TEXT -> {
                    if (inText) {
                        val txt = parser.text.orEmpty()
                        if (inTableCell) currentCellText.append(txt)
                        else if (inRun) runText.append(txt)
                    }
                }
                XmlPullParser.END_TAG -> {
                    when (tag) {
                        "bg" -> inBg = false
                        "ln" -> inLn = false
                        "t" -> inText = false
                        "r" -> if (inRun) {
                            val txt = runText.toString()
                            if (txt.isNotEmpty()) {
                                currentRuns.add(SlideRun(txt, runFontPt, runBold, runItalic, runColor))
                            }
                            inRun = false
                        }
                        "p" -> if (inParagraph) {
                            if (currentRuns.isNotEmpty()) {
                                paragraphs.add(SlideParagraph(currentRuns.toList(), currentAlign))
                            }
                            inParagraph = false
                        }
                        "tc" -> if (inTableCell) {
                            currentTableRow.add(currentCellText.toString().trim())
                            inTableCell = false
                        }
                        "tr" -> if (inTable) {
                            if (currentTableRow.isNotEmpty()) tableRows.add(currentTableRow.toList())
                        }
                        "tbl" -> if (inTable) {
                            val rect = shapeRect
                            if (rect != null && rect.width() > 0f && tableRows.isNotEmpty()) {
                                elements += SlideElement.TableBox(rect, tableRows.toList())
                            }
                            inTable = false
                        }
                        "pic" -> {
                            val rect = shapeRect
                            val path = picPath
                            if (rect != null && path != null && rect.width() > 0f && rect.height() > 0f) {
                                elements += SlideElement.PictureBox(rect, path)
                            }
                            inPic = false
                        }
                        "sp" -> {
                            val rect = shapeRect
                            if (rect != null && (rect.width() > 0f || paragraphs.isNotEmpty())) {
                                val textCombined = paragraphs.joinToString(" ") { p ->
                                    p.runs.joinToString("") { it.text }
                                }.trim()
                                if (firstTitle == null && textCombined.isNotBlank() && isTitlePlaceholder) {
                                    firstTitle = textCombined.take(100)
                                } else if (firstTitle == null && textCombined.isNotBlank()) {
                                    firstTitle = textCombined.lineSequence().firstOrNull()?.take(100)
                                }
                                elements += SlideElement.ShapeBox(
                                    rectEmu = rect,
                                    fillColor = shapeFill,
                                    strokeColor = shapeStroke,
                                    shapeKind = shapeKind,
                                    paragraphs = paragraphs.toList()
                                )
                            }
                            inSp = false
                        }
                    }
                }
            }
            event = parser.next()
        }

        return ParsedSlide(
            title = firstTitle,
            bgColor = bgColor,
            bgGradientEnd = bgGradientEnd,
            elements = elements
        )
    }

    private fun extractPlainTextFromXml(bytes: ByteArray): String? {
        val parser = newPullParser(bytes)
        val sb = StringBuilder()
        var inText = false
        var event = parser.eventType
        while (event != XmlPullParser.END_DOCUMENT) {
            when (event) {
                XmlPullParser.START_TAG -> if (parser.name?.substringAfter(':') == "t") inText = true
                XmlPullParser.TEXT -> if (inText) sb.append(parser.text.orEmpty())
                XmlPullParser.END_TAG -> {
                    val tag = parser.name?.substringAfter(':')
                    if (tag == "t") inText = false
                    else if (tag == "p" && sb.isNotEmpty() && !sb.endsWith("\n")) sb.append('\n')
                }
            }
            event = parser.next()
        }
        return sb.toString().trim().takeIf { it.isNotBlank() }
    }

    private fun resolveColorAttr(
        parser: XmlPullParser,
        tag: String,
        themeColors: Map<String, Int>
    ): Int? {
        val v = parser.getAttributeValue(null, "val") ?: return null
        return if (tag == "srgbClr") {
            parseHexColor(v)
        } else {
            themeColors[v] ?: when (v) {
                "tx1", "dk1" -> Color.parseColor("#111827")
                "bg1", "lt1" -> Color.WHITE
                "accent1" -> Color.parseColor("#00B8D4")
                "accent2" -> Color.parseColor("#F59E0B")
                else -> null
            }
        }
    }

    private fun parseHexColor(hex: String): Int? {
        val clean = hex.trim().removePrefix("#")
        return if (clean.length == 6) {
            runCatching { Color.parseColor("#$clean") }.getOrNull()
        } else null
    }

    private fun isDarkColor(color: Int): Boolean {
        val lum = (0.299 * Color.red(color) + 0.587 * Color.green(color) + 0.114 * Color.blue(color)) / 255.0
        return lum < 0.45
    }

    private fun resolveZipRelativePath(baseDir: String, target: String): String {
        val combined = if (target.startsWith("/")) {
            target.trimStart('/')
        } else {
            "$baseDir$target"
        }
        val parts = mutableListOf<String>()
        for (seg in combined.split('/')) {
            when (seg) {
                "", "." -> Unit
                ".." -> if (parts.isNotEmpty()) parts.removeAt(parts.lastIndex)
                else -> parts.add(seg)
            }
        }
        return parts.joinToString("/")
    }

    private fun extractSlideFileNumber(path: String): Int {
        return path.substringAfterLast("slide").substringBefore('.').toIntOrNull() ?: Int.MAX_VALUE
    }

    private fun newPullParser(bytes: ByteArray): XmlPullParser {
        val factory = XmlPullParserFactory.newInstance().apply {
            isNamespaceAware = false
        }
        return factory.newPullParser().apply {
            setInput(ByteArrayInputStream(bytes), "UTF-8")
        }
    }

    private data class ParsedSlide(
        val title: String? = null,
        val bgColor: Int = Color.WHITE,
        val bgGradientEnd: Int? = null,
        val elements: List<SlideElement> = emptyList(),
        val notes: String? = null
    )

    private data class SlideRun(
        val text: String,
        val fontSizePt: Float,
        val bold: Boolean,
        val italic: Boolean,
        val color: Int
    )

    private data class SlideParagraph(
        val runs: List<SlideRun>,
        val alignment: Layout.Alignment = Layout.Alignment.ALIGN_NORMAL
    )

    private sealed interface SlideElement {
        data class ShapeBox(
            val rectEmu: RectF,
            val fillColor: Int?,
            val strokeColor: Int?,
            val shapeKind: String,
            val paragraphs: List<SlideParagraph>
        ) : SlideElement

        data class PictureBox(
            val rectEmu: RectF,
            val zipPath: String
        ) : SlideElement

        data class TableBox(
            val rectEmu: RectF,
            val rows: List<List<String>>
        ) : SlideElement
    }

    private class CanvasSlideSession(
        override val documentInfo: PresentationDocumentInfo,
        private val slides: List<ParsedSlide>,
        private val zipEntries: Map<String, ByteArray>,
        private val slideWidthEmu: Float,
        private val slideHeightEmu: Float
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
            val slide = slides.getOrNull(slideIndex) ?: return
            if (slide.bgGradientEnd != null) {
                val bgPaint = Paint().apply {
                    shader = LinearGradient(
                        0f, 0f, w.toFloat(), h.toFloat(),
                        slide.bgColor, slide.bgGradientEnd, Shader.TileMode.CLAMP
                    )
                }
                canvas.drawRect(0f, 0f, w.toFloat(), h.toFloat(), bgPaint)
            } else {
                canvas.drawColor(slide.bgColor)
            }

            val scaleX = w.toFloat() / slideWidthEmu.coerceAtLeast(1f)
            val scaleY = h.toFloat() / slideHeightEmu.coerceAtLeast(1f)
            val ptScale = w.toFloat() / documentInfo.slideWidthPt.coerceAtLeast(1f)

            for (elem in slide.elements) {
                when (elem) {
                    is SlideElement.PictureBox -> {
                        val bytes = zipEntries[elem.zipPath] ?: continue
                        val img = runCatching { BitmapFactory.decodeByteArray(bytes, 0, bytes.size) }.getOrNull()
                        if (img != null) {
                            val dst = RectF(
                                elem.rectEmu.left * scaleX,
                                elem.rectEmu.top * scaleY,
                                elem.rectEmu.right * scaleX,
                                elem.rectEmu.bottom * scaleY
                            )
                            canvas.drawBitmap(img, null, dst, Paint(Paint.FILTER_BITMAP_FLAG))
                            img.recycle()
                        }
                    }
                    is SlideElement.TableBox -> drawTable(canvas, elem, scaleX, scaleY, ptScale)
                    is SlideElement.ShapeBox -> drawShape(canvas, elem, scaleX, scaleY, ptScale)
                }
            }
        }

        private fun drawShape(
            canvas: Canvas,
            elem: SlideElement.ShapeBox,
            scaleX: Float,
            scaleY: Float,
            ptScale: Float
        ) {
            val rect = RectF(
                elem.rectEmu.left * scaleX,
                elem.rectEmu.top * scaleY,
                elem.rectEmu.right * scaleX,
                elem.rectEmu.bottom * scaleY
            )
            elem.fillColor?.let { fill ->
                val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    style = Paint.Style.FILL
                    color = fill
                }
                when (elem.shapeKind) {
                    "ellipse" -> canvas.drawOval(rect, paint)
                    "roundRect" -> canvas.drawRoundRect(rect, 14f * ptScale, 14f * ptScale, paint)
                    "triangle" -> {
                        val path = Path().apply {
                            moveTo(rect.centerX(), rect.top)
                            lineTo(rect.right, rect.bottom)
                            lineTo(rect.left, rect.bottom)
                            close()
                        }
                        canvas.drawPath(path, paint)
                    }
                    else -> canvas.drawRect(rect, paint)
                }
            }
            elem.strokeColor?.let { stroke ->
                val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    style = Paint.Style.STROKE
                    strokeWidth = (1.5f * ptScale).coerceAtLeast(1f)
                    color = stroke
                }
                if (elem.shapeKind == "ellipse") canvas.drawOval(rect, paint)
                else canvas.drawRect(rect, paint)
            }

            if (elem.paragraphs.isNotEmpty() && rect.width() > 4f) {
                var curY = rect.top + 4f * ptScale
                val availW = (rect.width() - 8f * ptScale).toInt().coerceAtLeast(8)
                for (p in elem.paragraphs) {
                    val primaryRun = p.runs.firstOrNull() ?: continue
                    val fullLine = p.runs.joinToString("") { it.text }
                    if (fullLine.isBlank()) {
                        curY += primaryRun.fontSizePt * ptScale * 0.6f
                        continue
                    }
                    val style = when {
                        primaryRun.bold && primaryRun.italic -> Typeface.BOLD_ITALIC
                        primaryRun.bold -> Typeface.BOLD
                        primaryRun.italic -> Typeface.ITALIC
                        else -> Typeface.NORMAL
                    }
                    val tp = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
                        color = primaryRun.color
                        textSize = (primaryRun.fontSizePt * ptScale).coerceIn(6f, 96f)
                        typeface = Typeface.create(Typeface.SANS_SERIF, style)
                    }
                    val layout = StaticLayout.Builder.obtain(fullLine, 0, fullLine.length, tp, availW)
                        .setAlignment(p.alignment)
                        .setLineSpacing(0f, 1.12f)
                        .build()
                    canvas.save()
                    canvas.translate(rect.left + 4f * ptScale, curY)
                    layout.draw(canvas)
                    canvas.restore()
                    curY += layout.height + 3f * ptScale
                }
            }
        }

        private fun drawTable(
            canvas: Canvas,
            elem: SlideElement.TableBox,
            scaleX: Float,
            scaleY: Float,
            ptScale: Float
        ) {
            val rect = RectF(
                elem.rectEmu.left * scaleX,
                elem.rectEmu.top * scaleY,
                elem.rectEmu.right * scaleX,
                elem.rectEmu.bottom * scaleY
            )
            val rowCount = elem.rows.size.coerceAtLeast(1)
            val colCount = elem.rows.maxOfOrNull { it.size }?.coerceAtLeast(1) ?: 1
            val cellW = rect.width() / colCount
            val cellH = (rect.height() / rowCount).coerceAtLeast(18f * ptScale)

            val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.STROKE
                strokeWidth = (1f * ptScale).coerceAtLeast(1f)
                color = Color.parseColor("#CBD5E1")
            }
            val headerBgPaint = Paint().apply { color = Color.parseColor("#E2E8F0") }
            val textPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.parseColor("#0F172A")
                textSize = (11f * ptScale).coerceIn(6f, 22f)
            }

            elem.rows.forEachIndexed { rIdx, cols ->
                cols.forEachIndexed { cIdx, cellText ->
                    val cellRect = RectF(
                        rect.left + cIdx * cellW,
                        rect.top + rIdx * cellH,
                        rect.left + (cIdx + 1) * cellW,
                        rect.top + (rIdx + 1) * cellH
                    )
                    if (rIdx == 0) canvas.drawRect(cellRect, headerBgPaint)
                    canvas.drawRect(cellRect, borderPaint)
                    if (cellText.isNotBlank() && cellRect.width() > 6f) {
                        val layout = StaticLayout.Builder.obtain(
                            cellText, 0, cellText.length, textPaint,
                            (cellRect.width() - 6f * ptScale).toInt().coerceAtLeast(4)
                        ).build()
                        canvas.save()
                        canvas.translate(cellRect.left + 3f * ptScale, cellRect.top + 3f * ptScale)
                        layout.draw(canvas)
                        canvas.restore()
                    }
                }
            }
        }

        override fun close() = Unit
    }

    companion object {
        private const val EMU_PER_POINT = 12_700f
        private const val MAX_ZIP_ENTRIES = 2_500
        private const val MAX_ENTRY_BYTES = 24L * 1024L * 1024L
        private const val MAX_TOTAL_BYTES = 128L * 1024L * 1024L
    }
}
