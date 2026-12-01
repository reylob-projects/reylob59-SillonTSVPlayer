package com.example.chapter

import com.example.model.Chapter
import java.nio.ByteBuffer
import java.nio.channels.SeekableByteChannel
import kotlin.math.min

/**
 * Parses Matroska (MKV / WebM) EBML Chapters elements (`0x1043A770`) directly from a
 * [SeekableByteChannel], skipping media `Cluster` payloads in O(1) without buffering video frames.
 */
object MkvChapterParser {

    private const val ID_EBML_HEADER = 0x1A45DFA3L
    private const val ID_SEGMENT = 0x18538067L
    private const val ID_SEEK_HEAD = 0x114D9B74L
    private const val ID_SEEK = 0x4DBBL
    private const val ID_SEEK_ID = 0x53ABL
    private const val ID_SEEK_POSITION = 0x53ACL
    private const val ID_CHAPTERS = 0x1043A770L
    private const val ID_EDITION_ENTRY = 0x45B9L
    private const val ID_CHAPTER_ATOM = 0xB6L
    private const val ID_CHAPTER_UID = 0x73C4L
    private const val ID_CHAPTER_TIME_START = 0x91L
    private const val ID_CHAPTER_TIME_END = 0x92L
    private const val ID_CHAPTER_FLAG_HIDDEN = 0x98L
    private const val ID_CHAPTER_DISPLAY = 0x80L
    private const val ID_CHAP_STRING = 0x85L
    private const val ID_CHAP_LANGUAGE = 0x437CL

    private data class EbmlElementHeader(
        val id: Long,
        val size: Long,
        val isUnknownSize: Boolean,
        val headerSize: Int
    )

    fun parse(channel: SeekableByteChannel, videoUri: String): List<Chapter> {
        val fileSize = channel.size()
        if (fileSize < 4L) return emptyList()

        channel.position(0L)
        val first = readElementHeader(channel, fileSize) ?: return emptyList()
        if (first.id != ID_EBML_HEADER) return emptyList()

        // Skip EBML header payload
        if (!first.isUnknownSize) {
            val nextPos = channel.position() + first.size
            if (nextPos >= fileSize) return emptyList()
            channel.position(nextPos)
        }

        // Locate Segment
        while (channel.position() < fileSize) {
            val el = readElementHeader(channel, fileSize) ?: break
            val payloadStart = channel.position()
            val payloadEnd = if (el.isUnknownSize) fileSize else min(fileSize, payloadStart + el.size)
            if (el.id == ID_SEGMENT) {
                return parseSegment(channel, payloadStart, payloadEnd, videoUri)
            }
            if (el.isUnknownSize || payloadEnd <= payloadStart) break
            channel.position(payloadEnd)
        }
        return emptyList()
    }

    private fun parseSegment(
        channel: SeekableByteChannel,
        segmentStart: Long,
        segmentEnd: Long,
        videoUri: String
    ): List<Chapter> {
        val chapters = mutableListOf<Chapter>()
        val seekOffsets = mutableListOf<Long>()

        channel.position(segmentStart)
        var iterations = 0
        while (channel.position() < segmentEnd && iterations < 50_000) {
            iterations++
            val el = readElementHeader(channel, segmentEnd) ?: break
            val payloadStart = channel.position()
            val payloadEnd = if (el.isUnknownSize) segmentEnd else min(segmentEnd, payloadStart + el.size)

            when (el.id) {
                ID_CHAPTERS -> {
                    chapters.addAll(parseChaptersElement(channel, payloadEnd, videoUri))
                    if (chapters.isNotEmpty()) return chapters
                }
                ID_SEEK_HEAD -> {
                    parseSeekHeadForChapters(channel, payloadEnd)?.let { relPos ->
                        val absPos = segmentStart + relPos
                        if (absPos in segmentStart until segmentEnd) {
                            seekOffsets.add(absPos)
                        }
                    }
                }
            }

            if (el.isUnknownSize) {
                // Unknown size inside segment (rare outside Cluster); stop scanning sequentially
                break
            }
            if (payloadEnd <= payloadStart) break
            channel.position(payloadEnd)
        }

        // If Chapters wasn't encountered in sequential scan (e.g., behind unknown-size element), check SeekHead target
        for (absPos in seekOffsets) {
            channel.position(absPos)
            val el = readElementHeader(channel, segmentEnd) ?: continue
            val payloadEnd = if (el.isUnknownSize) segmentEnd else min(segmentEnd, channel.position() + el.size)
            if (el.id == ID_CHAPTERS) {
                chapters.addAll(parseChaptersElement(channel, payloadEnd, videoUri))
                if (chapters.isNotEmpty()) return chapters
            }
        }

        return chapters
    }

    private fun parseSeekHeadForChapters(channel: SeekableByteChannel, endPos: Long): Long? {
        while (channel.position() < endPos) {
            val el = readElementHeader(channel, endPos) ?: break
            val payloadStart = channel.position()
            val payloadEnd = if (el.isUnknownSize) endPos else min(endPos, payloadStart + el.size)
            if (el.id == ID_SEEK) {
                var seekId: Long? = null
                var seekPos: Long? = null
                while (channel.position() < payloadEnd) {
                    val sub = readElementHeader(channel, payloadEnd) ?: break
                    val subEnd = if (sub.isUnknownSize) payloadEnd else min(payloadEnd, channel.position() + sub.size)
                    when (sub.id) {
                        ID_SEEK_ID -> seekId = readUnsignedInt(channel, sub.size.toInt())
                        ID_SEEK_POSITION -> seekPos = readUnsignedInt(channel, sub.size.toInt())
                    }
                    channel.position(subEnd)
                }
                if (seekId == ID_CHAPTERS && seekPos != null) {
                    return seekPos
                }
            }
            if (payloadEnd <= payloadStart) break
            channel.position(payloadEnd)
        }
        return null
    }

    private fun parseChaptersElement(
        channel: SeekableByteChannel,
        endPos: Long,
        videoUri: String
    ): List<Chapter> {
        val result = mutableListOf<Chapter>()
        while (channel.position() < endPos) {
            val el = readElementHeader(channel, endPos) ?: break
            val payloadStart = channel.position()
            val payloadEnd = if (el.isUnknownSize) endPos else min(endPos, payloadStart + el.size)
            if (el.id == ID_EDITION_ENTRY) {
                val editionChapters = parseEditionEntry(channel, payloadEnd, videoUri, result.size)
                result.addAll(editionChapters)
                // Use the first non-empty edition by default (standard Matroska behavior)
                if (result.isNotEmpty()) return result
            }
            if (payloadEnd <= payloadStart) break
            channel.position(payloadEnd)
        }
        return result
    }

    private fun parseEditionEntry(
        channel: SeekableByteChannel,
        endPos: Long,
        videoUri: String,
        baseIndex: Int
    ): List<Chapter> {
        val result = mutableListOf<Chapter>()
        var idx = baseIndex
        while (channel.position() < endPos) {
            val el = readElementHeader(channel, endPos) ?: break
            val payloadStart = channel.position()
            val payloadEnd = if (el.isUnknownSize) endPos else min(endPos, payloadStart + el.size)
            if (el.id == ID_CHAPTER_ATOM) {
                parseChapterAtom(channel, payloadEnd, videoUri, idx)?.let {
                    result.add(it)
                    idx++
                }
            }
            if (payloadEnd <= payloadStart) break
            channel.position(payloadEnd)
        }
        return result
    }

    private fun parseChapterAtom(
        channel: SeekableByteChannel,
        endPos: Long,
        videoUri: String,
        index: Int
    ): Chapter? {
        var uid: Long? = null
        var timeStartNs: Long? = null
        var timeEndNs: Long? = null
        var isHidden = false
        var bestTitle: String? = null
        var bestLanguage: String? = null

        while (channel.position() < endPos) {
            val el = readElementHeader(channel, endPos) ?: break
            val payloadStart = channel.position()
            val payloadEnd = if (el.isUnknownSize) endPos else min(endPos, payloadStart + el.size)

            when (el.id) {
                ID_CHAPTER_UID -> uid = readUnsignedInt(channel, el.size.toInt())
                ID_CHAPTER_TIME_START -> timeStartNs = readUnsignedInt(channel, el.size.toInt())
                ID_CHAPTER_TIME_END -> timeEndNs = readUnsignedInt(channel, el.size.toInt())
                ID_CHAPTER_FLAG_HIDDEN -> isHidden = (readUnsignedInt(channel, el.size.toInt()) ?: 0L) == 1L
                ID_CHAPTER_DISPLAY -> {
                    val (title, lang) = parseChapterDisplay(channel, payloadEnd)
                    if (!title.isNullOrBlank()) {
                        if (bestTitle == null || (lang == "eng" && bestLanguage != "eng")) {
                            bestTitle = title
                            bestLanguage = lang
                        }
                    }
                }
            }
            if (payloadEnd <= payloadStart) break
            channel.position(payloadEnd)
        }

        if (isHidden) return null
        val startNs = timeStartNs ?: return null
        val startMs = startNs / 1_000_000L
        val endMs = timeEndNs?.let { it / 1_000_000L }

        return Chapter(
            id = "mkv_${uid ?: index}_$startMs",
            videoUri = videoUri,
            title = bestTitle?.trim().orEmpty(),
            startTimeMs = startMs,
            endTimeMs = endMs,
            isManual = false,
            orderIndex = index
        )
    }

    private fun parseChapterDisplay(
        channel: SeekableByteChannel,
        endPos: Long
    ): Pair<String?, String?> {
        var title: String? = null
        var lang: String? = null
        while (channel.position() < endPos) {
            val el = readElementHeader(channel, endPos) ?: break
            val payloadStart = channel.position()
            val payloadEnd = if (el.isUnknownSize) endPos else min(endPos, payloadStart + el.size)
            when (el.id) {
                ID_CHAP_STRING -> title = readUtf8String(channel, el.size.toInt())
                ID_CHAP_LANGUAGE -> lang = readUtf8String(channel, el.size.toInt())
            }
            if (payloadEnd <= payloadStart) break
            channel.position(payloadEnd)
        }
        return title to lang
    }

    private fun readElementHeader(channel: SeekableByteChannel, limit: Long): EbmlElementHeader? {
        if (channel.position() >= limit) return null
        val idPair = readVint(channel, limit, maskMarkerBit = false) ?: return null
        val sizePair = readVint(channel, limit, maskMarkerBit = true) ?: return null

        val allOnesMask = (1L shl (7 * sizePair.second)) - 1L
        val isUnknownSize = sizePair.first == allOnesMask
        return EbmlElementHeader(
            id = idPair.first,
            size = sizePair.first,
            isUnknownSize = isUnknownSize,
            headerSize = idPair.second + sizePair.second
        )
    }

    private fun readVint(
        channel: SeekableByteChannel,
        limit: Long,
        maskMarkerBit: Boolean
    ): Pair<Long, Int>? {
        if (channel.position() >= limit) return null
        val firstBuf = ByteBuffer.allocate(1)
        if (channel.read(firstBuf) != 1) return null
        val firstByte = firstBuf.get(0).toInt() and 0xFF
        if (firstByte == 0) return null

        var length = 1
        var mask = 0x80
        while (length <= 8 && (firstByte and mask) == 0) {
            mask = mask shr 1
            length++
        }
        if (length > 8 || channel.position() + (length - 1) > limit) return null

        var value = if (maskMarkerBit) {
            (firstByte and (mask - 1)).toLong()
        } else {
            firstByte.toLong()
        }

        if (length > 1) {
            val rest = ByteBuffer.allocate(length - 1)
            if (channel.read(rest) != length - 1) return null
            rest.flip()
            for (i in 0 until length - 1) {
                value = (value shl 8) or (rest.get(i).toLong() and 0xFFL)
            }
        }
        return value to length
    }

    private fun readUnsignedInt(channel: SeekableByteChannel, size: Int): Long? {
        if (size <= 0 || size > 8) return null
        val buf = ByteBuffer.allocate(size)
        if (channel.read(buf) != size) return null
        buf.flip()
        var value = 0L
        for (i in 0 until size) {
            value = (value shl 8) or (buf.get(i).toLong() and 0xFFL)
        }
        return value
    }

    private fun readUtf8String(channel: SeekableByteChannel, size: Int): String? {
        if (size < 0 || size > 65_536) return null
        if (size == 0) return ""
        val buf = ByteBuffer.allocate(size)
        if (channel.read(buf) != size) return null
        return String(buf.array(), Charsets.UTF_8).trimEnd('\u0000')
    }
}
