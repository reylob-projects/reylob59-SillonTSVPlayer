package com.example.chapter

import com.example.model.Chapter
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.channels.SeekableByteChannel
import kotlin.math.min

/**
 * Parses MP4 / M4V / MOV embedded chapters from:
 * 1. Nero-style `moov -> udta -> chpl` atoms.
 * 2. QuickTime `tref -> chap` text chapter tracks (`trak -> mdia -> minf -> stbl`).
 */
object Mp4ChapterParser {

    private data class BoxHeader(
        val type: String,
        val payloadStart: Long,
        val boxEnd: Long
    )

    private data class QuickTimeTrack(
        val trackId: Int,
        val handlerType: String?,
        val chapterTrackIds: List<Int>,
        val timescale: Long,
        val sttsEntries: List<Pair<Int, Int>>, // (sampleCount, sampleDelta)
        val stscEntries: List<Triple<Int, Int, Int>>, // (firstChunk, samplesPerChunk, descIdx)
        val chunkOffsets: List<Long>,
        val sampleSizes: List<Int>
    )

    fun parse(channel: SeekableByteChannel, videoUri: String): List<Chapter> {
        val fileSize = channel.size()
        if (fileSize < 8L) return emptyList()

        channel.position(0L)
        while (channel.position() < fileSize) {
            val box = readBoxHeader(channel, fileSize) ?: break
            if (box.type == "moov") {
                return parseMoov(channel, box.payloadStart, box.boxEnd, videoUri)
            }
            if (box.boxEnd <= box.payloadStart - 8L) break
            channel.position(box.boxEnd)
        }
        return emptyList()
    }

    private fun parseMoov(
        channel: SeekableByteChannel,
        start: Long,
        end: Long,
        videoUri: String
    ): List<Chapter> {
        val neroChapters = mutableListOf<Chapter>()
        val tracks = mutableListOf<QuickTimeTrack>()

        channel.position(start)
        while (channel.position() < end) {
            val box = readBoxHeader(channel, end) ?: break
            when (box.type) {
                "udta" -> {
                    neroChapters.addAll(parseUdta(channel, box.payloadStart, box.boxEnd, videoUri))
                }
                "trak" -> {
                    parseTrak(channel, box.payloadStart, box.boxEnd)?.let { tracks.add(it) }
                }
            }
            channel.position(box.boxEnd)
        }

        if (neroChapters.isNotEmpty()) return neroChapters

        // Fallback to QuickTime `tref/chap` text track
        val referencedChapterIds = tracks.flatMap { it.chapterTrackIds }.toSet()
        val chapterTrack = tracks.firstOrNull { it.trackId in referencedChapterIds }
            ?: tracks.firstOrNull { it.handlerType == "text" && it.sampleSizes.isNotEmpty() }
            ?: return emptyList()

        return readQuickTimeChapterTrack(channel, chapterTrack, videoUri)
    }

    private fun parseUdta(
        channel: SeekableByteChannel,
        start: Long,
        end: Long,
        videoUri: String
    ): List<Chapter> {
        channel.position(start)
        while (channel.position() < end) {
            val box = readBoxHeader(channel, end) ?: break
            if (box.type == "chpl") {
                return parseChpl(channel, box.payloadStart, box.boxEnd, videoUri)
            }
            channel.position(box.boxEnd)
        }
        return emptyList()
    }

    private fun parseChpl(
        channel: SeekableByteChannel,
        start: Long,
        end: Long,
        videoUri: String
    ): List<Chapter> {
        val payloadLen = (end - start).toInt()
        if (payloadLen < 5) return emptyList()

        channel.position(start)
        val buf = ByteBuffer.allocate(min(payloadLen, 1_048_576)).order(ByteOrder.BIG_ENDIAN)
        val read = channel.read(buf)
        if (read < 5) return emptyList()
        buf.flip()

        val version = buf.get().toInt() and 0xFF
        buf.position(buf.position() + 3) // flags

        val count = if (version == 1) {
            if (buf.remaining() < 5) return emptyList()
            buf.get() // reserved byte
            buf.int
        } else {
            if (buf.remaining() < 1) return emptyList()
            buf.get().toInt() and 0xFF
        }

        val chapters = mutableListOf<Chapter>()
        for (i in 0 until count.coerceAtMost(5000)) {
            if (buf.remaining() < 9) break
            // Nero timestamps are in 100-nanosecond units
            val timestamp100Ns = buf.long
            val startMs = timestamp100Ns / 10_000L
            val titleLen = buf.get().toInt() and 0xFF
            if (buf.remaining() < titleLen) break
            val titleBytes = ByteArray(titleLen)
            buf.get(titleBytes)
            val title = String(titleBytes, Charsets.UTF_8).trimEnd('\u0000')
            chapters.add(
                Chapter(
                    id = "mp4_chpl_${i}_$startMs",
                    videoUri = videoUri,
                    title = title,
                    startTimeMs = startMs,
                    endTimeMs = null,
                    isManual = false,
                    orderIndex = i
                )
            )
        }
        return chapters
    }

    private fun parseTrak(channel: SeekableByteChannel, start: Long, end: Long): QuickTimeTrack? {
        var trackId = -1
        var handlerType: String? = null
        val chapterIds = mutableListOf<Int>()
        var timescale = 1000L
        var stts = emptyList<Pair<Int, Int>>()
        var stsc = emptyList<Triple<Int, Int, Int>>()
        var offsets = emptyList<Long>()
        var sampleSizes = emptyList<Int>()

        channel.position(start)
        while (channel.position() < end) {
            val box = readBoxHeader(channel, end) ?: break
            when (box.type) {
                "tkhd" -> {
                    val data = readBoxBytes(channel, box.payloadStart, box.boxEnd)
                    if (data != null && data.remaining() >= 24) {
                        val version = data.get().toInt() and 0xFF
                        data.position(data.position() + 3)
                        if (version == 1 && data.remaining() >= 20) {
                            data.position(data.position() + 16)
                            trackId = data.int
                        } else if (data.remaining() >= 12) {
                            data.position(data.position() + 8)
                            trackId = data.int
                        }
                    }
                }
                "tref" -> {
                    channel.position(box.payloadStart)
                    while (channel.position() < box.boxEnd) {
                        val sub = readBoxHeader(channel, box.boxEnd) ?: break
                        if (sub.type == "chap") {
                            val data = readBoxBytes(channel, sub.payloadStart, sub.boxEnd)
                            if (data != null) {
                                while (data.remaining() >= 4) {
                                    chapterIds.add(data.int)
                                }
                            }
                        }
                        channel.position(sub.boxEnd)
                    }
                }
                "mdia" -> {
                    channel.position(box.payloadStart)
                    while (channel.position() < box.boxEnd) {
                        val sub = readBoxHeader(channel, box.boxEnd) ?: break
                        when (sub.type) {
                            "mdhd" -> {
                                val data = readBoxBytes(channel, sub.payloadStart, sub.boxEnd)
                                if (data != null && data.remaining() >= 20) {
                                    val version = data.get().toInt() and 0xFF
                                    data.position(data.position() + 3)
                                    timescale = if (version == 1 && data.remaining() >= 20) {
                                        data.position(data.position() + 16)
                                        data.int.toLong() and 0xFFFFFFFFL
                                    } else if (data.remaining() >= 12) {
                                        data.position(data.position() + 8)
                                        data.int.toLong() and 0xFFFFFFFFL
                                    } else {
                                        1000L
                                    }
                                }
                            }
                            "hdlr" -> {
                                val data = readBoxBytes(channel, sub.payloadStart, sub.boxEnd)
                                if (data != null && data.remaining() >= 12) {
                                    data.position(data.position() + 8)
                                    val typeBytes = ByteArray(4)
                                    data.get(typeBytes)
                                    handlerType = String(typeBytes, Charsets.US_ASCII)
                                }
                            }
                            "minf" -> {
                                val stblResult = parseMinfForStbl(channel, sub.payloadStart, sub.boxEnd)
                                stts = stblResult.stts
                                stsc = stblResult.stsc
                                offsets = stblResult.offsets
                                sampleSizes = stblResult.sampleSizes
                            }
                        }
                        channel.position(sub.boxEnd)
                    }
                }
            }
            channel.position(box.boxEnd)
        }

        if (trackId <= 0) return null
        return QuickTimeTrack(
            trackId = trackId,
            handlerType = handlerType,
            chapterTrackIds = chapterIds,
            timescale = timescale.coerceAtLeast(1L),
            sttsEntries = stts,
            stscEntries = stsc,
            chunkOffsets = offsets,
            sampleSizes = sampleSizes
        )
    }

    private data class StblData(
        val stts: List<Pair<Int, Int>> = emptyList(),
        val stsc: List<Triple<Int, Int, Int>> = emptyList(),
        val offsets: List<Long> = emptyList(),
        val sampleSizes: List<Int> = emptyList()
    )

    private fun parseMinfForStbl(channel: SeekableByteChannel, start: Long, end: Long): StblData {
        channel.position(start)
        while (channel.position() < end) {
            val box = readBoxHeader(channel, end) ?: break
            if (box.type == "stbl") {
                var stts = emptyList<Pair<Int, Int>>()
                var stsc = emptyList<Triple<Int, Int, Int>>()
                var offsets = emptyList<Long>()
                var sizes = emptyList<Int>()
                channel.position(box.payloadStart)
                while (channel.position() < box.boxEnd) {
                    val sub = readBoxHeader(channel, box.boxEnd) ?: break
                    when (sub.type) {
                        "stts" -> stts = parseStts(channel, sub.payloadStart, sub.boxEnd)
                        "stsc" -> stsc = parseStsc(channel, sub.payloadStart, sub.boxEnd)
                        "stco" -> offsets = parseStco(channel, sub.payloadStart, sub.boxEnd)
                        "co64" -> offsets = parseCo64(channel, sub.payloadStart, sub.boxEnd)
                        "stsz" -> sizes = parseStsz(channel, sub.payloadStart, sub.boxEnd)
                    }
                    channel.position(sub.boxEnd)
                }
                return StblData(stts, stsc, offsets, sizes)
            }
            channel.position(box.boxEnd)
        }
        return StblData()
    }

    private fun parseStts(channel: SeekableByteChannel, start: Long, end: Long): List<Pair<Int, Int>> {
        val data = readBoxBytes(channel, start, end) ?: return emptyList()
        if (data.remaining() < 8) return emptyList()
        data.position(data.position() + 4)
        val count = data.int.coerceIn(0, 10_000)
        return buildList(count) {
            repeat(count) {
                if (data.remaining() >= 8) {
                    add(data.int to data.int)
                }
            }
        }
    }

    private fun parseStsc(channel: SeekableByteChannel, start: Long, end: Long): List<Triple<Int, Int, Int>> {
        val data = readBoxBytes(channel, start, end) ?: return emptyList()
        if (data.remaining() < 8) return emptyList()
        data.position(data.position() + 4)
        val count = data.int.coerceIn(0, 10_000)
        return buildList(count) {
            repeat(count) {
                if (data.remaining() >= 12) {
                    add(Triple(data.int, data.int, data.int))
                }
            }
        }
    }

    private fun parseStco(channel: SeekableByteChannel, start: Long, end: Long): List<Long> {
        val data = readBoxBytes(channel, start, end) ?: return emptyList()
        if (data.remaining() < 8) return emptyList()
        data.position(data.position() + 4)
        val count = data.int.coerceIn(0, 20_000)
        return buildList(count) {
            repeat(count) {
                if (data.remaining() >= 4) {
                    add(data.int.toLong() and 0xFFFFFFFFL)
                }
            }
        }
    }

    private fun parseCo64(channel: SeekableByteChannel, start: Long, end: Long): List<Long> {
        val data = readBoxBytes(channel, start, end) ?: return emptyList()
        if (data.remaining() < 8) return emptyList()
        data.position(data.position() + 4)
        val count = data.int.coerceIn(0, 20_000)
        return buildList(count) {
            repeat(count) {
                if (data.remaining() >= 8) {
                    add(data.long)
                }
            }
        }
    }

    private fun parseStsz(channel: SeekableByteChannel, start: Long, end: Long): List<Int> {
        val data = readBoxBytes(channel, start, end) ?: return emptyList()
        if (data.remaining() < 12) return emptyList()
        data.position(data.position() + 4)
        val constantSize = data.int
        val count = data.int.coerceIn(0, 20_000)
        if (constantSize > 0) {
            return List(count) { constantSize }
        }
        return buildList(count) {
            repeat(count) {
                if (data.remaining() >= 4) add(data.int)
            }
        }
    }

    private fun readQuickTimeChapterTrack(
        channel: SeekableByteChannel,
        track: QuickTimeTrack,
        videoUri: String
    ): List<Chapter> {
        if (track.sampleSizes.isEmpty() || track.chunkOffsets.isEmpty()) return emptyList()

        // Expand sample durations from stts
        val durations = mutableListOf<Long>()
        for ((sampleCount, delta) in track.sttsEntries) {
            repeat(sampleCount.coerceIn(0, 10_000)) {
                durations.add(delta.toLong() and 0xFFFFFFFFL)
            }
        }

        // Compute offset for each sample via stsc + chunkOffsets
        val sampleOffsets = mutableListOf<Long>()
        var sampleIdx = 0
        for (chunkIdx in track.chunkOffsets.indices) {
            val chunkNumber = chunkIdx + 1
            val samplesInChunk = findSamplesInChunk(track.stscEntries, chunkNumber)
            var currentOffset = track.chunkOffsets[chunkIdx]
            for (s in 0 until samplesInChunk) {
                if (sampleIdx >= track.sampleSizes.size) break
                sampleOffsets.add(currentOffset)
                currentOffset += track.sampleSizes[sampleIdx]
                sampleIdx++
            }
        }

        val fileSize = channel.size()
        val chapters = mutableListOf<Chapter>()
        var accumulatedTicks = 0L

        for (i in sampleOffsets.indices) {
            val offset = sampleOffsets[i]
            val size = track.sampleSizes.getOrNull(i) ?: break
            val startMs = (accumulatedTicks * 1000L) / track.timescale
            val deltaTicks = durations.getOrNull(i) ?: 0L
            accumulatedTicks += deltaTicks
            val endMs = if (deltaTicks > 0) (accumulatedTicks * 1000L) / track.timescale else null

            if (size >= 2 && size <= 4096 && offset >= 0 && offset + size <= fileSize) {
                channel.position(offset)
                val buf = ByteBuffer.allocate(size).order(ByteOrder.BIG_ENDIAN)
                if (channel.read(buf) == size) {
                    buf.flip()
                    val textLen = buf.short.toInt() and 0xFFFF
                    if (textLen > 0 && textLen <= buf.remaining()) {
                        val textBytes = ByteArray(textLen)
                        buf.get(textBytes)
                        val title = decodeQuickTimeText(textBytes)
                        chapters.add(
                            Chapter(
                                id = "mp4_qt_${i}_$startMs",
                                videoUri = videoUri,
                                title = title,
                                startTimeMs = startMs,
                                endTimeMs = endMs,
                                isManual = false,
                                orderIndex = i
                            )
                        )
                    }
                }
            }
        }
        return chapters
    }

    private fun decodeQuickTimeText(bytes: ByteArray): String {
        return if (bytes.size >= 2 && bytes[0] == 0xFE.toByte() && bytes[1] == 0xFF.toByte()) {
            String(bytes, 2, bytes.size - 2, Charsets.UTF_16BE).trimEnd('\u0000')
        } else if (bytes.size >= 2 && bytes[0] == 0xFF.toByte() && bytes[1] == 0xFE.toByte()) {
            String(bytes, 2, bytes.size - 2, Charsets.UTF_16LE).trimEnd('\u0000')
        } else {
            String(bytes, Charsets.UTF_8).trimEnd('\u0000')
        }
    }

    private fun findSamplesInChunk(stsc: List<Triple<Int, Int, Int>>, chunkNumber: Int): Int {
        if (stsc.isEmpty()) return 1
        var result = stsc.first().second
        for ((firstChunk, samplesPerChunk, _) in stsc) {
            if (chunkNumber >= firstChunk) {
                result = samplesPerChunk
            } else {
                break
            }
        }
        return result.coerceAtLeast(1)
    }

    private fun readBoxBytes(channel: SeekableByteChannel, start: Long, end: Long): ByteBuffer? {
        val len = (end - start).toInt()
        if (len <= 0 || len > 2_097_152) return null
        channel.position(start)
        val buf = ByteBuffer.allocate(len).order(ByteOrder.BIG_ENDIAN)
        if (channel.read(buf) != len) return null
        buf.flip()
        return buf
    }

    private fun readBoxHeader(channel: SeekableByteChannel, limit: Long): BoxHeader? {
        val pos = channel.position()
        if (pos + 8 > limit) return null
        val buf = ByteBuffer.allocate(8).order(ByteOrder.BIG_ENDIAN)
        if (channel.read(buf) != 8) return null
        buf.flip()
        val size32 = buf.int.toLong() and 0xFFFFFFFFL
        val typeBytes = ByteArray(4)
        buf.get(typeBytes)
        val type = String(typeBytes, Charsets.US_ASCII)

        val fullSize: Long
        val headerBytes: Long
        when (size32) {
            1L -> {
                if (channel.position() + 8 > limit) return null
                val ext = ByteBuffer.allocate(8).order(ByteOrder.BIG_ENDIAN)
                if (channel.read(ext) != 8) return null
                ext.flip()
                fullSize = ext.long
                headerBytes = 16L
            }
            0L -> {
                fullSize = limit - pos
                headerBytes = 8L
            }
            else -> {
                fullSize = size32
                headerBytes = 8L
            }
        }
        if (fullSize < headerBytes) return null
        val boxEnd = min(limit, pos + fullSize)
        return BoxHeader(type = type, payloadStart = pos + headerBytes, boxEnd = boxEnd)
    }
}
