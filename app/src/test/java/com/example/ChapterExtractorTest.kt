package com.example

import com.example.chapter.ChapterExtractor
import com.example.model.Chapter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import java.io.File
import java.io.FileInputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder

class ChapterExtractorTest {

    @Test
    fun extractChaptersFromMp4WithNeroChplAtom() {
        val tempFile = File.createTempFile("test_nero", ".mp4")
        tempFile.deleteOnExit()
        tempFile.writeBytes(
            buildMp4WithNeroChapters(
                listOf(
                    30_000L to "Second Part",
                    0L to "Intro",
                    125_000L to "" // missing title should be normalized to Chapter 3
                )
            )
        )

        val result = FileInputStream(tempFile).channel.use { channel ->
            ChapterExtractor.extractChaptersFromChannel(channel, tempFile.toURI().toString(), 300_000L)
        }

        assertTrue(result.hasEmbeddedChapters)
        assertEquals("MP4 / QuickTime", result.sourceFormat)
        assertEquals(3, result.chapters.size)
        assertEquals("Intro", result.chapters[0].title)
        assertEquals(0L, result.chapters[0].startTimeMs)
        assertEquals("Second Part", result.chapters[1].title)
        assertEquals(30_000L, result.chapters[1].startTimeMs)
        assertEquals("Chapter 3", result.chapters[2].title)
        assertEquals(125_000L, result.chapters[2].startTimeMs)
    }

    @Test
    fun extractManyChaptersFromMkvFile() {
        val tempFile = File.createTempFile("test_many", ".mkv")
        tempFile.deleteOnExit()
        val inputChapters = (0 until 55).map { i ->
            (i * 15_000L) to "Scene ${i + 1}"
        }
        tempFile.writeBytes(buildMkvWithChapters(inputChapters, includeCluster = true))

        val result = FileInputStream(tempFile).channel.use { channel ->
            ChapterExtractor.extractChaptersFromChannel(channel, tempFile.toURI().toString(), 1_000_000L)
        }

        assertTrue(result.hasEmbeddedChapters)
        assertEquals("Matroska (MKV)", result.sourceFormat)
        assertEquals(55, result.chapters.size)
        assertEquals("Scene 1", result.chapters.first().title)
        assertEquals("Scene 55", result.chapters.last().title)
        assertEquals(54 * 15_000L, result.chapters.last().startTimeMs)
    }

    @Test
    fun videoWithoutChaptersReturnsEmptyAndDoesNotFabricateChapters() {
        val tempFile = File.createTempFile("test_empty", ".mp4")
        tempFile.deleteOnExit()
        tempFile.writeBytes(buildMp4Box("ftyp", "isom\u0000\u0000\u0002\u0000isom".toByteArray()))

        val result = FileInputStream(tempFile).channel.use { channel ->
            ChapterExtractor.extractChaptersFromChannel(channel, tempFile.toURI().toString(), 600_000L)
        }

        assertFalse(result.hasEmbeddedChapters)
        assertTrue(result.chapters.isEmpty())
    }

    @Test
    fun normalizeHandlesInvalidTimestampsAndDuplicates() {
        val raw = listOf(
            Chapter("a", "v", "Bad Negative", -500L),
            Chapter("b", "v", "Beyond Duration", 900_000L),
            Chapter("c", "v", "", 10_000L),
            Chapter("d", "v", "Act One", 10_010L),
            Chapter("e", "v", "Finale", 50_000L)
        )
        val normalized = ChapterExtractor.normalizeChapters(raw, "v", knownDurationMs = 120_000L)
        assertEquals(2, normalized.size)
        assertEquals("Act One", normalized[0].title)
        assertEquals(10_010L, normalized[0].startTimeMs)
        assertEquals(50_000L, normalized[0].endTimeMs)
        assertEquals("Finale", normalized[1].title)
        assertEquals(120_000L, normalized[1].endTimeMs)
    }

    private fun buildMp4Box(type: String, payload: ByteArray): ByteArray {
        val total = 8 + payload.size
        val buf = ByteBuffer.allocate(total).order(ByteOrder.BIG_ENDIAN)
        buf.putInt(total)
        buf.put(type.toByteArray(Charsets.US_ASCII))
        buf.put(payload)
        return buf.array()
    }

    private fun buildMp4WithNeroChapters(entries: List<Pair<Long, String>>): ByteArray {
        val chplPayload = ByteArrayOutputStream().apply {
            val dos = DataOutputStream(this)
            dos.writeByte(1) // version
            dos.write(byteArrayOf(0, 0, 0)) // flags
            dos.writeByte(0) // reserved
            dos.writeInt(entries.size)
            for ((ms, title) in entries) {
                dos.writeLong(ms * 10_000L) // 100ns units
                val bytes = title.toByteArray(Charsets.UTF_8)
                dos.writeByte(bytes.size)
                dos.write(bytes)
            }
        }.toByteArray()

        val chplBox = buildMp4Box("chpl", chplPayload)
        val udtaBox = buildMp4Box("udta", chplBox)
        val moovBox = buildMp4Box("moov", udtaBox)
        val ftypBox = buildMp4Box("ftyp", "isom\u0000\u0000\u0002\u0000isom".toByteArray())
        return ftypBox + moovBox
    }

    private fun buildMkvWithChapters(
        entries: List<Pair<Long, String>>,
        includeCluster: Boolean
    ): ByteArray {
        val atoms = ByteArrayOutputStream()
        for ((ms, title) in entries) {
            val startBytes = encodeUnsignedLong(ms * 1_000_000L)
            val timeStartEl = ebmlElement(0x91, startBytes)
            val chapStringEl = ebmlElement(0x85, title.toByteArray(Charsets.UTF_8))
            val displayEl = ebmlElement(0x80, chapStringEl)
            val atomEl = ebmlElement(0xB6, timeStartEl + displayEl)
            atoms.write(atomEl)
        }
        val editionEl = ebmlElement(0x45B9, atoms.toByteArray())
        val chaptersEl = ebmlElement(0x1043A770, editionEl)
        val clusterEl = if (includeCluster) ebmlElement(0x1F43B675, ByteArray(128)) else ByteArray(0)
        val segmentEl = ebmlElement(0x18538067, clusterEl + chaptersEl)
        val ebmlHeader = ebmlElement(0x1A45DFA3, byteArrayOf(0x42, 0x86.toByte(), 0x81.toByte(), 0x01))
        return ebmlHeader + segmentEl
    }

    private fun ebmlElement(id: Int, payload: ByteArray): ByteArray {
        val idBytes = when {
            id <= 0xFF -> byteArrayOf(id.toByte())
            id <= 0xFFFF -> byteArrayOf((id shr 8).toByte(), id.toByte())
            id <= 0xFFFFFF -> byteArrayOf((id shr 16).toByte(), (id shr 8).toByte(), id.toByte())
            else -> byteArrayOf(
                (id shr 24).toByte(),
                (id shr 16).toByte(),
                (id shr 8).toByte(),
                id.toByte()
            )
        }
        val sizeBytes = encodeVintSize(payload.size.toLong())
        return idBytes + sizeBytes + payload
    }

    private fun encodeVintSize(size: Long): ByteArray {
        return when {
            size < 0x7E -> byteArrayOf((0x80L or size).toByte())
            size < 0x3FFE -> byteArrayOf(
                (0x40L or (size shr 8)).toByte(),
                (size and 0xFF).toByte()
            )
            else -> byteArrayOf(
                (0x20L or (size shr 16)).toByte(),
                ((size shr 8) and 0xFF).toByte(),
                (size and 0xFF).toByte()
            )
        }
    }

    private fun encodeUnsignedLong(value: Long): ByteArray {
        val buf = ByteBuffer.allocate(8).order(ByteOrder.BIG_ENDIAN).putLong(value).array()
        val firstNonZero = buf.indexOfFirst { it != 0.toByte() }.let { if (it < 0) 7 else it }
        return buf.copyOfRange(firstNonZero, 8)
    }
}
