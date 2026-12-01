package com.example.presentation

import android.content.Context
import android.net.Uri
import org.xmlpull.v1.XmlPullParser
import org.xmlpull.v1.XmlPullParserFactory
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileInputStream
import java.util.zip.ZipInputStream

internal data class OoxmlPackageMetadata(
    val isEncrypted: Boolean = false,
    val hasVbaMacros: Boolean = false,
    val slideTitles: Map<Int, String> = emptyMap(),
    val slideNotes: Map<Int, String> = emptyMap()
)

/**
 * Lightweight bounded OOXML metadata reader used alongside `@aiden0z/pptx-renderer` to detect
 * encrypted packages, strip/flag VBA macro binaries, and extract speaker notes & slide titles.
 */
internal object OoxmlMetadataExtractor {

    private const val MAX_ENTRIES = 2_500
    private const val MAX_XML_ENTRY_BYTES = 8L * 1024L * 1024L

    fun inspect(context: Context, uri: Uri): OoxmlPackageMetadata {
        val rawStream = runCatching {
            if (uri.scheme == "file") {
                FileInputStream(File(uri.path ?: return@runCatching null))
            } else {
                context.contentResolver.openInputStream(uri)
            }
        }.getOrNull() ?: return OoxmlPackageMetadata()

        var isEncrypted = false
        var hasVba = false
        val xmlEntries = linkedMapOf<String, ByteArray>()

        runCatching {
            ZipInputStream(rawStream).use { zis ->
                var entry = zis.nextEntry
                var count = 0
                val buffer = ByteArray(8192)
                while (entry != null && count < MAX_ENTRIES) {
                    count++
                    if (!entry.isDirectory) {
                        val name = entry.name.trimStart('/')
                        if (!name.contains("..")) {
                            if (name == "EncryptedPackage" || name == "EncryptionInfo") {
                                isEncrypted = true
                            }
                            if (name.endsWith("vbaProject.bin", ignoreCase = true) ||
                                name.contains("/embeddings/", ignoreCase = true)
                            ) {
                                hasVba = true
                            }
                            val wantsXml = name == "ppt/presentation.xml" ||
                                name == "ppt/_rels/presentation.xml.rels" ||
                                (name.startsWith("ppt/slides/") && (name.endsWith(".xml") || name.endsWith(".rels"))) ||
                                (name.startsWith("ppt/notesSlides/") && name.endsWith(".xml"))

                            if (wantsXml) {
                                val baos = ByteArrayOutputStream()
                                var readTotal = 0L
                                while (true) {
                                    val r = zis.read(buffer)
                                    if (r <= 0) break
                                    readTotal += r
                                    if (readTotal > MAX_XML_ENTRY_BYTES) break
                                    baos.write(buffer, 0, r)
                                }
                                if (readTotal <= MAX_XML_ENTRY_BYTES) {
                                    xmlEntries[name] = baos.toByteArray()
                                }
                            }
                        }
                    }
                    zis.closeEntry()
                    entry = zis.nextEntry
                }
            }
        }

        if (isEncrypted) {
            return OoxmlPackageMetadata(isEncrypted = true, hasVbaMacros = hasVba)
        }

        val presRels = parseRelationships(xmlEntries["ppt/_rels/presentation.xml.rels"])
        val slideRelIds = xmlEntries["ppt/presentation.xml"]?.let(::parseSlideRelIds).orEmpty()
        val slidePaths = if (slideRelIds.isNotEmpty()) {
            slideRelIds.mapNotNull { rId -> presRels[rId]?.let { resolveZipPath("ppt/", it) } }
        } else {
            xmlEntries.keys
                .filter { it.startsWith("ppt/slides/slide") && it.endsWith(".xml") }
                .sortedBy { it.substringAfterLast("slide").substringBefore('.').toIntOrNull() ?: Int.MAX_VALUE }
        }

        val titles = mutableMapOf<Int, String>()
        val notes = mutableMapOf<Int, String>()

        slidePaths.forEachIndexed { idx, slidePath ->
            xmlEntries[slidePath]?.let(::extractSlideTitle)?.let { titles[idx] = it }
            val relsPath = slidePath.substringBeforeLast('/') + "/_rels/" +
                slidePath.substringAfterLast('/') + ".rels"
            val slideRels = parseRelationships(xmlEntries[relsPath])
            val notesTarget = slideRels.values.firstOrNull { it.contains("notesSlide") }
                ?.let { resolveZipPath(slidePath.substringBeforeLast('/') + "/", it) }
            notesTarget?.let { xmlEntries[it] }?.let(::extractPlainText)?.let {
                notes[idx] = it
            }
        }

        return OoxmlPackageMetadata(
            isEncrypted = false,
            hasVbaMacros = hasVba,
            slideTitles = titles,
            slideNotes = notes
        )
    }

    private fun parseSlideRelIds(bytes: ByteArray): List<String> {
        val ids = mutableListOf<String>()
        val parser = newParser(bytes)
        var event = parser.eventType
        while (event != XmlPullParser.END_DOCUMENT) {
            if (event == XmlPullParser.START_TAG && parser.name?.substringAfter(':') == "sldId") {
                val rId = (0 until parser.attributeCount).firstOrNull {
                    parser.getAttributeName(it).endsWith("id") && parser.getAttributeName(it) != "id"
                }?.let { parser.getAttributeValue(it) }
                    ?: parser.getAttributeValue(null, "r:id")
                if (!rId.isNullOrBlank()) ids.add(rId)
            }
            event = parser.next()
        }
        return ids
    }

    private fun parseRelationships(bytes: ByteArray?): Map<String, String> {
        if (bytes == null) return emptyMap()
        val map = linkedMapOf<String, String>()
        val parser = newParser(bytes)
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

    private fun extractSlideTitle(bytes: ByteArray): String? {
        val parser = newParser(bytes)
        var inSp = false
        var isTitlePh = false
        var firstTitle: String? = null
        var firstAnyText: String? = null
        val shapeText = StringBuilder()
        var inText = false

        var event = parser.eventType
        while (event != XmlPullParser.END_DOCUMENT) {
            val tag = parser.name?.substringAfter(':').orEmpty()
            when (event) {
                XmlPullParser.START_TAG -> when (tag) {
                    "sp" -> {
                        inSp = true
                        isTitlePh = false
                        shapeText.clear()
                    }
                    "ph" -> if (inSp) {
                        val t = parser.getAttributeValue(null, "type").orEmpty()
                        if (t == "title" || t == "ctrTitle") isTitlePh = true
                    }
                    "t" -> if (inSp) inText = true
                }
                XmlPullParser.TEXT -> if (inText) shapeText.append(parser.text.orEmpty())
                XmlPullParser.END_TAG -> when (tag) {
                    "t" -> inText = false
                    "p" -> if (inSp && shapeText.isNotEmpty() && !shapeText.endsWith(" ")) shapeText.append(' ')
                    "sp" -> {
                        val txt = shapeText.toString().trim()
                        if (txt.isNotBlank()) {
                            if (isTitlePh && firstTitle == null) {
                                firstTitle = txt.take(100)
                                break
                            }
                            if (firstAnyText == null) {
                                firstAnyText = txt.lineSequence().firstOrNull()?.take(100)
                            }
                        }
                        inSp = false
                    }
                }
            }
            event = parser.next()
        }
        return firstTitle ?: firstAnyText
    }

    private fun extractPlainText(bytes: ByteArray): String? {
        val parser = newParser(bytes)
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

    private fun resolveZipPath(baseDir: String, target: String): String {
        val combined = if (target.startsWith("/")) target.trimStart('/') else "$baseDir$target"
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

    private fun newParser(bytes: ByteArray): XmlPullParser {
        return XmlPullParserFactory.newInstance().apply {
            isNamespaceAware = false
        }.newPullParser().apply {
            setInput(ByteArrayInputStream(bytes), "UTF-8")
        }
    }
}
